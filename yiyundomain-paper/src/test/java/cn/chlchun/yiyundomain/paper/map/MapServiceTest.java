package cn.chlchun.yiyundomain.paper.map;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.MapConfig;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MapServiceTest {
    @TempDir Path directory;

    private MapConfig privacy(MapConfig.Visibility mode) throws Exception {
        var base = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        return new MapConfig(base.enabled(), base.adapters(), base.scope(), base.mappings(), base.display(),
                new MapConfig.Privacy(base.privacy().worlds(), base.privacy().frozen(), mode), base.layers(), base.templates(),
                base.intervalMs(), base.batchSize(), base.queueCapacity(), base.regionDivider());
    }

    @Test void privacyReloadRemovesPersonalFieldsAndUnpublishedClaims() throws Exception {
        var home = top("home", ALICE, column(0, 0, 9, 9)).amend(edit -> edit.appearance(new Appearance(null, "secret", null, null)));
        var source = snapshot(home);
        try (var maps = new MapService(() -> source, ignored -> "alice", privacy(MapConfig.Visibility.PUBLIC), (id, error) -> fail(error))) {
            assertEquals("alice", maps.find(home.id()).toCompletableFuture().get().orElseThrow().owner().orElseThrow());
            maps.configure(privacy(MapConfig.Visibility.NORMAL));
            var feature = maps.find(home.id()).toCompletableFuture().get().orElseThrow();
            assertTrue(feature.owner().isEmpty());
            assertTrue(feature.description().isEmpty());
            assertTrue(feature.memberCount().isEmpty());
            assertFalse(feature.popup().contains("alice"));
            assertFalse(feature.popup().contains("secret"));
            maps.configure(privacy(MapConfig.Visibility.PRIVATE));
            assertTrue(maps.snapshot().toCompletableFuture().get().features().isEmpty());
            assertTrue(maps.find(home.id()).toCompletableFuture().get().isEmpty());
        }
    }

    @Test void privateModeRequiresCurrentOwnerConsentForEveryAncestor() throws Exception {
        var projection = new MapProjection(privacy(MapConfig.Visibility.PRIVATE), ignored -> "alice");
        var consent = new Appearance.MapLook("", "", "", -1, false, false, false, false, ALICE);
        var home = top("home", ALICE, column(0, 0, 9, 9));
        var published = home.amend(edit -> edit.appearance(Appearance.EMPTY.withMap(consent)));
        var flat = child("flat", home, column(1, 1, 3, 3)).amend(edit -> edit.appearance(Appearance.EMPTY.withMap(consent)));
        assertNull(projection.project(snapshot(home, flat), DomainRecord.of(flat), null, NOW));
        assertNotNull(projection.project(snapshot(published, flat), DomainRecord.of(flat), null, NOW));
        var transferred = published.withOwner(BOB, NOW);
        assertNull(transferred.appearance().map().publishedBy());
        var returned = transferred.withOwner(ALICE, NOW.plusSeconds(1));
        assertNull(projection.project(snapshot(returned), DomainRecord.of(returned), null, NOW));
        var mismatched = transferred.amend(edit -> edit.appearance(Appearance.EMPTY.withMap(consent)));
        assertNull(projection.project(snapshot(mismatched), DomainRecord.of(mismatched), null, NOW));
    }

    @Test void publicQueriesNeverRevealHiddenClaims() throws Exception {
        var config = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        var visible = top("home", ALICE, column(0, 0, 9, 9));
        var hidden = top("secret", BOB, column(20, 0, 29, 9)).amend(edit -> edit.appearance(Appearance.EMPTY.withMap(
                new Appearance.MapLook("private", "", "", -1, true, true, true, true))));
        var coast = top("coast", BOB, column(40, 0, 49, 9)).amend(edit -> edit.appearance(Appearance.EMPTY.withMap(
                new Appearance.MapLook("Seaside Home", "", "", -1, false, true, false, false))));
        var source = snapshot(visible, hidden, coast);
        try (var maps = new MapService(() -> source, ignored -> "owner-name", config, (id, error) -> fail(error))) {
            var ordered = java.util.stream.Stream.of(visible.id(), coast.id()).sorted().toList();
            for (int offset = 0; offset < ordered.size(); offset++) {
                var page = maps.query().nameContains(" HOME ").minArea(100).offset(offset).limit(1).find().toCompletableFuture().get();
                assertEquals(List.of(ordered.get(offset)), page.features().stream().map(feature -> feature.id()).toList());
            }
            assertTrue(maps.query().nameContains("private").find().toCompletableFuture().get().features().isEmpty());
            assertTrue(maps.query().nameContains("seaside").owner("owner-name").find().toCompletableFuture().get().features().isEmpty());
            assertThrows(IllegalArgumentException.class, () -> maps.query().minArea(-1).find());
            assertTrue(maps.query().minArea(101).find().toCompletableFuture().get().features().isEmpty());
            assertTrue(maps.query().ids(Set.of(hidden.id())).find().toCompletableFuture().get().features().isEmpty());
        }
    }

    @Test void autoUsesStoredDimensionsEvenWithIdenticalDisplayHeights() throws Exception {
        var config = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        assertEquals(DomainMaps.Mode.AUTO, config.context().mode());
        var bounded = top("home", ALICE, column(0, 0, 25, 25));
        var home = bounded.amend(edit -> edit.shape(bounded.shape().asFlat(-64, 319)));
        var plot = child("flat", home, column(0, 0, 9, 9));
        var flat = plot.amend(edit -> edit.shape(plot.shape().asFlat(-64, 319)));
        var floor = child("floor", home, box(10, 50, 0, 19, 54, 9));
        var source = snapshot(home, flat, floor);
        var view = new MapProjection(config, ignored -> "owner");
        var projected = view.project(source, source.record(home.id()), null, NOW);
        assertFalse(projected.volumetric());
        assertTrue(projected.geometry().isFlat());
        assertEquals(projected.geometry().polygons(), projected.geometry().slice(Integer.MAX_VALUE));
        assertTrue(DomainMaps.viewport(projected.world(), box(0, 900, 0, 2, 950, 2)).test(projected));
        assertFalse(view.project(source, source.record(flat.id()), null, NOW).volumetric());
        assertTrue(view.project(source, source.record(floor.id()), null, NOW).volumetric());
        var changed = snapshot(bounded);
        var volume = view.project(changed, changed.record(bounded.id()), projected, NOW);
        assertFalse(volume.geometry().isFlat());
        assertTrue(volume.geometry().slice(900).isEmpty());
        assertTrue(volume.renderVolume(DomainMaps.Mode.AUTO));
        assertFalse(volume.renderVolume(DomainMaps.Mode.HYBRID));
        assertFalse(volume.renderVolume(DomainMaps.Mode.FLAT));
        assertTrue(volume.renderVolume(DomainMaps.Mode.VOLUME));
    }

    @Test void explicitNetworkRoutesAreScopedByServerEvenWhenWorldIdsMatch() throws Exception {
        var local = top("local", ALICE, column(0, 0, 10, 10));
        var remote = top("remote", BOB, column(0, 0, 10, 10)).amend(edit -> edit.place(new ServerId("mines"), WORLD));
        var source = DomainSnapshot.empty(flags(), WorldRules.NONE, SERVER)
                .apply(ChangeSet.upsertAll(List.of(DomainRecord.of(local), DomainRecord.of(remote))));
        var config = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        try (var maps = new MapService(() -> source, ignored -> null, config, (id, error) -> fail(error))) {
            assertTrue(maps.find(remote.id()).toCompletableFuture().get().isEmpty());
            var localFeature = maps.find(local.id()).toCompletableFuture().get().orElseThrow();
            assertEquals(new DomainMaps.Route(List.of("local"), true),
                    config.context().route("bluemap", localFeature, world -> List.of("local")));
            java.nio.file.Files.writeString(java.nio.file.Files.createDirectories(directory.resolve("advanced")).resolve("maps.yml"), """
                    scope: CUSTOM
                    mappings:
                      - server: mines
                        world: %1$s
                        targets:
                          - {adapter: bluemap, map: day}
                          - {adapter: bluemap, map: night}
                          - {adapter: squaremap, map: 'minecraft:overworld'}
                    """.formatted(WORLD));
            maps.configure(MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader())));
            var result = maps.query().world(WORLD).chunk(0, 0).find().toCompletableFuture().get();
            assertEquals(1, result.features().size());
            var feature = result.features().getFirst();
            assertEquals(remote.id(), feature.id());
            assertFalse(feature.local());
            assertEquals(List.of("day", "night"), result.context().targets("bluemap", feature.world()));
            assertEquals(new DomainMaps.Route(List.of("day", "night"), false),
                    result.context().route("bluemap", feature, world -> fail("explicit route")));
            assertEquals(new DomainMaps.Route(List.of(), false),
                    config.context().route("bluemap", feature, world -> fail("remote world")));
            assertEquals(new DomainMaps.Route(List.of(), false),
                    result.context().route("bluemap", localFeature, world -> fail("mapped only")));
            assertEquals(List.of("minecraft:overworld"), result.context().targets("squaremap", feature.world()));
            assertTrue(maps.find(local.id()).toCompletableFuture().get().isEmpty());
        }
    }

    @Test void filtersPrivateDataAndUntrustedMarkup() throws Exception {
        var config = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        var view = new MapProjection(config, ignored -> "ALICE");
        var look = new Appearance.MapLook("<img src=x> {owner}", "#234567", "", 45, false, true, true, true);
        var home = top("home", ALICE, column(0, 0, 20, 20)).amend(edit -> edit.appearance(
                new Appearance(null, "secret", null, null, look)));
        var record = DomainRecord.of(home).withSale(new SaleListing(home.id(), Money.of("987"), BOB, false, NOW, null));
        var feature = view.project(snapshot(record), record, null, NOW);
        assertTrue(feature.owner().isEmpty());
        assertTrue(feature.description().isEmpty());
        assertTrue(feature.market().isEmpty());
        assertFalse(feature.popupHtml().contains("<img"));
        assertFalse(feature.popup().contains("987"));
        assertTrue(feature.popupHtml().contains("&lt;img src=x&gt; {owner}"));
        assertEquals(0x234567, feature.styles().get(DomainMaps.Layer.DOMAIN).fill());
        var sale = record.withSale(new SaleListing(home.id(), Money.of("987"), null, false, NOW, NOW.plusSeconds(20)));
        assertTrue(view.project(snapshot(sale), sale, feature, NOW).market().isPresent());
        assertTrue(view.project(snapshot(sale), sale, feature, NOW.plusSeconds(20)).market().isEmpty());
    }

    @Test void snapshotDeltasAndVisibilityIncludeChildren() throws Exception {
        var config = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        var home = top("home", ALICE, column(-4, -4, 20, 20));
        var flat = child("flat", home, column(0, 0, 10, 10));
        var current = new AtomicReference<>(snapshot(home, flat));
        var changes = new LinkedBlockingQueue<DomainMaps.Change>();
        var resets = new LinkedBlockingQueue<DomainMaps.Snapshot>();
        var errors = new LinkedBlockingQueue<Throwable>();
        try (var maps = new MapService(current::get, ignored -> "alice", config, (id, error) -> errors.add(error))) {
            var registration = maps.subscribe(new DomainMaps.Listener() {
                public void reset(DomainMaps.Snapshot snapshot) { resets.add(snapshot); }
                public void update(DomainMaps.Change change) { changes.add(change); }
            });
            var initial = maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(2, initial.features().size());
            assertEquals(2, maps.query().world(WORLD).chunk(0, 0).owner("ALICE").find().toCompletableFuture().get().features().size());
            assertEquals(1, maps.query().world(WORLD).chunk(-1, 0).find().toCompletableFuture().get().features().size());
            assertEquals(0, maps.query().world(WORLD).chunk(99, 99).find().toCompletableFuture().get().features().size());
            assertEquals(initial, resets.poll(5, TimeUnit.SECONDS));
            var renamed = home.update(NOW, edit -> edit.name("other"));
            var edit = ChangeSet.upsert(DomainRecord.of(renamed));
            current.set(current.get().apply(edit));
            maps.changed(edit);
            maps.changed(edit);
            maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
            var rename = changes.poll(5, TimeUnit.SECONDS);
            assertNotNull(rename);
            var old = initial.features().stream().filter(feature -> feature.id().equals(home.id())).findFirst().orElseThrow();
            assertSame(old.geometry(), rename.upserts().getFirst().geometry());
            var hidden = new Appearance.MapLook("", "", "", -1, true, false, false, false);
            var hide = ChangeSet.upsert(DomainRecord.of(renamed.update(NOW, builder -> builder.appearance(Appearance.EMPTY.withMap(hidden)))));
            current.set(current.get().apply(hide));
            maps.changed(hide);
            assertTrue(maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS).features().isEmpty());
            assertEquals(Set.of(home.id(), flat.id()), changes.poll(5, TimeUnit.SECONDS).removals());
            current.set(snapshot(home, flat));
            maps.changed(edit);
            assertEquals(2, maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS).features().size());
            registration.close();
            assertTrue(errors.isEmpty(), errors.toString());
        }
    }

    @Test void regionEditsPublishWithoutResetEvenWhenAreaAndEnvelopeStayTheSame() throws Exception {
        var config = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        var home = top("home", ALICE, box(100, -64, 100, 131, -41, 131));
        var east = home.shape().add("east", box(132, -64, 100, 139, -41, 115));
        var shifted = east.resize(2, box(132, -64, 116, 139, -41, 131));
        var raised = shifted.resize(2, box(132, -60, 116, 139, -44, 131));
        var current = new AtomicReference<>(snapshot(home));
        var resets = new LinkedBlockingQueue<DomainMaps.Snapshot>();
        var changes = new LinkedBlockingQueue<DomainMaps.Change>();
        var errors = new LinkedBlockingQueue<Throwable>();
        try (var maps = new MapService(current::get, ignored -> "Alice", config, (id, error) -> errors.add(error))) {
            maps.subscribe(new DomainMaps.Listener() {
                public void reset(DomainMaps.Snapshot snapshot) { resets.add(snapshot); }
                public void update(DomainMaps.Change change) { changes.add(change); }
            });
            var initial = maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(initial, resets.poll(5, TimeUnit.SECONDS));
            long revision = initial.revision();
            for (var shape : List.of(east, shifted, raised, home.shape())) {
                var updated = current.get().domain(home.id()).update(NOW, edit -> edit.shape(shape));
                var edit = ChangeSet.upsert(DomainRecord.of(updated));
                current.set(current.get().apply(edit));
                maps.changed(edit);
                var view = maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
                var change = changes.poll(5, TimeUnit.SECONDS);
                assertNotNull(change);
                assertEquals(++revision, change.revision());
                assertTrue(change.removals().isEmpty());
                assertEquals(view.features(), change.upserts());
                assertEquals(1, change.upserts().size());
                var feature = change.upserts().getFirst();
                assertEquals(home.id(), feature.id());
                assertEquals(shape.regions().stream().map(region -> region.bounds()).toList(), feature.geometry().cuboids());
                assertTrue(maps.status().contains("features=1 regions=" + shape.regions().size() + " "));
            }
            assertTrue(resets.isEmpty());
            assertTrue(errors.isEmpty(), errors.toString());
        }
    }

    @Test void filteredSubscriptionsTrackRealRegionIntersectionsAndRemoveOnlyPreviouslyVisibleIds() throws Exception {
        var config = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        var home = top("home", ALICE, column(0, 0, 9, 9));
        var other = top("other", BOB, column(32, 0, 39, 9));
        var expanded = home.update(NOW, edit -> edit.shape(home.shape().add("east", column(10, 0, 19, 4))));
        var shifted = expanded.update(NOW, edit -> edit.shape(expanded.shape().resize(2, column(10, 5, 19, 9))));
        var current = new AtomicReference<>(snapshot(home, other));
        var resets = new LinkedBlockingQueue<DomainMaps.Snapshot>();
        var changes = new LinkedBlockingQueue<DomainMaps.Change>();
        var stopped = new CompletableFuture<Void>();
        var filter = DomainMaps.viewport(new DomainMaps.World(home.serverId(), WORLD), column(12, 0, 15, 3))
                .and(DomainMaps.layer(DomainMaps.Layer.DOMAIN));
        try (var maps = new MapService(current::get, ignored -> "owner", config, (id, error) -> fail(error))) {
            var registration = maps.subscribe(filter, new DomainMaps.Listener() {
                public void reset(DomainMaps.Snapshot snapshot) { resets.add(snapshot); }
                public void update(DomainMaps.Change change) { changes.add(change); }
                public void close() { stopped.complete(null); }
            });
            var initial = maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
            var empty = resets.poll(5, TimeUnit.SECONDS);
            assertTrue(empty.features().isEmpty());
            assertEquals(initial.context(), empty.context());
            assertEquals(initial.revision(), empty.revision());
            var edits = List.of(ChangeSet.builder().remove(other.id()).build(), ChangeSet.upsert(DomainRecord.of(expanded)),
                    ChangeSet.upsert(DomainRecord.of(shifted)), ChangeSet.builder().remove(home.id()).build());
            for (var edit : edits) {
                current.set(current.get().apply(edit));
                maps.changed(edit);
                maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
            }
            var entered = changes.poll(5, TimeUnit.SECONDS);
            assertEquals(home.id(), entered.upserts().getFirst().id());
            assertTrue(entered.removals().isEmpty());
            var left = changes.poll(5, TimeUnit.SECONDS);
            assertTrue(left.upserts().isEmpty());
            assertEquals(Set.of(home.id()), left.removals());
            current.set(snapshot(expanded));
            maps.reset();
            maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(home.id(), resets.poll(5, TimeUnit.SECONDS).features().getFirst().id());
            assertTrue(changes.isEmpty());
            registration.close();
            stopped.get(5, TimeUnit.SECONDS);
        }
    }

    @Test void slowAdapterCannotBlockQueriesOrOtherAdaptersAndOverflowResetsOnlyItsQueue() throws Exception {
        java.nio.file.Files.writeString(java.nio.file.Files.createDirectories(directory.resolve("advanced")).resolve("maps.yml"), "batch-size: 1\nqueue-capacity: 1\n");
        var config = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader()));
        var home = top("home", ALICE, column(0, 0, 10, 10));
        var current = new AtomicReference<>(snapshot(home));
        var started = new CompletableFuture<Void>();
        var release = new CompletableFuture<Void>();
        var stopped = new CompletableFuture<Void>();
        var resets = new LinkedBlockingQueue<DomainMaps.Snapshot>();
        var changes = new LinkedBlockingQueue<DomainMaps.Change>();
        var errors = new LinkedBlockingQueue<Throwable>();
        var slow = new DomainMaps.Adapter() {
            public String id() { return "slow"; }
            public Set<DomainMaps.Capability> capabilities() { return Set.of(DomainMaps.Capability.POLYGON); }
            public void reset(DomainMaps.Snapshot snapshot) {
                if (started.complete(null)) { release.join(); }
                else { resets.add(snapshot); }
            }
            public void update(DomainMaps.Change change) { errors.add(new AssertionError("stale change")); }
            public void close() { stopped.complete(null); }
        };
        try (var maps = new MapService(current::get, ignored -> "Alice", config, (id, error) -> errors.add(error))) {
            var registration = maps.registerAdapter(slow);
            assertThrows(IllegalArgumentException.class, () -> maps.registerAdapter(slow));
            maps.subscribe(new DomainMaps.Listener() {
                public void reset(DomainMaps.Snapshot snapshot) {}
                public void update(DomainMaps.Change change) { changes.add(change); }
            });
            maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
            started.get(5, TimeUnit.SECONDS);
            for (String name : java.util.List.of("one", "two")) {
                var renamed = current.get().domain(home.id()).update(NOW, edit -> edit.name(name));
                var edit = ChangeSet.upsert(DomainRecord.of(renamed));
                current.set(current.get().apply(edit));
                maps.changed(edit);
                maps.snapshot().toCompletableFuture().get(5, TimeUnit.SECONDS);
                assertEquals(name, changes.poll(5, TimeUnit.SECONDS).upserts().getFirst().name());
            }
            release.complete(null);
            assertEquals("two", resets.poll(5, TimeUnit.SECONDS).features().getFirst().name());
            registration.close();
            registration.close();
            stopped.get(5, TimeUnit.SECONDS);
            assertTrue(maps.adapters().isEmpty());
            assertTrue(errors.isEmpty(), errors.toString());
        } finally { release.complete(null); }
    }
}
