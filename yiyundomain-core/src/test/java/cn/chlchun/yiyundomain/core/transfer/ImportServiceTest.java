package cn.chlchun.yiyundomain.core.transfer;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Attachments;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.NamePolicy;
import cn.chlchun.yiyundomain.core.rules.ProtectedAreas;
import cn.chlchun.yiyundomain.core.rules.RegionPolicy;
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
import cn.chlchun.yiyundomain.core.transfer.ForeignData.ForeignDomain;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.TargetWorld;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ImportServiceTest {
    private static final TargetWorld TARGET = new TargetWorld(WORLD, WorldBounds.OVERWORLD);
    private static final DomainShape HOUSE = DomainShape.of(box(0, 0, 0, 9, 9, 9)).add("garden", box(20, 0, 0, 29, 9, 9));
    private static final ForeignDomain ROOT = new ForeignDomain("residence:root", null, ALICE, "My Home", "old", TARGET, HOUSE,
            new Position(14, 1, 1, 0, 0), NOW.minusSeconds(500));
    private static final ForeignDomain CHILD = new ForeignDomain("residence:shop", ROOT.source(), BOB, "shop", "old", TARGET,
            DomainShape.of(box(21, 0, 0, 22, 1, 1)), new Position(21, 0, 0, 90, 0), null);

    private final DomainWriter writer = new DomainWriter(new DomainStore() {
        @Override public List<DomainRecord> loadAll() { return List.of(); }
        @Override public void commit(DomainSnapshot before, Commit commit) { assertTrue(commit.payments().isEmpty()); }
    }, Fixtures.empty(), Clock.fixed(NOW, ZoneOffset.UTC), 64);
    private final ImportService imports = imports(new RegionPolicy(8, 4, 128, RegionPolicy.Connectivity.UNRESTRICTED, 0));

    private ImportService imports(RegionPolicy policy) {
        DomainRules rules = new DomainRules(NamePolicy.DEFAULT, ProtectedAreas.NONE, List.of(), 65536, 64, _ -> true, policy);
        return new ImportService(new DomainService(writer, SERVER, rules));
    }

    @BeforeEach void start() { writer.start(); }
    @AfterEach void stop() throws InterruptedException { assertTrue(writer.stop(Duration.ofSeconds(10))); }

    private ImportReport run(String batch, ForeignDomain... claims) throws Exception {
        ForeignData data = new ForeignData(List.of(claims), List.of(), List.of());
        int before = writer.snapshot().size();
        ImportReport preview = imports.preview(data, NOW);
        assertEquals(before, writer.snapshot().size());
        ImportReport result = imports.run(Actor.system(), data, batch).get(10, TimeUnit.SECONDS).value();
        assertEquals(preview, result);
        return result;
    }

    private void put(Domain domain) throws Exception {
        assertTrue(writer.submit((_, now) -> Result.ok(new DomainWriter.Plan<>(ChangeSet.upsert(DomainRecord.of(domain)),
                new HistoryEntry(domain.id(), Actor.system(), "change", now), _ -> true))).get(10, TimeUnit.SECONDS).isOk());
    }

    @Test
    void keepsOwnershipAndActualGeometryButUsesLiveServerRules() throws Exception {
        ForeignDomain same = new ForeignDomain("home", ROOT.source(), ALICE, "My_Home", "old", TARGET,
                DomainShape.of(box(1, 0, 1, 2, 1, 2)), null, null);
        ImportReport report = run("res-a", CHILD, ROOT, same);
        assertEquals(3, report.domains());
        assertEquals(2, report.children());
        assertEquals(4, report.regions());
        assertEquals(2, report.owners().size());
        DomainSnapshot snapshot = writer.snapshot();
        Domain root = snapshot.byName("My_Home").orElseThrow();
        Domain shop = snapshot.byName("shop").orElseThrow();
        assertEquals(ROOT.createdAt(), root.createdAt());
        assertEquals(HOUSE, root.shape());
        assertNull(snapshot.at(WORLD, 15, 0, 0));
        assertNull(root.teleport());
        assertEquals(CHILD.teleport(), shop.teleport());
        assertEquals(root.id(), shop.parentId());
        assertEquals(BOB, shop.owner());
        assertEquals(DomainSettings.INDEPENDENT, shop.settings());
        assertEquals(DomainSettings.DEFAULT, snapshot.byName("My_Home-2").orElseThrow().settings());
        assertTrue(snapshot.records().stream().allMatch(record -> record.members().isEmpty() && record.spent().isZero()
                && record.domain().guestRules().isEmpty() && record.domain().envRules().isEmpty()));
        FlagKey place = FlagKey.builtin("build.place");
        assertFalse(snapshot.explainPrivilege(shop, ALICE, place).allowed());
        assertTrue(snapshot.explainPrivilege(shop, BOB, place).allowed());
        var changed = snapshot.reconfigure(Fixtures.flags(), new WorldRules(RuleSet.EMPTY,
                RuleSet.EMPTY.with(place, TriState.ALLOW)), Map.of());
        assertTrue(changed.explainPrivilege(shop, ALICE, place).allowed());
    }

    @Test
    void rejectsHolesEqualParentsOverlapOrphansCyclesAndUnsafeHeights() throws Exception {
        ImportReport report = run("res-a", ROOT,
                new ForeignDomain("hole", ROOT.source(), BOB, "hole", "old", TARGET, DomainShape.of(box(9, 1, 1, 20, 2, 2)), null, null),
                new ForeignDomain("equal", ROOT.source(), BOB, "equal", "old", TARGET, HOUSE, null, null),
                new ForeignDomain("overlap", null, BOB, "overlap", "old", TARGET, HOUSE, null, null),
                new ForeignDomain("orphan", "missing", BOB, "orphan", "old", TARGET, HOUSE, null, null),
                new ForeignDomain("cycle", "cycle", BOB, "cycle", "old", TARGET, HOUSE, null, null),
                new ForeignDomain("high", null, BOB, "high", "old", TARGET, DomainShape.of(box(1, 320, 1, 2, 321, 2)), null, null),
                new ForeignDomain("unloaded", null, BOB, "gone", "missing_world", null, HOUSE, null, null));
        assertEquals(7, report.skipped());
        assertTrue(report.issues().contains(new ImportReport.Issue(ImportReport.Kind.WORLD, "gone", "missing_world")));
        assertEquals(1, writer.snapshot().size());
    }

    @Test
    void honorsSafetySettingsWithoutSplittingOrClippingClaims() {
        ForeignData data = new ForeignData(List.of(ROOT), List.of(), List.of());
        assertEquals(1, imports(RegionPolicy.DEFAULT).preview(data, NOW).domains());
        var strict = new RegionPolicy(8, 4, 64, RegionPolicy.Connectivity.CONNECTED, 16);
        assertEquals("connectivity=CONNECTED", imports(strict).preview(data, NOW).issues().getFirst().detail());
        var single = new RegionPolicy(1, 1, 10, RegionPolicy.Connectivity.UNRESTRICTED, 0);
        assertEquals("max-regions=1", imports(single).preview(data, NOW).issues().getFirst().detail());
        var capped = new RegionPolicy(2, 1, 1, RegionPolicy.Connectivity.UNRESTRICTED, 0);
        assertEquals("max-owner-regions=1", imports(capped).preview(data, NOW).issues().getFirst().detail());
        assertEquals(0, writer.snapshot().size());
    }

    @Test
    void changingTheWorldMappingDoesNotCreateAnotherCopy() throws Exception {
        TargetWorld other = new TargetWorld(Fixtures.WORLD_2, WorldBounds.OVERWORLD);
        for (String source : List.of("dominion:17", "residence:town")) {
            run("first", new ForeignDomain(source, null, ALICE, "town", "old", TARGET, HOUSE, null, null));
            var report = run("again", new ForeignDomain(source, null, ALICE, "town", "old", other, HOUSE, null, null));
            assertEquals(ImportReport.Kind.REMAPPED, report.issues().getFirst().kind());
            assertEquals(1, writer.snapshot().size());
            assertEquals(1, imports.undo(Actor.system(), "first").get().value().removed());
        }
    }

    @Test
    void retryCanAddMissingChildAndUndoKeepsChangedTrees() throws Exception {
        run("res-one", ROOT);
        assertEquals(1, run("res-two", ROOT, CHILD).existing());
        assertEquals(2, run("res-three", ROOT, CHILD).existing());
        assertEquals(Map.of("res-one", 1, "res-two", 1), imports.batches());
        assertEquals(1, imports.undo(Actor.system(), "res-one").get().value().kept());
        assertEquals(1, imports.undo(Actor.system(), "res-two").get().value().removed());
        Domain root = writer.snapshot().byName("My_Home").orElseThrow();
        put(root.withOwner(BOB, NOW));
        assertEquals(1, imports.undo(Actor.system(), "res-one").get().value().kept());
        assertEquals(BOB, writer.snapshot().domain(root.id()).owner());
    }

    @Test
    void recognizesPreviouslyImportedSourcesAndUndoesUnchangedBatches() throws Exception {
        put(Fixtures.top("old", ALICE, box(10, 0, 0, 11, 1, 1)).amend(editor -> editor.attachments(Attachments.EMPTY
                .put("yiyundomain", "import-source", "dominion:42").put("yiyundomain", "import-batch", "dom-first"))));
        assertEquals(1, run("dom-new", new ForeignDomain("dominion:42", null, ALICE, "old", "old", TARGET, HOUSE, null, null)).existing());
        assertEquals(1, imports.undo(Actor.system(), "dom-first").get().value().removed());
        assertEquals(0, writer.snapshot().size());
    }

    @Test
    void bypassesPlayerQuotasAcrossBatches() throws Exception {
        ForeignDomain[] claims = IntStream.range(0, 105).mapToObj(index -> new ForeignDomain("dominion:" + index,
                null, ALICE, "town" + index, "old", TARGET, DomainShape.of(box(index, 0, 0, index, 0, 0)), null, null))
                .toArray(ForeignDomain[]::new);
        assertEquals(105, run("dom-a", claims).domains());
        assertEquals(105, run("dom-b", claims).existing());
        assertEquals(105, imports.undo(Actor.system(), "dom-a").get().value().removed());
    }
}
