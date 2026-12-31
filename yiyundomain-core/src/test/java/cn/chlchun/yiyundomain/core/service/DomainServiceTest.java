/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.CAROL;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.DAVE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.DomainEdit;
import cn.chlchun.yiyundomain.api.DomainFlight;
import cn.chlchun.yiyundomain.api.flag.Flags;
import cn.chlchun.yiyundomain.core.snapshot.SnapshotQueries;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.economy.Policies;
import cn.chlchun.yiyundomain.core.economy.PricePolicy;
import cn.chlchun.yiyundomain.core.model.ClaimModes;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// 写线程与领域服务。
class DomainServiceTest {

    private static final LimitProfile LIMITS = new LimitProfile(LimitProfile.Range.ANY, LimitProfile.Range.ANY,
            LimitProfile.Range.ANY, -64, 319, 3, 8, 3, Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false, 1 << 20, 0, 2, 1);
    private static final WorldBounds HEIGHT = WorldBounds.OVERWORLD;
    private static final Actor ADMIN = Actor.player(DAVE, "Dave").withBypass();

    private static final class MemoryStore implements DomainStore {
        final List<HistoryEntry> history = new ArrayList<>();
        volatile boolean failing;
        volatile CountDownLatch gate = new CountDownLatch(0);

        @Override
        public List<DomainRecord> loadAll() {
            return List.of();
        }

        @Override
        public void commit(DomainSnapshot before, Commit commit) throws StoreException {
            try {
                gate.await();
            } catch (InterruptedException e) {
                throw new StoreException("interrupted", e);
            }
            if (failing) {
                throw new StoreException("disk full", new java.io.IOException());
            }
            history.add(commit.history());
        }
    }

    private final MemoryStore store = new MemoryStore();
    private DomainWriter writer;
    private DomainService service;

    @BeforeEach
    void start() {
        writer = new DomainWriter(store, Fixtures.empty(), Clock.fixed(NOW, ZoneOffset.UTC), 4);
        service = new DomainService(writer, SERVER, DomainRules.defaults());
        writer.start();
    }

    @AfterEach
    void stop() throws InterruptedException {
        assertTrue(writer.stop(Duration.ofSeconds(10)));
    }

    private static Actor actor(UUID player) {
        return Actor.player(player, player.toString());
    }

    @Test void onlyOwnerMayHideAMapAndRegularDecorationPreservesPrivacy() {
        Domain home = create(ALICE, "town", column(0, 0, 9, 9));
        var look = new Appearance.MapLook("庭院", "", "#FF0011", 30, true, true, true, true);
        var hide = new DomainAction.MapAppearance(home.id(), home.version(), look);
        assertInstanceOf(Failure.NoPermission.class, err(service.mapAppearance(actor(ALICE), hide)).getFirst());
        service.allowMapHide(true);
        assertInstanceOf(Failure.NoPermission.class, err(service.mapAppearance(actor(BOB), hide)).getFirst());
        assertEquals(look, ok(service.mapAppearance(actor(ALICE), hide)).appearance().map());
        assertInstanceOf(Failure.Stale.class, err(service.mapAppearance(actor(ALICE), hide)).getFirst());
        Domain edited = ok(service.decorate(actor(ALICE), home.id(), null, "庭院", old -> Appearance.EMPTY));
        assertEquals(look, edited.appearance().map());
        service.allowMapHide(false);
        var reveal = new DomainAction.MapAppearance(home.id(), edited.version(), Appearance.MapLook.DEFAULT);
        assertFalse(ok(service.mapAppearance(actor(ALICE), reveal)).appearance().map().hidden());
    }

    @Test void mapPublicationRequiresTheActualOwnersConsentEvenWithAdminBypass() {
        Domain home = create(ALICE, "town", column(0, 0, 9, 9));
        var look = new Appearance.MapLook("", "", "", -1, false, false, false, false, ALICE);
        var publish = new DomainAction.MapAppearance(home.id(), home.version(), look);
        assertInstanceOf(Failure.NoPermission.class, err(service.mapAppearance(actor(BOB).withBypass(), publish)).getFirst());
        assertEquals(look, ok(service.mapAppearance(actor(ALICE), publish)).appearance().map());
    }

    private static <T> T ok(CompletableFuture<Result<T, List<Failure>>> future) {
        Result<T, List<Failure>> result = future.join();
        assertTrue(result.isOk(), result::toString);
        return result.value();
    }

    private static List<Failure> err(CompletableFuture<? extends Result<?, List<Failure>>> future) {
        return future.join().error();
    }

    private Domain create(UUID owner, String name, Cuboid bounds) {
        return ok(service.create(actor(owner), name, owner, WORLD, bounds, LIMITS, HEIGHT));
    }

    private void flatWorld() {
        var defaults = Policies.DEFAULT;
        var free = PricePolicy.FREE;
        var price = new PricePolicy(ClaimModes.FLAT, free.unitPrice(), Map.of(), List.of(), free.perDomain(), free.subdomainRate(), free.refunds());
        service.policies(new Policies(price, defaults.trade(), defaults.upkeep(), defaults.inactivity(), defaults.mail(), defaults.discounts()));
    }

    @Test
    void flatProtectionAndNestedFloorsSurviveHeightAndModeChanges() {
        flatWorld();
        var limited = new LimitProfile(LIMITS.sizeX(), new LimitProfile.Range(2, 5), LIMITS.sizeZ(), 40, 60,
                3, 8, 3, Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false, 1 << 20, 0, 2, 1);
        Domain town = ok(service.create(actor(ALICE), "town", ALICE, WORLD, box(0, 75, 0, 31, 75, 31), limited, HEIGHT));
        assertTrue(town.isFlat());
        assertEquals(column(0, 0, 31, 31), town.bounds());
        Domain plot = create(ALICE, "plot", box(4, 90, 4, 12, 100, 12));
        assertTrue(plot.isFlat());
        assertEquals(town.id(), plot.parentId());
        var expanded = new WorldBounds(-1024, 1023);
        var floors = new DomainService.Floors(Draft.Parent.of(plot), 700, 5, 2, 2, "room_{n}", DomainSettings.INDEPENDENT);
        ok(service.createFloors(actor(ALICE), floors, LimitProfile.UNLIMITED, expanded, Money.ZERO));
        service.policies(Policies.DEFAULT);
        var snapshot = service.snapshot();
        var first = snapshot.byName("room_1").orElseThrow();
        var second = snapshot.byName("room_2").orElseThrow();
        assertFalse(first.isFlat());
        assertEquals(plot.id(), first.parentId());
        assertEquals(box(4, 700, 4, 12, 704, 12), first.bounds());
        var cursor = new DomainSnapshot.Cursor();
        var queries = new SnapshotQueries(service::snapshot, Runnable::run);
        int build = snapshot.flags().requireId(BuiltinFlags.BUILD_PLACE);
        for (int height : new int[]{Integer.MIN_VALUE, 319, 700, 704, 705, 707, 711, Integer.MAX_VALUE}) {
            Domain expected = height >= 700 && height <= 704 ? first : height >= 707 && height <= 711 ? second : plot;
            assertEquals(expected, snapshot.at(WORLD, 5, height, 5));
            assertEquals(expected, cursor.at(snapshot, WORLD, 5, height, 5));
            assertEquals(expected, queries.regionAt(WORLD, 5, height, 5).orElseThrow().domain());
            assertFalse(snapshot.checkPrivilege(WORLD, 5, height, 5, BOB, build));
            assertTrue(snapshot.checkPrivilege(WORLD, 5, height, 5, ALICE, build));
        }
        assertEquals(List.of(first, plot, town), queries.stackAt(WORLD, 5, 700, 5));
        assertEquals(plot, queries.flatAt(WORLD, 5, 5).orElseThrow());
        assertTrue(queries.nearby(WORLD, 5, Integer.MAX_VALUE, 5, 1).contains(plot));
        assertTrue(queries.nearby(WORLD, 5, Integer.MIN_VALUE, 5, 1).contains(plot));
        assertEquals(4, queries.intersecting(WORLD, DomainShape.flat(5, 5, 5, 5)).size());
        assertEquals(2, queries.containedIn(WORLD, plot.bounds().withHeight(600, 800)).size());
        assertTrue(queries.containedIn(WORLD, plot.bounds()).isEmpty());
        assertTrue(queries.enclosing(WORLD, DomainShape.flat(5, 5, 5, 5)).orElseThrow().isFlat());
        assertFalse(service.checkResize(snapshot, actor(ALICE), plot, column(4, 4, 10, 10), LIMITS, HEIGHT).isEmpty());
    }

    @Test
    void flatReshapeCannotDropProtectionOrIgnoreAHighNeighbor() {
        var high = new WorldBounds(-64, 1200);
        Domain neighbor = ok(service.create(actor(BOB), "sky", BOB, WORLD, box(20, 900, 0, 29, 910, 9), LimitProfile.UNLIMITED, high));
        flatWorld();
        Domain home = create(ALICE, "home", column(0, 0, 9, 9));
        var cursor = new DomainSnapshot.Cursor();
        assertEquals(home, cursor.at(service.snapshot(), WORLD, 5, -900, 5));
        assertTrue(cursor.staysInside(service.snapshot(), home, WORLD, 5, 900, 5));
        assertFalse(service.assessResize(service.snapshot(), actor(ALICE), home, DomainShape.of(home.bounds()), LIMITS, HEIGHT).failures().isEmpty());
        assertTrue(service.checkResize(service.snapshot(), actor(ALICE), home, column(0, 0, 23, 9), LIMITS, HEIGHT).stream()
                .anyMatch(problem -> problem instanceof Failure.Overlap overlap && overlap.conflicts().contains(neighbor.id())));
        var proposed = DomainShape.flat(0, 0, 14, 9);
        var preview = service.assessResize(service.snapshot(), actor(ALICE), home, proposed, LIMITS, HEIGHT);
        Domain enlarged = ok(service.reshape(actor(ALICE), home.id(), proposed, home.version(), LIMITS, HEIGHT, null));
        assertEquals(preview.shape(), enlarged.shape());
        assertEquals(column(0, 0, 14, 9), enlarged.bounds());
        assertEquals(enlarged, cursor.at(service.snapshot(), WORLD, 14, 5000, 1));
        ok(service.archive(ADMIN, home.id()));
        assertNull(cursor.at(service.snapshot(), WORLD, 14, 5000, 1));
        ok(service.restore(ADMIN, home.id(), high));
        assertEquals(home.id(), cursor.at(service.snapshot(), WORLD, 14, Integer.MIN_VALUE, 1).id());
    }

    @Test
    void regionHistoryClipsToRealParentAndDropsRedoAfterBranching() {
        var footprint = DomainShape.of(box(0, 0, 0, 9, 9, 9)).subtract(column(3, 3, 6, 6));
        var clipped = RegionDraft.clip(DomainShape.of(box(-1, 3, -1, 10, 5, 10)), footprint);
        assertEquals(252, clipped.volume());
        assertFalse(clipped.contains(5, 4, 5));
        var draft = new RegionDraft(WORLD, null, 0, clipped, null);
        draft.start(RegionDraft.Operation.ADD, 0);
        var next = draft.preview(box(9, 3, 0, 11, 5, 9));
        assertEquals(312, next.volume());
        draft.stage(next);
        draft.undo();
        assertEquals(clipped, draft.shape());
        draft.redo();
        assertEquals(next, draft.shape());
        draft.undo();
        draft.stage(clipped.rename(clipped.regions().getFirst().id(), "left"));
        assertFalse(draft.canRedo());
        assertEquals(draft.shape(), RegionDraft.restore(draft.save()).shape());
    }

    @Test
    void pinnedCreationNeverSilentlyChangesParentOrCreatesOnEmptyLand() {
        Domain parent = create(ALICE, "base", box(0, 0, 0, 19, 60, 19));
        var lock = Draft.Parent.of(parent);
        var elsewhere = DomainShape.of(box(60, 1, 60, 69, 8, 69));
        assertInstanceOf(Failure.OutsideParent.class, err(service.create(actor(ALICE), "wrong", ALICE, WORLD, elsewhere,
                RuleSet.EMPTY, LIMITS, HEIGHT, true, null, lock)).getFirst());
        create(ALICE, "inner", box(1, 1, 1, 15, 50, 15));
        var inside = DomainShape.of(box(2, 2, 2, 9, 9, 9));
        assertInstanceOf(Failure.Overlap.class, DomainService.checkParent(writer.snapshot(), WORLD, inside, lock));
        assertInstanceOf(Failure.Stale.class, DomainService.checkParent(writer.snapshot(), WORLD, inside, new Draft.Parent(parent.id(), 0)));
        assertInstanceOf(Failure.Overlap.class, DomainService.checkParent(writer.snapshot(), WORLD, inside, Draft.Parent.of(null)));
        assertEquals(2, writer.snapshot().size());
    }

    @Test
    void floorsAreAtomicWithCumulativeChecksAndInheritance() {
        Domain parent = create(ALICE, "tower", box(0, 0, 0, 15, 30, 15));
        var lock = Draft.Parent.of(parent);
        var invalid = new DomainService.Floors(lock, 0, 10, 4, 0, "unit_{n}", DomainSettings.DEFAULT);
        assertInstanceOf(Failure.OutsideParent.class, err(service.createFloors(actor(ALICE), invalid, LIMITS, HEIGHT, Money.ZERO)).getFirst());
        assertEquals(1, writer.snapshot().size());
        var floors = new DomainService.Floors(lock, 0, 5, 4, 1, "unit_{n}", DomainSettings.INDEPENDENT);
        assertFalse(service.previewFloors(writer.snapshot(), actor(BOB), floors, LIMITS, HEIGHT, NOW).isOk());
        assertFalse(service.createFloors(actor(ALICE), floors, LIMITS, HEIGHT, Money.of("1")).join().isOk());
        assertEquals(1, writer.snapshot().size());
        ok(service.createFloors(actor(ALICE), floors, LIMITS, HEIGHT, Money.ZERO));
        assertEquals(2, store.history.size());
        assertEquals(4, writer.snapshot().children(parent.id()).size());
        Domain third = writer.snapshot().byName("unit_3").orElseThrow();
        assertEquals(box(0, 12, 0, 15, 16, 15), third.bounds());
        assertTrue(third.settings().isIndependent());
        assertEquals(parent, writer.snapshot().at(WORLD, 4, 11, 5));
        assertFalse(service.createFloors(actor(ALICE), floors, LIMITS, HEIGHT, Money.ZERO).join().isOk());
        assertEquals(5, writer.snapshot().size());
    }

    @Test
    void attachmentUpdatesCompareVersionsOnTheWriter() {
        Domain base = create(ALICE, "data", column(0, 0, 15, 15));
        Actor plugin = Actor.plugin("example");
        var first = Map.of("counter", Optional.of("1"));
        Domain updated = ok(service.setAttachments(plugin, base.id(), "example", first, base.version()));
        var second = Map.of("counter", Optional.of("2"));
        assertInstanceOf(Failure.Stale.class,
                err(service.setAttachments(plugin, base.id(), "example", second, base.version())).getFirst());
        assertEquals(updated, service.snapshot().domain(base.id()));
        assertEquals(Optional.of("2"), ok(service.setAttachments(plugin, base.id(), "example", second,
                updated.version())).attachments().get("example", "counter"));
    }

    @Test
    void onlyRegionNamesUseTheMetadataPathAndStillRequireOwnershipAndTheCurrentVersion() {
        Domain town = create(ALICE, "town", column(0, 0, 7, 15));
        var shape = town.shape().add("annex", column(8, 0, 15, 7));
        Domain expanded = ok(service.reshape(actor(ALICE), town.id(), shape, town.version(), LIMITS, HEIGHT, null));
        var named = shape.rename(2, " 仓库 ");
        assertInstanceOf(Failure.NoPermission.class, err(service.reshape(actor(BOB), town.id(), named,
                expanded.version(), LIMITS, HEIGHT, null)).getFirst());
        Domain updated = ok(service.reshape(actor(ALICE), town.id(), named, expanded.version(), LIMITS, HEIGHT, null));
        assertEquals(DomainService.REGION_RENAME, store.history.getLast().action());
        assertEquals("仓库", service.snapshot().at(WORLD, 9, 0, 5).shape().region(2).name());
        assertEquals(shape.region(1), updated.shape().region(1));
        assertEquals(shape.region(2).bounds(), updated.shape().region(2).bounds());
        assertInstanceOf(Failure.Stale.class, err(service.reshape(actor(ALICE), town.id(), shape,
                expanded.version(), LIMITS, HEIGHT, null)).getFirst());
        var cleared = ok(service.reshape(actor(ALICE), town.id(), named.rename(2, ""), updated.version(), LIMITS, HEIGHT, null));
        assertEquals("", cleared.shape().region(2).name());
        var changed = named.resize(2, column(8, 0, 15, 8));
        ok(service.reshape(actor(ALICE), town.id(), changed, cleared.version(), LIMITS, HEIGHT, null));
        assertEquals("resize", store.history.getLast().action());
    }

    @Test
    void multipleRegionsShareProtectionButNotTheirEnvelope() {
        Domain town = create(ALICE, "shape", column(0, 0, 7, 15));
        var shape = town.shape().add("annex", column(8, 0, 15, 7));
        var actor = actor(ALICE);
        Domain expanded = ok(service.reshape(actor, town.id(), shape, town.version(), LIMITS, HEIGHT, null));
        var snapshot = service.snapshot();
        assertEquals(1, snapshot.intersecting(WORLD, shape.envelope()).size());
        assertEquals(expanded, snapshot.at(WORLD, 9, 0, 5));
        assertNull(snapshot.at(WORLD, 9, 0, 9));
        var cursor = new DomainSnapshot.Cursor();
        assertEquals(expanded, cursor.at(snapshot, WORLD, 9, 0, 5));
        assertNull(cursor.at(snapshot, WORLD, 9, 0, 9));
        assertInstanceOf(Failure.Stale.class, err(service.reshape(actor, town.id(), shape, town.version(), LIMITS, HEIGHT, null)).getFirst());
        assertFalse(err(service.reshape(actor(BOB), town.id(), shape.remove(2), expanded.version(), LIMITS, HEIGHT, null)).isEmpty());
        Domain child = create(ALICE, "crossing", column(4, 1, 11, 6));
        assertEquals(town.id(), child.parentId());
        assertInstanceOf(Failure.WouldOrphanChildren.class, err(service.reshape(actor, town.id(), shape.remove(2),
                expanded.version(), LIMITS, HEIGHT, null)).getFirst());
    }

    @Test
    void multiRegionCreationChecksAllPartsBeforePublishing() {
        var shape = DomainShape.of(column(0, 0, 7, 15)).add("annex", column(8, 0, 15, 7));
        Domain neighbor = create(ALICE, "neighbor", column(8, 8, 15, 15));
        var overlapping = shape.add("", column(8, 8, 15, 11));
        assertInstanceOf(Failure.Overlap.class, err(service.create(actor(ALICE), "town", ALICE, WORLD,
                overlapping, RuleSet.EMPTY, LIMITS, HEIGHT, true, null)).getFirst());
        assertEquals(1, store.history.size());
        var town = ok(service.create(actor(ALICE), "town", ALICE, WORLD, shape, RuleSet.EMPTY, LIMITS, HEIGHT, true, null));
        assertEquals(2, store.history.size());
        assertEquals(neighbor, service.snapshot().at(WORLD, 12, 0, 12));
        var nested = DomainShape.of(column(2, 0, 7, 11)).add("", column(8, 0, 11, 5));
        var child = ok(service.create(actor(ALICE), "nested", ALICE, WORLD, nested, RuleSet.EMPTY, LIMITS, HEIGHT, true, null));
        assertEquals(town.id(), child.parentId());
        assertEquals(5, DomainRules.regionCount(service.snapshot(), ALICE));
    }

    @Test
    void structureEditsAreAtomicAndKeepSpatialEntriesInOneChunk() {
        Domain first = create(ALICE, "first", column(0, 0, 7, 7));
        Domain second = create(ALICE, "second", column(8, 0, 15, 7));
        Domain merged = ok(service.merge(actor(ALICE), new DomainAction.MergeDomains(first.id(), first.version(),
                second.id(), second.version(), LIMITS, HEIGHT)));
        assertNull(service.snapshot().domain(second.id()));
        assertEquals(2, merged.shape().regions().size());
        assertEquals(merged, service.snapshot().at(WORLD, 10, 0, 4));
        Domain split = ok(service.separate(actor(ALICE), new DomainAction.SeparateDomain(merged.id(), merged.version(),
                2, "separated", LIMITS, HEIGHT)));
        assertEquals(split, service.snapshot().at(WORLD, 10, 0, 4));
        assertEquals(first.id(), service.snapshot().at(WORLD, 1, 0, 4).id());
        assertEquals(3, service.snapshot().domain(first.id()).shape().nextId());
    }

    @Test
    void compoundEditsPublishExactlyOneVersionOrNothing() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        var invalid = new DomainEdit.Patch(town.version(), "lost", BOB, List.of(new DomainEdit.Rule(Flags.BREAK, TriState.DENY, true)));
        assertInstanceOf(Failure.InvalidRequest.class, err(service.patch(actor(ALICE), town.id(), invalid, LIMITS)).getFirst());
        assertEquals(town, service.snapshot().domain(town.id()));
        assertNull(service.snapshot().member(town.id(), BOB));
        var patch = new DomainEdit.Patch(town.version(), "city", BOB, List.of(new DomainEdit.Rule(Flags.BREAK, TriState.ALLOW, false)));
        assertInstanceOf(Failure.NoPermission.class, err(service.patch(actor(BOB), town.id(), patch, LIMITS)).getFirst());
        Domain updated = ok(service.patch(actor(ALICE), town.id(), patch, LIMITS));
        assertEquals(town.version() + 1, updated.version());
        assertEquals("city", updated.name());
        assertEquals(BOB, service.snapshot().member(town.id(), BOB).player());
        assertInstanceOf(Failure.Stale.class, err(service.patch(actor(ALICE), town.id(), patch, LIMITS)).getFirst());
        assertEquals(2, store.history.size());
        var removal = new DomainEdit.Patch(updated.version(), null, null, List.of(), BOB);
        assertInstanceOf(Failure.NoPermission.class, err(service.patch(actor(BOB), town.id(), removal, LIMITS)).getFirst());
        Domain removed = ok(service.patch(actor(ALICE), town.id(), removal, LIMITS));
        assertEquals(updated.version() + 1, removed.version());
        assertNull(service.snapshot().member(town.id(), BOB));
    }

    @Test
    void publicQueriesPinBatchesAndUseTheSameRulesAsSingleChecks() {
        Domain town = create(ALICE, "town", column(-100, -100, 99, 99));
        Domain child = create(ALICE, "child", column(1, 1, 10, 10));
        var queries = new SnapshotQueries(service::snapshot, Runnable::run);
        assertEquals(List.of(child, town), queries.stackAt(WORLD, 4, 64, 4));
        assertEquals(List.of(child), queries.descendants(town.id()));
        assertEquals(town, queries.root(child.id()).orElseThrow());
        assertEquals(2, queries.inChunk(WORLD, 0, 0).size());
        assertEquals(child, queries.enclosing(WORLD, child.bounds()).orElseThrow());
        assertEquals(List.of(town), queries.search().owner(ALICE).world(WORLD).topLevelOnly().find().toCompletableFuture().join());
        assertTrue(queries.definition(Flags.BREAK).orElseThrow().enabled());
        var batch = queries.batch(BOB, WORLD, Flags.BREAK);
        var environment = queries.environmentBatch(WORLD, Flags.FLOW_IN);
        for (int east = -200; east <= 200; east++) {
            assertEquals(queries.check(BOB, WORLD, east, 64, 5, Flags.BREAK), batch.check(east, 64, 5));
            assertEquals(queries.checkEnvironment(WORLD, east, 64, 5, Flags.FLOW_IN), environment.check(east, 64, 5));
        }
        ok(service.setRule(actor(ALICE), town.id(), new RuleSubject.Guest(), Flags.BREAK, TriState.ALLOW));
        assertFalse(batch.check(50, 64, 5));
        assertTrue(queries.batch(BOB, WORLD, Flags.BREAK).check(50, 64, 5));
    }

    @Test
    void createPicksDeepestEnclosingParentAndRequiresChildCreate() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        Domain farm = create(ALICE, "farm", column(10, 10, 50, 50));
        Domain shed = create(ALICE, "shed", box(12, 60, 12, 20, 70, 20));
        assertEquals(town.id(), farm.parentId());
        assertEquals(farm.id(), shed.parentId());
        assertEquals(List.of(new Failure.NoPermission(town.id(), false)),
                err(service.create(actor(BOB), "squat", BOB, WORLD, column(60, 60, 70, 70), LIMITS, HEIGHT)));
        assertInstanceOf(Failure.Overlap.class,
                err(service.create(actor(BOB), "edge", BOB, WORLD, column(90, 0, 120, 20), LIMITS, HEIGHT)).getFirst());
        assertEquals(List.of("create", "create", "create"), store.history.stream().map(HistoryEntry::action).toList());
    }

    @Test
    void concurrentOverlappingCreatesNeverBothSucceed() {
        List<CompletableFuture<Result<Domain, List<Failure>>>> attempts = new ArrayList<>();
        store.gate = new CountDownLatch(1);
        for (int i = 0; i < 4; i++) {
            attempts.add(service.create(actor(BOB), "same" + i, BOB, WORLD, column(i, i, 30 + i, 30 + i), LIMITS, HEIGHT));
        }
        store.gate.countDown();
        assertEquals(1, attempts.stream().filter(f -> f.join().isOk()).count());
    }

    @Test
    void fullQueueReportsBusyInsteadOfPilingUp() {
        store.gate = new CountDownLatch(1);
        List<CompletableFuture<Result<Domain, List<Failure>>>> attempts = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            attempts.add(service.create(ADMIN, "n" + i, ALICE, WORLD, column(i * 100, 0, i * 100 + 9, 9), LIMITS, HEIGHT));
        }
        assertEquals(List.of(new Failure.ServerBusy()), err(attempts.getLast()));
        store.gate.countDown();
        assertTrue(attempts.getFirst().join().isOk());
    }

    @Test
    void storageFailureLeavesTheSnapshotUntouched() {
        store.failing = true;
        assertEquals(List.of(new Failure.StorageError()),
                err(service.create(actor(ALICE), "town", ALICE, WORLD, column(0, 0, 9, 9), LIMITS, HEIGHT)));
        assertEquals(0, service.snapshot().size());
        store.failing = false;
        create(ALICE, "town", column(0, 0, 9, 9));
    }

    @Test
    void managersManageMembersButOnlyTheOwnerAppointsManagersOrResizes() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        ok(service.addMember(actor(ALICE), town.id(), BOB, null, LIMITS));
        assertEquals(List.of(new Failure.NoPermission(town.id(), false)),
                err(service.addMember(actor(BOB), town.id(), CAROL, null, LIMITS)));
        ok(service.setMemberManager(actor(ALICE), town.id(), BOB, true));
        ok(service.addMember(actor(BOB), town.id(), CAROL, null, LIMITS));
        assertEquals(List.of(new Failure.NoPermission(town.id(), true)),
                err(service.setMemberManager(actor(BOB), town.id(), CAROL, true)));
        assertEquals(List.of(new Failure.NoPermission(town.id(), true)),
                err(service.resize(actor(BOB), town.id(), column(0, 0, 50, 50), null, LIMITS, HEIGHT)));
        assertEquals(List.of(new Failure.NoPermission(town.id(), true)),
                err(service.setRule(actor(BOB), town.id(), new RuleSubject.OfMember(BOB), BuiltinFlags.BUILD,
                        TriState.DENY)), "管理者不能修改管理者的权限");
        assertInstanceOf(Failure.LimitExceeded.class,
                err(service.addMember(actor(ALICE), town.id(), DAVE, null, LIMITS)).getFirst(), "成员上限为 2");
        ok(service.removeMember(actor(CAROL), town.id(), CAROL));
        assertNull(service.snapshot().member(town.id(), CAROL), "成员可以自己退出");
    }

    /// 名称和外观一起保存：有一项不行就都不变。
    @Test
    void nameAndAppearanceAreSavedTogether() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        create(ALICE, "taken", column(100, 100, 109, 109));
        ok(service.addMember(actor(ALICE), town.id(), BOB, null, LIMITS));
        ok(service.setMemberManager(actor(ALICE), town.id(), BOB, true));

        assertFalse(err(service.decorate(actor(ALICE), town.id(), "taken", "新名字", old -> old)).isEmpty());
        assertEquals(List.of(new Failure.NoPermission(town.id(), true)),
                err(service.decorate(actor(BOB), town.id(), "bobs", "新名字", old -> old)), "管理者不能改领地名");
        assertNull(service.snapshot().domain(town.id()).displayName(), "失败时显示名称也不变");

        assertEquals("新名字", ok(service.decorate(actor(BOB), town.id(), "town", "新名字", old -> old)).displayName(), "名称没变时管理者可以改外观");
        int records = store.history.size();
        Domain renamed = ok(service.decorate(actor(ALICE), town.id(), "city", "都城", old -> old));
        assertEquals("city", renamed.name());
        assertEquals("都城", renamed.displayName());
        assertEquals(records + 1, store.history.size(), "只有一条历史记录");
    }

    /// 管理者只能选择已有的身份，不能借此影响主人的其他领地，也不能碰别的管理者。
    @Test
    void managersOnlyChooseRoles() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        ok(service.addMember(actor(ALICE), town.id(), BOB, null, LIMITS));
        ok(service.addMember(actor(ALICE), town.id(), CAROL, null, LIMITS));
        ok(service.setMemberManager(actor(ALICE), town.id(), BOB, true));
        RoleId builder = new RoleId("builder");
        ok(service.setMemberRole(actor(BOB), town.id(), CAROL, builder));
        assertEquals(builder, service.snapshot().member(town.id(), CAROL).role());
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.no_role")),
                err(service.setMemberRole(actor(BOB), town.id(), CAROL, new RoleId("gone"))));
        ok(service.setMemberManager(actor(ALICE), town.id(), CAROL, true));
        assertEquals(List.of(new Failure.NoPermission(town.id(), true)),
                err(service.setMemberRole(actor(BOB), town.id(), CAROL, builder)));
        ok(service.setMemberRole(actor(ALICE), town.id(), CAROL, RoleId.VISITOR));
        assertNull(service.snapshot().member(town.id(), CAROL).role());
        assertTrue(service.snapshot().member(town.id(), CAROL).manager(), "更换游戏身份不能隐式撤销管理权限");
        ok(service.setMemberManager(actor(ALICE), town.id(), CAROL, false));
        assertFalse(service.snapshot().member(town.id(), CAROL).manager());
    }

    @Test
    void adminRulesRequireTheRightServerAndDoNotBypassMembershipOrEditingChecks() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(service.addMember(actor(ALICE), town.id(), BOB, null, LimitProfile.UNLIMITED));
        var member = new RuleSubject.OfMember(BOB);
        var flag = BuiltinFlags.GRANT_FLIGHT;
        var scope = new AdminScope(false, java.util.Set.of(SERVER));
        var local = actor(ALICE).withScope(scope);
        var other = new AdminScope(false, java.util.Set.of(new cn.chlchun.yiyundomain.core.model.ServerId("other")));
        for (var denied : List.of(actor(ALICE), actor(ALICE).withScope(other),
                actor(ALICE).limited(java.util.Set.of("management"), Long.MAX_VALUE))) {
            assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.flag_admin_only")),
                    err(service.setRule(denied, town.id(), member, flag, TriState.ALLOW)));
        }
        assertFalse(local.bypassChecks());
        assertInstanceOf(Failure.NoPermission.class, err(service.setRule(actor(CAROL).withScope(scope), town.id(), member, flag, TriState.ALLOW)).getFirst());
        ok(service.setRule(local, town.id(), member, flag, TriState.ALLOW));
        assertEquals(TriState.ALLOW, service.snapshot().member(town.id(), BOB).overrides().get(flag));
        ok(service.setRule(local, town.id(), member, flag, TriState.INHERIT));
        assertEquals(TriState.INHERIT, service.snapshot().member(town.id(), BOB).overrides().get(flag));
        var original = service.snapshot().flags();
        assertTrue(writer.reconfigure(snapshot -> snapshot.reconfigure(original.withOverrides(Map.of(flag, FlagOverride.disabled())),
                WorldRules.NONE, Map.of())).join());
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.flag_locked")),
                err(service.setRule(local, town.id(), member, flag, TriState.ALLOW)));
        assertTrue(writer.reconfigure(snapshot -> snapshot.reconfigure(original, WorldRules.NONE, Map.of())).join());
        ok(service.freeze(ADMIN, town.id()));
        assertFalse(err(service.setRule(local, town.id(), member, flag, TriState.ALLOW)).isEmpty());
    }

    @Test
    void flightPolicyIsOneCheckedChangeAndNeverOverwritesOtherRules() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        var guest = new RuleSubject.Guest();
        var local = actor(ALICE).withScope(new AdminScope(false, java.util.Set.of(SERVER)));
        var original = ok(service.setRule(actor(ALICE), town.id(), guest, BuiltinFlags.CONTAINER_CHEST, TriState.ALLOW)).guestRules();
        var before = ok(service.setRule(actor(ALICE), town.id(), guest, BuiltinFlags.FLY, TriState.DENY)).guestRules();
        int records = store.history.size();
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.flag_admin_only")),
                err(service.setFlight(actor(ALICE), town.id(), guest, DomainFlight.Policy.GRANT)));
        assertEquals(before, service.snapshot().domain(town.id()).guestRules());
        var granted = ok(service.setFlight(local, town.id(), guest, DomainFlight.Policy.GRANT)).guestRules();
        assertEquals(records + 1, store.history.size());
        assertEquals(TriState.ALLOW, granted.get(BuiltinFlags.GRANT_FLIGHT));
        assertEquals(TriState.ALLOW, granted.get(BuiltinFlags.FLY));
        assertFalse(err(service.setFlight(actor(ALICE), town.id(), guest, null)).isEmpty());
        assertEquals(granted, service.snapshot().domain(town.id()).guestRules());
        var pass = ok(service.setFlight(local, town.id(), guest, DomainFlight.Policy.PASS_THROUGH)).guestRules();
        assertEquals(TriState.ALLOW, pass.get(BuiltinFlags.FLY));
        assertEquals(TriState.DENY, pass.get(BuiltinFlags.GRANT_FLIGHT));
        var deny = ok(service.setFlight(local, town.id(), guest, DomainFlight.Policy.DENY)).guestRules();
        assertEquals(TriState.DENY, deny.get(BuiltinFlags.FLY));
        assertEquals(TriState.DENY, deny.get(BuiltinFlags.GRANT_FLIGHT));
        assertEquals(original, ok(service.setFlight(local, town.id(), guest, null)).guestRules());
        var flags = service.snapshot().flags();
        for (var key : List.of(BuiltinFlags.FLY, BuiltinFlags.GRANT_FLIGHT)) {
            assertTrue(writer.reconfigure(snapshot -> snapshot.reconfigure(flags.withOverrides(Map.of(key, FlagOverride.disabled())),
                    WorldRules.NONE, Map.of())).join());
            assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.flag_locked")),
                    err(service.setFlight(local, town.id(), guest, DomainFlight.Policy.GRANT)));
            assertEquals(original, service.snapshot().domain(town.id()).guestRules());
        }
    }

    @Test
    void rulesTakeEffectImmediatelyAndRejectWrongKinds() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        int chest = service.snapshot().flags().requireId(BuiltinFlags.CONTAINER_CHEST);
        assertFalse(service.snapshot().checkPrivilege(WORLD, 5, 5, 5, BOB, chest));
        ok(service.setRule(actor(ALICE), town.id(), new RuleSubject.Guest(), BuiltinFlags.CONTAINER, TriState.ALLOW));
        assertTrue(service.snapshot().checkPrivilege(WORLD, 5, 5, 5, BOB, chest));
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.wrong_flag_kind")),
                err(service.setRule(actor(ALICE), town.id(), new RuleSubject.Guest(), BuiltinFlags.EXPLOSION,
                        TriState.ALLOW)));
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.unknown_flag")),
                err(service.setRule(actor(ALICE), town.id(), new RuleSubject.Guest(), FlagKey.of("x", "y"),
                        TriState.ALLOW)));
    }

    /// 管理员把内容退回到以前：名称、范围、权限和成员一起恢复，主人不变；期间又被改过时不恢复。
    @Test
    void administratorsCanRewindTheContent() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(service.addMember(actor(ALICE), town.id(), BOB, null, LimitProfile.UNLIMITED));
        DomainRecord before = writer.snapshot().record(town.id());
        ok(service.removeMember(actor(ALICE), town.id(), BOB));
        ok(service.rename(actor(ALICE), town.id(), "ruined"));
        ok(service.resize(actor(ALICE), town.id(), column(0, 0, 4, 4), null, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
        long version = writer.snapshot().domain(town.id()).version();
        Revision revision = Revision.of(before);
        assertFalse(service.rewind(actor(ALICE), town.id(), version, revision, WorldBounds.OVERWORLD).join().isOk());
        assertInstanceOf(Failure.Stale.class, err(service.rewind(ADMIN, town.id(), version - 1, revision, WorldBounds.OVERWORLD)).getFirst());
        Domain squatter = create(CAROL, "TOWN", column(100, 0, 109, 9));
        assertInstanceOf(Failure.NameTaken.class, err(service.rewind(ADMIN, town.id(), version, revision, WorldBounds.OVERWORLD)).getFirst());
        ok(service.delete(actor(CAROL), squatter.id()));
        ok(service.rewind(ADMIN, town.id(), version, revision, WorldBounds.OVERWORLD));
        assertEquals(revision, Revision.of(writer.snapshot().record(town.id())));
    }

    @Test
    void frozenDomainsOnlyAcceptDeletionExceptForAdmins() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        assertEquals(List.of(new Failure.NoPermission(town.id(), true)),
                err(service.freeze(actor(ALICE), town.id())));
        ok(service.freeze(ADMIN, town.id()));
        assertEquals(List.of(new Failure.InvalidState(town.id(), DomainState.FROZEN)),
                err(service.rename(actor(ALICE), town.id(), "city")));
        ok(service.rename(ADMIN, town.id(), "city"));
        ok(service.delete(actor(ALICE), town.id()));
        assertEquals(0, service.snapshot().size());
    }

    @Test
    void archiveRestoreAndPurge() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        ok(service.archive(ADMIN, town.id()));
        assertNull(service.snapshot().at(WORLD, 5, 5, 5));
        assertInstanceOf(Failure.NameTaken.class, err(service.create(actor(BOB), "TOWN", BOB, WORLD,
                column(500, 500, 509, 509), LIMITS, HEIGHT)).getFirst(), "归档后名称继续占用");
        assertInstanceOf(Failure.InvalidState.class, err(service.delete(actor(ALICE), town.id())).getFirst());
        ok(service.restore(ADMIN, town.id(), HEIGHT));
        assertEquals(town.id(), service.snapshot().at(WORLD, 5, 5, 5).id());
        ok(service.archive(ADMIN, town.id()));
        ok(service.purge(ADMIN, town.id()));
        create(BOB, "town", column(0, 0, 9, 9));
    }

    @Test
    void staleDraftsAreRejectedAndTeleportMustBeInside() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        ok(service.setTeleport(actor(ALICE), town.id(), new Position(5.5, 64, 5.5, 0, 0)));
        assertEquals(List.of(new Failure.Stale(town.id(), 1, 2)),
                err(service.resize(actor(ALICE), town.id(), column(0, 0, 80, 80), 1L, LIMITS, HEIGHT)));
        assertInstanceOf(Failure.InvalidRequest.class, err(service.setTeleport(actor(ALICE), town.id(),
                new Position(-0.5, 64, 5.5, 0, 0))).getFirst());
        assertEquals(3, ok(service.resize(actor(ALICE), town.id(), column(0, 0, 80, 80), 2L, LIMITS, HEIGHT)).version());
    }

    @Test
    void recyclingNeverRestoresAdministrativeArchivesOrOccupiedLand() {
        Domain home = create(ALICE, "home", column(0, 0, 9, 9));
        err(service.recycle(actor(BOB), home.id(), home.version(), false, LIMITS, HEIGHT));
        var recycled = ok(service.recycle(actor(ALICE), home.id(), home.version(), false, LIMITS, HEIGHT));
        assertTrue(DomainService.recycled(recycled));
        Domain other = create(BOB, "other", home.bounds());
        err(service.recycle(actor(ALICE), home.id(), recycled.version(), true, LIMITS, HEIGHT));
        ok(service.delete(actor(BOB), other.id()));
        var active = ok(service.recycle(actor(ALICE), home.id(), recycled.version(), true, LIMITS, HEIGHT));
        assertEquals(DomainState.ACTIVE, active.state());
        assertFalse(DomainService.recycled(active));
        Domain archived = ok(service.archive(ADMIN, home.id()));
        err(service.recycle(actor(ALICE), home.id(), archived.version(), true, LIMITS, HEIGHT));
    }

    @Test
    void recyclingSurvivesMemberCleanupButNotAdministrativeRestoreAndRearchive() {
        Domain home = create(ALICE, "home", column(0, 0, 9, 9));
        ok(service.addMember(actor(ALICE), home.id(), BOB, NOW, LIMITS));
        long version = service.snapshot().domain(home.id()).version();
        var archived = ok(service.recycle(actor(ALICE), home.id(), version, false, LIMITS, HEIGHT));
        assertEquals(1, ok(service.expireMembers()));
        Domain cleaned = service.snapshot().domain(home.id());
        assertTrue(DomainService.recycled(cleaned));
        err(service.recycle(actor(ALICE), home.id(), archived.version(), true, LIMITS, HEIGHT));
        ok(service.recycle(actor(ALICE), home.id(), cleaned.version(), true, LIMITS, HEIGHT));
        version = service.snapshot().domain(home.id()).version();
        ok(service.recycle(actor(ALICE), home.id(), version, false, LIMITS, HEIGHT));
        ok(service.restore(ADMIN, home.id(), HEIGHT));
        assertFalse(DomainService.recycled(ok(service.archive(ADMIN, home.id()))));
    }

    @Test
    void expiredGrantsStopBeforeTheMaintenanceSweep() {
        Domain home = create(ALICE, "home", column(0, 0, 9, 9));
        ok(service.addMember(actor(ALICE), home.id(), BOB, java.time.Instant.ofEpochMilli(1), LIMITS));
        var snapshot = service.snapshot();
        var flag = BuiltinFlags.BUILD_PLACE;
        assertFalse(snapshot.privilegeAt(WORLD, home, BOB, snapshot.flags().requireId(flag)));
        assertFalse(snapshot.explainPrivilege(home, BOB, flag).allowed());
        assertEquals(cn.chlchun.yiyundomain.core.permission.Role.GUEST,
                cn.chlchun.yiyundomain.core.permission.Role.of(snapshot, home, BOB));
    }

    @Test
    void temporaryAccessDoesNotGiveTheDefaultRoleOrOverwriteMembers() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        err(service.temporaryAccess(actor(BOB), town.id(), CAROL, BuiltinFlags.BUILD_PLACE, 20, LIMITS));
        err(service.temporaryAccess(actor(ALICE), town.id(), CAROL, BuiltinFlags.BUILD_PLACE, -1, LIMITS));
        ok(service.temporaryAccess(actor(ALICE), town.id(), CAROL, BuiltinFlags.BUILD_PLACE, 20, LIMITS));
        var member = service.snapshot().member(town.id(), CAROL);
        assertEquals(null, member.role());
        assertEquals(NOW.plusSeconds(1200), member.expiresAt());
        assertEquals(1, member.overrides().size());
        assertEquals(TriState.ALLOW, member.overrides().get(BuiltinFlags.BUILD_PLACE));
        err(service.temporaryAccess(actor(ALICE), town.id(), CAROL, BuiltinFlags.BUILD_PLACE, 5, LIMITS));
        assertEquals(member, service.snapshot().member(town.id(), CAROL));
    }

    @Test
    void expiredMembersAreRemoved() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        ok(service.addMember(actor(ALICE), town.id(), BOB, NOW, LIMITS));
        ok(service.addMember(actor(ALICE), town.id(), CAROL, NOW.plusSeconds(60), LIMITS));
        assertEquals(1, ok(service.expireMembers()));
        assertEquals(0, ok(service.expireMembers()));
        assertEquals(java.util.Set.of(CAROL), service.snapshot().record(town.id()).members().keySet());
    }

    @Test
    void flagsAndWorldRulesCanBeReloaded() {
        create(ALICE, "town", column(0, 0, 99, 99));
        int build = service.snapshot().flags().requireId(BuiltinFlags.BUILD_PLACE);
        assertFalse(service.snapshot().checkPrivilege(WORLD, 5, 5, 5, BOB, build));
        assertTrue(service.snapshot().checkPrivilege(WORLD, 500, 5, 500, BOB, build));
        WorldRules closed = new WorldRules(cn.chlchun.yiyundomain.core.model.RuleSet.builder()
                .deny(BuiltinFlags.BUILD).build(), cn.chlchun.yiyundomain.core.model.RuleSet.EMPTY);
        assertTrue(writer.reconfigure(s -> s.reconfigure(
                s.flags().withOverrides(Map.of(BuiltinFlags.BUILD_PLACE, FlagOverride.defaultValue(true))),
                WorldRules.NONE, Map.of(WORLD, closed))).join());
        assertFalse(service.snapshot().checkPrivilege(WORLD, 500, 5, 500, BOB, build), "荒野按新的世界规则");
        assertTrue(writer.reconfigure(s -> s.reconfigure(
                s.flags().withOverrides(Map.of(BuiltinFlags.BUILD_PLACE, FlagOverride.defaultValue(true))),
                WorldRules.NONE, Map.of())).join());
        assertTrue(service.snapshot().checkPrivilege(WORLD, 5, 5, 5, BOB, build), "新的默认值生效");
        assertTrue(service.snapshot().checkPrivilege(WORLD, 500, 5, 500, BOB, build));
    }
}
