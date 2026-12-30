/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.snapshot;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD_2;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.DomainOperations;
import cn.chlchun.yiyundomain.api.DomainPermissions.Point;
import cn.chlchun.yiyundomain.api.DomainPermissions.PvpDenial;
import cn.chlchun.yiyundomain.api.flag.Flags;
import cn.chlchun.yiyundomain.api.flag.PvpMode;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DomainSnapshotTest {

    @Test
    void frozenCountsFollowUpdatesArchivesAndRemoval() {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        Domain frozen = town.update(NOW, edit -> edit.state(DomainState.FROZEN,
                Set.of(cn.chlchun.yiyundomain.api.domain.FreezeReason.ADMIN), null));
        Domain archived = frozen.update(NOW, edit -> edit.state(DomainState.ARCHIVED, Set.of(), NOW));
        var snapshot = Fixtures.snapshot(town);
        assertEquals(0, snapshot.frozenCount());
        var held = snapshot.apply(ChangeSet.upsert(DomainRecord.of(frozen)));
        assertEquals(1, held.frozenCount());
        assertEquals(1, held.apply(ChangeSet.upsert(DomainRecord.of(frozen))).frozenCount());
        assertEquals(0, held.apply(ChangeSet.upsert(DomainRecord.of(town))).frozenCount());
        assertEquals(0, held.apply(ChangeSet.upsert(DomainRecord.of(archived))).frozenCount());
        assertEquals(0, held.apply(ChangeSet.builder().remove(town.id()).build()).frozenCount());
        assertEquals(1, held.frozenCount());
    }

    private final int chest = Fixtures.flags().requireId(BuiltinFlags.CONTAINER_CHEST);

    @Test
    void protectionUsesTheDomainRatherThanAnArbitraryPointInItsChild() {
        Domain town = top("town", ALICE, column(0, 0, 9, 9)).withRules(RuleSet.EMPTY,
                RuleSet.builder().deny(BuiltinFlags.CONTAINER_CHEST).build(), NOW);
        Domain room = child("room", town, column(1, 1, 3, 3)).withRules(RuleSet.EMPTY,
                RuleSet.builder().allow(BuiltinFlags.CONTAINER_CHEST).build(), NOW);
        var snapshot = Fixtures.snapshot(town, room);
        var queries = new SnapshotQueries(() -> snapshot, Runnable::run);
        var profile = queries.protection(town.id()).orElseThrow();
        assertEquals(town.version(), profile.version());
        assertFalse(profile.guest().get(BuiltinFlags.CONTAINER_CHEST));
        assertTrue(queries.protection(room.id()).orElseThrow().guest().get(BuiltinFlags.CONTAINER_CHEST));
        assertTrue(queries.check(BOB, town.world(), 1, 1, 1, BuiltinFlags.CONTAINER_CHEST));
        assertEquals(queries.check(BOB, town.world(), 5, 1, 5, BuiltinFlags.CONTAINER_CHEST), profile.guest().get(BuiltinFlags.CONTAINER_CHEST));
        assertFalse(profile.environment().isEmpty());
        assertTrue(java.util.Collections.disjoint(profile.guest().keySet(), profile.environment().keySet()));
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class, profile.guest()::clear);
        assertTrue(new SnapshotQueries(Fixtures::empty, Runnable::run).protection(town.id()).isEmpty());
    }

    @Test
    void ownerStatisticsExcludeExpiredMembershipsAndDoNotDoubleCountChildren() {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        Domain room = child("room", town, column(1, 1, 3, 3));
        var expired = new Member(room.id(), Fixtures.CAROL, null, false, RuleSet.EMPTY, Instant.EPOCH, Instant.EPOCH.plusSeconds(1));
        var snapshot = Fixtures.empty().apply(ChangeSet.upsertAll(List.of(
                DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW))
                        .withSale(new SaleListing(town.id(), Money.of("20"), null, false, NOW, null)),
                DomainRecord.of(room).withMember(Member.of(room.id(), BOB, NOW)).withMember(expired))));
        var queries = new SnapshotQueries(() -> snapshot, Runnable::run);
        assertEquals(new cn.chlchun.yiyundomain.api.DomainQuery.Statistics(2, 100, 1, 0, 1), queries.statistics(ALICE));
        assertTrue(queries.search().member(Fixtures.CAROL).find().toCompletableFuture().join().isEmpty());
        assertEquals(2, queries.search().member(BOB).find().toCompletableFuture().join().size());
    }

    @Test
    void spatialQueriesUseTheUnionAndRenamesKeepTheIndex() {
        Domain base = top("town", ALICE, column(0, 0, 7, 15));
        Domain town = base.amend(edit -> edit.shape(base.shape().add("annex", column(8, 0, 15, 7))));
        Domain other = top("other", ALICE, column(8, 8, 15, 15));
        Domain crossing = child("crossing", town, column(5, 0, 11, 4));
        var snapshot = Fixtures.snapshot(town, other, crossing);
        var spatial = new SnapshotQueries(() -> snapshot, Runnable::run);
        assertEquals(town, spatial.enclosing(WORLD, town.shape()).orElseThrow());
        assertEquals(town, snapshot.strictlyEnclosing(WORLD, crossing.bounds()));
        assertEquals(2, spatial.regionAt(WORLD, 12, 0, 6).orElseThrow().region().id());
        assertEquals(crossing, spatial.regionAt(WORLD, 10, 0, 1).orElseThrow().domain());
        assertEquals(Set.of(town, crossing), Set.copyOf(spatial.containedIn(WORLD, town.shape())));
        assertEquals(Set.of(town, crossing), Set.copyOf(spatial.intersecting(WORLD, town.shape())));
        Domain renamed = town.update(NOW, edit -> edit.shape(town.shape().rename(2, "garden")));
        var after = snapshot.apply(ChangeSet.upsert(DomainRecord.of(renamed)));
        assertSame(snapshot.index(WORLD), after.index(WORLD));
        var revision = new DomainOperations.Revision(Optional.of(town), Optional.of(renamed), List.of(), List.of());
        assertEquals(1, revision.regionChanges().size());
        assertEquals("garden", revision.regionChanges().getFirst().current().orElseThrow().name());
    }

    @Test
    void cursorFollowsTheCurrentSnapshotAndNeverCachesPermissions() {
        Domain town = top("town", ALICE, column(-20, -20, 99, 99));
        Domain farm = child("farm", town, box(10, 0, 10, 20, 100, 20));
        DomainSnapshot.Cursor cursor = new DomainSnapshot.Cursor();
        DomainSnapshot before = Fixtures.snapshot(town);
        assertSame(town, cursor.at(before, WORLD, 0, 50, 0));
        assertTrue(cursor.staysInside(before, town, WORLD, 16, 50, 16));
        DomainSnapshot nested = before.apply(ChangeSet.upsert(DomainRecord.of(farm)));
        assertFalse(cursor.staysInside(nested, town, WORLD, 16, 50, 16));
        assertSame(town, cursor.at(nested, WORLD, 0, 50, 0));
        assertFalse(cursor.staysInside(nested, town, WORLD, 16, 50, 16));
        assertSame(farm, cursor.at(nested, WORLD, 16, 50, 16));
        assertFalse(nested.allowsEntry(town, WORLD, 16, 50, 16, BOB, chest));
        assertTrue(nested.allowsEntry(town, WORLD, 2, 50, 2, BOB, chest));
        assertFalse(nested.allowsEntry(town, WORLD_2, 2, 50, 2, BOB, chest));
        Domain changed = farm.update(NOW, editor -> editor.name("renamed"));
        DomainSnapshot updated = nested.apply(ChangeSet.upsert(DomainRecord.of(changed).withMember(Member.of(farm.id(), BOB, NOW)
                .withOverrides(RuleSet.builder().allow(BuiltinFlags.CONTAINER).build()))));
        assertSame(nested.index(WORLD), updated.index(WORLD));
        assertSame(changed, cursor.at(updated, WORLD, 16, 50, 16));
        assertTrue(updated.allowsEntry(changed, WORLD, 0, 50, 0, BOB, chest));
        assertNull(cursor.at(updated, WORLD_2, 16, 50, 16));
        assertSame(town, cursor.at(updated, WORLD, 16, 101, 16));
        assertNull(cursor.at(updated, WORLD, -256, 50, -256));
        assertNull(cursor.at(updated, WORLD, -255, 51, -255));
        Domain next = top("next", BOB, column(-260, -260, -240, -240));
        DomainSnapshot replaced = before.apply(ChangeSet.builder().remove(town.id()).build()).apply(ChangeSet.upsert(DomainRecord.of(next)));
        assertSame(next, cursor.at(replaced, WORLD, -255, 51, -255));
        assertNull(cursor.at(Fixtures.snapshot(town), WORLD, -255, 51, -255));
        assertSame(next, cursor.at(Fixtures.snapshot(next), WORLD, -255, 51, -255));
    }

    @Test
    void crossingTrustStopsAtDifferentOwnersAndAtTheLeaseBoundary() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain room = child("room", town, box(10, 0, 10, 20, 100, 20)).withSettings(DomainSettings.INDEPENDENT, NOW);
        DomainSnapshot initial = Fixtures.snapshot(town, room);
        assertSame(town, initial.protectionRoot(room));
        assertFalse(initial.new Crossing(WORLD, 1, 50, 1).select(15, 50, 15));
        Domain sold = room.withOwner(BOB, NOW);
        DomainSnapshot transferred = Fixtures.snapshot(town, sold);
        assertSame(sold, transferred.protectionRoot(sold));
        assertTrue(transferred.new Crossing(WORLD, 1, 50, 1).select(15, 50, 15));
        Rental rental = Rental.terms(room.id(), Money.of("1"), Duration.ofDays(1), 1, false, null, 0, false)
                .with(Lease.starting(BOB, RuleSet.EMPTY, NOW, NOW.plus(Duration.ofDays(1)), false));
        DomainSnapshot leased = initial.apply(ChangeSet.upsert(DomainRecord.of(room).withRental(rental)));
        assertSame(room, leased.protectionRoot(room));
        var queries = new SnapshotQueries(() -> leased, Runnable::run);
        assertFalse(queries.crossing(WORLD, 1, 50, 1, Flags.SPONGE).allows(15, 50, 15));
        assertTrue(queries.crossing(WORLD, 13, 50, 13, Flags.SPONGE).allows(15, 50, 15));
        assertFalse(queries.crossing(WORLD, 13, 50, 13, Flags.ITEM_TRANSPORT).allows(1, 50, 1));
    }

    @Test
    void combatChecksBothEndsAgainstOneSnapshotAndDistinguishesWhoseRuleDenied() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        DomainSnapshot snapshot = Fixtures.snapshot(town);
        Point townPoint = new Point(WORLD, 1, 60, 1);
        Point outside = new Point(WORLD, -10, 60, -10);
        var mutual = new SnapshotQueries(() -> snapshot, Runnable::run);
        var attacker = new SnapshotQueries(() -> snapshot, Runnable::run, () -> PvpMode.ATTACKER);
        var zone = new SnapshotQueries(() -> snapshot, Runnable::run, () -> PvpMode.ZONE);
        var denied = mutual.pvp(ALICE, BOB, townPoint, outside);
        assertEquals(PvpDenial.VICTIM, denied.denial());
        assertEquals(Optional.of(townPoint), denied.deniedAt());
        assertEquals(PvpDenial.ATTACKER, mutual.pvp(BOB, ALICE, outside, townPoint).denial());
        assertTrue(attacker.pvp(ALICE, BOB, townPoint, outside).allowed());
        assertEquals(PvpDenial.ZONE, zone.pvp(ALICE, BOB, outside, townPoint).denial());
        assertTrue(zone.pvp(BOB, BOB, townPoint, townPoint).allowed());
        assertTrue(mutual.pvp(ALICE, BOB, outside, outside).allowed());
    }

    @Test
    void batchCrossingMatchesIndependentChecksIncludingNestedAndRestrictedWilderness() {
        Domain town = top("town", ALICE, column(-20, -20, 99, 99));
        Domain farm = child("farm", town, box(10, 0, 10, 25, 100, 25));
        Domain room = child("room", farm, box(12, 50, 12, 18, 60, 18));
        DomainSnapshot plain = Fixtures.snapshot(town, farm, room);
        int piston = Fixtures.flags().requireId(BuiltinFlags.CROSS_PISTON);
        WorldRules rules = new WorldRules(RuleSet.builder().deny(BuiltinFlags.CROSS_PISTON).build(), RuleSet.EMPTY);
        for (DomainSnapshot snapshot : List.of(plain, plain.apply(ChangeSet.builder().worldRules(WORLD, rules).build()))) {
            for (int origin : List.of(-500, -21, 0, 10, 15, 99, 100)) {
                Domain source = snapshot.at(WORLD, origin, 55, 15);
                DomainSnapshot.Crossing crossing = snapshot.new Crossing(WORLD, origin, 55, 15);
                for (int east = -160; east < 160; east++) {
                    Domain target = snapshot.at(WORLD, east, 55, 15);
                    boolean expected = snapshot.worldRules(WORLD).restrictsWilderness();
                    if (!snapshot.index(WORLD).isWilderness(east >> 4, 0)) {
                        expected |= source != null || target != null;
                        for (Domain level = target; source != null && level != null;
                                level = level.parentId() == null ? null : snapshot.domain(level.parentId())) {
                            if (source.id().equals(level.id())) {
                                expected = false;
                            }
                        }
                    }
                    assertEquals(expected, crossing.select(east, 55, 15));
                    assertEquals(snapshot.checkEnvironment(WORLD, east, 55, 15, piston), crossing.environment(piston));
                    assertEquals(snapshot.checkPrivilege(WORLD, east, 55, 15, BOB, chest), crossing.privilege(BOB, chest));
                }
            }
        }
    }

    @Test
    void offerChangesInvalidateOnlyTheMatchingWorldAndKeepVisibilityChecks() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain farm = child("farm", town, box(10, 0, 10, 20, 100, 20)).withSettings(DomainSettings.INDEPENDENT, NOW);
        DomainRecord sale = DomainRecord.of(town).withSale(new SaleListing(town.id(), Money.ZERO, BOB, false, NOW, null));
        Rental terms = Rental.terms(farm.id(), Money.of("1"), Duration.ofDays(1), 1, false, null, 0, false);
        DomainRecord rent = DomainRecord.of(farm).withRental(terms);
        DomainSnapshot listed = Fixtures.snapshot(sale, rent);
        assertEquals(Set.of(sale, rent), Set.copyOf(listed.listedRecords()));
        assertEquals(2, listed.market(WORLD).count());
        assertEquals(List.of(rent), listed.offers(WORLD, town.bounds(), ALICE, 8));
        assertEquals(List.of(sale), listed.offers(WORLD, town.bounds(), BOB, 1));
        assertEquals(List.of(), listed.offers(WORLD, column(200, 200, 299, 299), BOB, 8));
        DomainSnapshot unrelated = listed.apply(ChangeSet.upsert(DomainRecord.of(top("far", BOB, column(200, 200, 299, 299)))));
        assertSame(listed.market(WORLD), unrelated.market(WORLD));
        DomainRecord publicSale = sale.withSale(new SaleListing(town.id(), Money.of("2"), null, false, NOW, null));
        DomainSnapshot repriced = unrelated.apply(ChangeSet.upsert(publicSale));
        assertNotSame(listed.market(WORLD), repriced.market(WORLD));
        assertSame(listed.market(WORLD_2), repriced.market(WORLD_2));
        assertEquals(List.of(publicSale, rent), repriced.offers(WORLD, town.bounds(), ALICE, 8));
        DomainSnapshot leased = repriced.apply(ChangeSet.upsert(rent.withRental(terms.with(
                Lease.starting(BOB, RuleSet.EMPTY, NOW, NOW.plus(Duration.ofDays(1)), false)))));
        assertEquals(1, leased.market(WORLD).count());
        assertEquals(List.of(publicSale), leased.listedRecords());
        assertEquals(List.of(publicSale), leased.offers(WORLD, town.bounds(), BOB, 8));
        DomainSnapshot reloaded = leased.reconfigure(leased.flags(), WorldRules.NONE, Map.of());
        assertNotSame(leased.market(WORLD), reloaded.market(WORLD));
        assertEquals(1, reloaded.market(WORLD).count());
        assertEquals(0, leased.apply(ChangeSet.upsert(sale.withSale(null))).market(WORLD).count());
        assertEquals(2, listed.market(WORLD).count());
    }

    @Test
    void localRecordsIncludeArchivesButExcludeRemoteMarketsAndRemovedSlots() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        DomainRecord sale = DomainRecord.of(town).withSale(new SaleListing(town.id(), Money.ZERO, null, false, NOW, null));
        DomainSnapshot remote = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE, new ServerId("other"))
                .apply(ChangeSet.upsert(sale));
        assertTrue(remote.localRecords().isEmpty());
        assertEquals(List.of(sale), remote.listedRecords());
        assertEquals(0, remote.market(WORLD).count());
        DomainSnapshot home = remote.viewFrom(town.server());
        assertEquals(1, home.market(WORLD).count());
        assertEquals(0, home.apply(ChangeSet.builder().remove(town.id()).build()).market(WORLD).count());
        DomainRecord archived = DomainRecord.of(town.update(NOW, editor -> editor.state(DomainState.ARCHIVED, Set.of(), NOW)));
        DomainSnapshot snapshot = home.apply(ChangeSet.upsert(archived));
        assertEquals(List.of(archived), snapshot.localRecords());
        assertTrue(snapshot.listedRecords().isEmpty());
        assertTrue(snapshot.activeOwnedRecords(ALICE).isEmpty());
        assertEquals(List.of(sale), home.activeOwnedRecords(ALICE));
        assertEquals(0, snapshot.market(WORLD).count());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.ownedIds(ALICE).clear());
    }

    @Test
    void reconciliationDetectsReplacedIdsEvenWhenTheCountIsUnchanged() {
        Domain first = top("one", ALICE, column(0, 0, 9, 9));
        Domain second = top("two", ALICE, column(10, 0, 19, 9));
        DomainSnapshot snapshot = Fixtures.snapshot(first);
        assertEquals(Set.of(), snapshot.differences(Map.of(first.id(), first.version())));
        assertEquals(Set.of(first.id()), snapshot.differences(Map.of()));
        assertEquals(Set.of(first.id()), snapshot.differences(Map.of(first.id(), first.version() + 1)));
        assertEquals(Set.of(first.id(), second.id()), snapshot.differences(Map.of(second.id(), second.version())));
        assertEquals(Set.of(second.id()), snapshot.differences(Map.of(first.id(), first.version(), second.id(), second.version())));
    }

    @Test
    void createLookupAndQueryByNameIgnoringCase() {
        Domain town = top("Town", ALICE, column(0, 0, 99, 99));
        Domain farm = child("farm", town, box(10, 0, 10, 20, 100, 20));
        DomainSnapshot s = Fixtures.snapshot(town, farm);
        assertEquals(1, s.version());
        assertEquals(2, s.size());
        assertEquals(farm.id(), s.at(WORLD, 15, 50, 15).id());
        assertEquals(town.id(), s.at(WORLD, 50, 50, 50).id());
        assertNull(s.at(WORLD_2, 15, 50, 15));
        assertEquals(town.id(), s.byName("TOWN").orElseThrow().id());
        assertEquals(List.of(farm), s.children(town.id()));
        assertEquals(2, s.ownedBy(ALICE).size());
    }

    @Test
    void applyIsCopyOnWrite() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        DomainSnapshot before = Fixtures.snapshot(town);
        DomainSnapshot after = before.apply(ChangeSet.upsert(DomainRecord.of(town.withBounds(column(200, 200, 299, 299), NOW))));
        assertEquals(town.id(), before.at(WORLD, 50, 0, 50).id(), "旧快照不受影响");
        assertNull(after.at(WORLD, 50, 0, 50));
        assertEquals(town.id(), after.at(WORLD, 250, 0, 250).id());
        assertSame(before, before.apply(ChangeSet.builder().build()), "空修改返回同一个快照");
    }

    @Test
    void memberChangesRecompileDescendants() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain farm = child("farm", town, box(10, 0, 10, 20, 100, 20));
        DomainSnapshot s = Fixtures.snapshot(town, farm);
        assertFalse(s.checkPrivilege(WORLD, 15, 5, 15, BOB, chest));
        DomainRecord withBob = DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW)
                .withOverrides(RuleSet.builder().allow(BuiltinFlags.CONTAINER).build()));
        DomainSnapshot updated = s.apply(ChangeSet.upsert(withBob));
        assertTrue(updated.checkPrivilege(WORLD, 15, 5, 15, BOB, chest), "子领地继承父领地成员，需要重新编译");
    }

    @Test
    void archivedDomainsLeaveTheIndexButKeepTheirName() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain archived = town.update(NOW, e -> e.state(DomainState.ARCHIVED, Set.of(), NOW));
        DomainSnapshot s = Fixtures.snapshot(town).apply(ChangeSet.upsert(DomainRecord.of(archived)));
        assertNull(s.at(WORLD, 50, 0, 50));
        assertTrue(s.checkPrivilege(WORLD, 50, 0, 50, BOB, chest), "归档后不再受保护");
        assertEquals(DomainState.ARCHIVED, s.byName("town").orElseThrow().state());
        Domain other = top("TOWN", BOB, column(500, 500, 599, 599));
        assertThrows(IllegalStateException.class, () -> s.apply(ChangeSet.upsert(DomainRecord.of(other))));
    }

    @Test
    void slotsAreReusedAfterRemoval() {
        Domain a = top("a", ALICE, column(0, 0, 9, 9));
        Domain b = top("b", ALICE, column(100, 100, 109, 109));
        DomainSnapshot s = Fixtures.snapshot(a);
        DomainSnapshot swapped = s.apply(ChangeSet.builder().remove(a.id()).upsert(DomainRecord.of(b)).build());
        assertEquals(b.id(), swapped.at(WORLD, 105, 0, 105).id());
        assertNull(swapped.at(WORLD, 5, 0, 5));
        assertEquals(1, swapped.size());
    }

    @Test
    void namesCanBeSwappedInOneBatch() {
        Domain a = top("a", ALICE, column(0, 0, 9, 9));
        Domain b = top("b", ALICE, column(100, 100, 109, 109));
        DomainSnapshot s = Fixtures.snapshot(a, b);
        DomainSnapshot swapped = s.apply(ChangeSet.builder()
                .upsert(DomainRecord.of(a.update(NOW, e -> e.name("b"))))
                .upsert(DomainRecord.of(b.update(NOW, e -> e.name("a"))))
                .build());
        assertEquals(a.id(), swapped.byName("b").orElseThrow().id());
        assertEquals(b.id(), swapped.byName("a").orElseThrow().id());
    }

    @Test
    void rejectsStructuralViolations() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain farm = child("farm", town, box(10, 0, 10, 20, 100, 20));
        DomainSnapshot s = Fixtures.snapshot(town, farm);

        assertThrows(IllegalStateException.class, () -> Fixtures.snapshot(farm), "父领地不存在");
        assertThrows(IllegalStateException.class, () -> s.apply(ChangeSet.builder().remove(town.id()).build()),
                "删除父领地时必须处理子领地");
        Domain archivedTown = town.update(NOW, e -> e.state(DomainState.ARCHIVED, Set.of(), NOW));
        assertThrows(IllegalStateException.class, () -> s.apply(ChangeSet.upsert(DomainRecord.of(archivedTown))),
                "归档的领地下不能有未归档的子领地");
        Domain otherWorld = Domain.create(Fixtures.newId(), "x", ALICE, new ServerId("survival"), WORLD_2,
                box(10, 0, 10, 11, 1, 11), town, NOW);
        assertThrows(IllegalStateException.class, () -> s.apply(ChangeSet.upsert(DomainRecord.of(otherWorld))),
                "子领地必须与父领地在同一个世界");
        assertThrows(IllegalStateException.class,
                () -> s.apply(ChangeSet.builder().remove(Fixtures.newId()).build()), "删除不存在的领地");

        DomainSnapshot cascaded = s.apply(ChangeSet.builder().remove(town.id()).remove(farm.id()).build());
        assertEquals(0, cascaded.size());
        assertNull(cascaded.at(WORLD, 15, 50, 15));
    }

    @Test
    void reparentingMovesChildrenLists() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain farm = child("farm", town, box(10, 0, 10, 40, 100, 40));
        Domain shed = child("shed", town, box(12, 0, 12, 14, 10, 14));
        DomainSnapshot s = Fixtures.snapshot(town, farm, shed);
        Domain moved = shed.update(Instant.EPOCH, e -> e.parent(farm.id(), 2));
        DomainSnapshot after = s.apply(ChangeSet.upsert(DomainRecord.of(moved)));
        assertEquals(List.of(farm), after.children(town.id()));
        assertEquals(List.of(moved), after.children(farm.id()));
        assertEquals(shed.id(), after.at(WORLD, 13, 5, 13).id());
    }
}
