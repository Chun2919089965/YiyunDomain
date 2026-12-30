package cn.chlchun.yiyundomain.paper.extension;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.DomainMemberships.RequestStatus;
import cn.chlchun.yiyundomain.api.DomainOperations.Creation;
import cn.chlchun.yiyundomain.api.DomainOperations.FlagTarget;
import cn.chlchun.yiyundomain.api.DomainOperations.Operation;
import cn.chlchun.yiyundomain.api.DomainOperations.Source;
import cn.chlchun.yiyundomain.api.DomainOperations.Teleport;
import cn.chlchun.yiyundomain.api.DomainOperations.TeleportResult;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.paper.event.DomainCreatedEvent;
import cn.chlchun.yiyundomain.api.paper.event.RequestCreatingEvent;
import cn.chlchun.yiyundomain.api.paper.event.RequestResolvedEvent;
import cn.chlchun.yiyundomain.api.paper.event.RequestSubmittedEvent;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.DomainStore;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.HistoryEntry;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DomainEventsTest {

    @Test
    void presenceIncludesSessionBoundariesAndUnregisters() {
        var events = new DomainEvents("home");
        var changes = new java.util.ArrayList<cn.chlchun.yiyundomain.api.DomainOperations.Presence>();
        var registration = events.onPresence(changes::add);
        var player = java.util.UUID.randomUUID();
        var domain = new cn.chlchun.yiyundomain.api.domain.DomainId(java.util.UUID.randomUUID());
        events.presence(player, cn.chlchun.yiyundomain.api.DomainOperations.PresenceCause.JOIN, null, domain);
        events.domainChanged(player, domain, domain);
        events.domainChanged(player, domain, null);
        events.domainChanged(player, null, domain);
        events.presence(player, cn.chlchun.yiyundomain.api.DomainOperations.PresenceCause.QUIT, domain, null);
        registration.close();
        events.domainChanged(player, null, domain);
        assertEquals(java.util.List.of("JOIN", "CHANGE", "CHANGE", "QUIT"), changes.stream().map(event -> event.cause().name()).toList());
        assertEquals(domain, changes.getFirst().current().orElseThrow());
        assertEquals("home", changes.getLast().server());
    }
    @Test
    void onlyPublishedCreationsReachTheAddonAfterAStorageFailureAndRetry() throws InterruptedException {
        var store = new DomainStore() {
            private boolean failing = true;

            @Override
            public List<DomainRecord> loadAll() { return List.of(); }

            @Override
            public void commit(DomainSnapshot before, Commit commit) throws StoreException {
                if (failing) {
                    failing = false;
                    throw new StoreException("write failed", null);
                }
            }
        };
        var writer = new DomainWriter(store, Fixtures.empty(), Clock.fixed(NOW, ZoneOffset.UTC), 4);
        var service = new DomainService(writer, Fixtures.SERVER, DomainRules.defaults());
        var events = new DomainEvents(Fixtures.SERVER.value());
        var calls = new ArrayList<Creation>();
        events.onPersonalCreation(calls::add);
        writer.addGate(events);
        writer.addListener((DomainWriter.CommitListener) events);
        writer.start();
        try {
            var actor = Actor.player(ALICE, "Alice");
            var area = column(0, 0, 9, 9);
            assertFalse(service.create(actor, "town", ALICE, Fixtures.WORLD, area,
                    LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).join().isOk());
            assertTrue(calls.isEmpty());
            var retry = service.create(actor, "town", ALICE, Fixtures.WORLD, area,
                    LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).join();
            assertTrue(retry.isOk());
            assertEquals(retry.value(), calls.getFirst().domain());
            assertFalse(service.create(actor, "town", ALICE, Fixtures.WORLD, area,
                    LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).join().isOk());
            assertEquals(1, calls.size());
        } finally {
            assertTrue(writer.stop(Duration.ofSeconds(10)));
        }
    }

    @Test
    void personalCreationReportsFactsNotLifetimeCounters() {
        var events = new DomainEvents("home");
        var town = top("Town", ALICE, column(0, 0, 9, 9));
        var empty = Fixtures.empty();
        var changes = ChangeSet.upsert(DomainRecord.of(town));
        var owned = empty.apply(changes);
        var creations = new ArrayList<Creation>();
        var personal = new ArrayList<Creation>();
        events.onCreation(creations::add);
        var subscription = events.onPersonalCreation(personal::add);
        Actor alice = Actor.player(ALICE, "Alice");
        for (Actor actor : List.of(alice.withBypass(), Actor.plugin("test"), Actor.console("console"),
                Actor.system(), Actor.player(BOB, "Bob"))) {
            events.committed(empty, owned, new Commit(changes, new HistoryEntry(town.id(), actor, "create", NOW)));
        }
        assertEquals(List.of(Source.ADMINISTRATOR, Source.PLUGIN, Source.CONSOLE, Source.SYSTEM, Source.PLAYER),
                creations.stream().map(creation -> creation.context().source()).toList());
        events.committed(empty, owned, new Commit(changes, new HistoryEntry(town.id(), alice, "import", NOW)));
        assertTrue(creations.getLast().context().isImported());
        assertTrue(personal.isEmpty());
        var history = new HistoryEntry(town.id(), alice.via(new ServerId("lobby"), Actor.Mode.REMOTE, false), "create", NOW);
        var commit = new Commit(changes, history);
        events.review(empty, commit);
        events.replicated(empty, owned, changes, SideEffects.NONE);
        assertTrue(personal.isEmpty());
        events.committed(empty, owned, commit);
        var creation = personal.getFirst();
        assertEquals(history.operationId(), creation.context().operationId());
        assertEquals("lobby", creation.context().origin());
        assertTrue(new DomainCreatedEvent(creation.domain(), creation.context()).isPersonalCreation());
        events.committed(owned, owned, commit);
        assertEquals(1, personal.size());
        var operations = new ArrayList<Operation>();
        events.onCommit(operations::add);
        events.committed(empty, owned, new Commit(changes, new HistoryEntry(town.id(), alice, "create", NOW.plusSeconds(10))));
        assertEquals(2, personal.size());
        assertEquals(operations.getFirst().context(), personal.getLast().context());
        assertTrue(operations.getFirst().revisions().getFirst().created());
        subscription.close();
        subscription.close();
        events.committed(empty, owned, commit);
        assertEquals(2, personal.size());
    }

    @Test
    void teleportsUseTheTicketAndReportFailuresSeparately() {
        var events = new DomainEvents("home");
        var domain = Fixtures.newId();
        var ticket = UUID.randomUUID();
        var calls = new ArrayList<Teleport>();
        events.onTeleport(calls::add);
        events.teleport(ticket, ALICE, domain, "lobby", "home", TeleportResult.ARRIVED);
        events.teleport(UUID.randomUUID(), ALICE, domain, "home", "home", TeleportResult.UNSAFE);
        assertEquals(ticket, calls.getFirst().operationId());
        assertTrue(calls.getFirst().successful() && calls.getFirst().crossServer());
        assertFalse(calls.getLast().successful());
        assertFalse(calls.getLast().crossServer());
        var reloads = new AtomicInteger();
        events.onReload(reloads::incrementAndGet);
        events.reloaded();
        events.stop();
        events.reloaded();
        events.teleport(ticket, ALICE, domain, "lobby", "home", TeleportResult.ARRIVED);
        assertEquals(1, reloads.get());
        assertEquals(2, calls.size());
    }

    @Test
    void paymentAndRequestOnlyCommitDoesNotNeedDomainRevisions() {
        var events = new DomainEvents("home");
        var town = top("Town", ALICE, column(0, 0, 9, 9));
        var snapshot = Fixtures.snapshot(town);
        var request = new DomainRequest(UUID.randomUUID(), DomainRequest.Kind.INVITE, town.id(), ALICE, BOB, null, "hi",
                DomainRequest.Status.PENDING, NOW, NOW.plusSeconds(30), null, null);
        var commit = new Commit(ChangeSet.builder().build(), SideEffects.builder().request(request).build(),
                List.of(Payment.transfer("sale", BOB, ALICE, Money.of("15.25"), Money.of("0.25")),
                        Payment.refund("resize", ALICE, Money.of("2"))),
                new HistoryEntry(town.id(), Actor.player(ALICE, "Alice"), "request.invite", NOW));
        var calls = new ArrayList<Operation>();
        events.onCommit(calls::add);
        events.committed(snapshot, snapshot, commit);
        Operation operation = calls.getFirst();
        assertTrue(operation.revisions().isEmpty());
        assertEquals(BOB, operation.requests().getFirst().target().orElseThrow());
        var pending = operation.requests().getFirst();
        var creating = new RequestCreatingEvent(town, operation.context(), pending);
        var submitted = new RequestSubmittedEvent(town, operation.context(), pending);
        var expired = new RequestResolvedEvent(town, operation.context(),
                People.describe(request.resolved(DomainRequest.Status.EXPIRED, null, NOW.plusSeconds(30))));
        assertEquals(creating.request().id(), submitted.request().id());
        assertEquals(submitted.request().id(), expired.request().id());
        assertEquals(creating.type(), expired.type());
        assertEquals(ALICE, expired.requester());
        assertEquals(RequestStatus.EXPIRED, expired.request().status());
        assertFalse(expired.approved());
        var sale = operation.payments().getFirst();
        assertEquals(BOB, sale.payer().orElseThrow());
        assertEquals(ALICE, sale.receiver().orElseThrow());
        assertEquals(0, sale.received().compareTo(Money.of("15").amount()));
        assertEquals(1, operation.payments().getLast().index());
        assertTrue(operation.payments().getLast().refund());
        assertThrows(UnsupportedOperationException.class, () -> operation.payments().clear());
    }

    @Test
    void playerEventsReleaseRegistrationsAndStopWithoutReplay() {
        var events = new DomainEvents("home");
        var town = top("Town", ALICE, column(0, 0, 9, 9));
        var seen = new ArrayList<String>();
        var subscription = events.onSelectionChange(change -> seen.add(change.player().toString()));
        events.onDomainChange(change -> seen.add(change.current().orElseThrow().toString()));
        events.onPageOpen(event -> seen.add(event.page()));
        assertTrue(events.observesSelection());
        events.selectionChanged(ALICE, java.util.Optional.empty(), java.util.Optional.of(
                new cn.chlchun.yiyundomain.api.DomainPlayers.Selection(Fixtures.WORLD, town.bounds(), java.util.Optional.empty(), 0, true)));
        subscription.close();
        subscription.close();
        assertFalse(events.observesSelection());
        events.domainChanged(ALICE, null, town.id());
        events.pageOpened(ALICE, "example:progress");
        events.stop();
        events.domainChanged(ALICE, null, town.id());
        events.pageOpened(ALICE, "main");
        assertEquals(List.of(ALICE.toString(), town.id().toString(), "example:progress"), seen);
    }

    @Test
    void compoundCommitReportsExplicitRuleChangesAndRoleDiffs() {
        var events = new DomainEvents("home");
        var flag = FlagKey.builtin("build.break");
        var rules = RuleSet.EMPTY.with(flag, TriState.DENY);
        var town = top("Town", ALICE, column(0, 0, 9, 9)).update(NOW, edit -> edit.guestRules(rules));
        var before = Fixtures.snapshot(town);
        var role = new MemberRole(RoleId.random(), "builders", "STONE", rules);
        var current = town.update(NOW, edit -> edit.guestRules(RuleSet.EMPTY));
        var record = DomainRecord.of(current).withMember(Member.of(town.id(), BOB, NOW).withOverrides(rules));
        var changes = ChangeSet.builder().upsert(record).roles(before.roles(ALICE).with(role)).build();
        var commit = new Commit(changes, new HistoryEntry(town.id(), Actor.player(ALICE, "Alice"), "patch", NOW));
        var calls = new ArrayList<Operation>();
        events.onCommit(calls::add);
        events.committed(before, before.apply(changes), commit);
        var operation = calls.getFirst();
        assertTrue(operation.roles().getFirst().created());
        var flags = operation.revisions().getFirst().flags();
        assertEquals(2, flags.size());
        assertEquals(FlagTarget.GUEST, flags.getFirst().target());
        assertEquals(TriState.INHERIT, flags.getFirst().current());
        assertEquals(BOB, flags.getLast().member().orElseThrow());
        assertThrows(UnsupportedOperationException.class, () -> flags.clear());
    }

    @Test
    void commitExposesImmutableMemberDiffAndOriginalOperationId() {
        var events = new DomainEvents("home");
        var town = top("town", ALICE, column(0, 0, 9, 9));
        var before = Fixtures.snapshot(town);
        var record = DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW));
        var history = new HistoryEntry(town.id(), Actor.player(ALICE, "Alice"), "member.add", NOW);
        var commit = new Commit(ChangeSet.upsert(record), history);
        var calls = new ArrayList<Operation>();
        events.onCommit(calls::add);
        var members = new AtomicInteger();
        var flags = new AtomicInteger();
        events.onMemberChange((context, revision) -> members.incrementAndGet());
        events.onFlagChange((context, revision) -> flags.incrementAndGet());
        events.committed(before, before.apply(commit.changes()), commit);
        assertEquals(1, members.get());
        assertEquals(0, flags.get());
        var operation = calls.getFirst();
        assertEquals(history.operationId(), operation.context().operationId());
        assertEquals("home", operation.context().serverId());
        assertTrue(operation.context().isPlayerInitiated());
        var revision = operation.revisions().getFirst();
        assertEquals(town.id(), revision.domainId());
        var change = revision.members().getFirst();
        assertTrue(change.previous().isEmpty());
        assertEquals(BOB, change.current().orElseThrow().player());
        assertThrows(UnsupportedOperationException.class, () -> revision.members().clear());
    }
}
