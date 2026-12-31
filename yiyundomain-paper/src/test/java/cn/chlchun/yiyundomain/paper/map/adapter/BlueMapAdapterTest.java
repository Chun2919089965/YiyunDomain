package cn.chlchun.yiyundomain.paper.map.adapter;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import cn.chlchun.yiyundomain.core.map.ProjectedShape;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.MapConfig;
import com.google.gson.JsonParser;
import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.BlueMapWorld;
import de.bluecolored.bluemap.api.RenderManager;
import de.bluecolored.bluemap.api.WebApp;
import de.bluecolored.bluemap.api.gson.MarkerGson;
import de.bluecolored.bluemap.api.markers.ExtrudeMarker;
import de.bluecolored.bluemap.api.markers.LineMarker;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.plugin.Plugin;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BlueMapAdapterTest {
    private static final String KEY = "yiyundomain_domain";
    private final Host host = new Host();
    private final BlueMapAdapter adapter = new BlueMapAdapter();
    private final DomainId id = newId();
    private final DomainShape home = DomainShape.of(box(100, -64, 100, 131, -41, 131));
    private final DomainShape east = home.add("east", box(132, -64, 100, 139, -41, 115));
    private final DomainShape stepped = east.add("step", box(140, -60, 100, 147, -44, 107));
    @TempDir Path directory;
    private DomainMaps.Context context;

    @BeforeEach void start() throws Exception {
        context = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader())).context();
        host.start();
    }

    @AfterEach void stop() throws Exception {
        try { adapter.close(); } finally { host.stop(); }
    }

    private MapFeature feature(long version, DomainShape shape) {
        var layer = DomainMaps.Layer.DOMAIN;
        return new MapFeature(id, version, new DomainMaps.World("test", WORLD), true, "home", "home", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), 0, DomainState.ACTIVE, new ProjectedShape(shape),
                Map.of(layer, context.layers().get(layer)), "area=" + shape.footprintArea(), Optional.empty(), true);
    }

    private void update(long revision, DomainShape shape) {
        adapter.update(new DomainMaps.Change(revision, List.of(feature(revision, shape)), Set.of()));
        assertFalse(adapter.needsReset());
    }

    private void assertExtent(int eastEdge, int volumes, boolean depthTest) {
        var json = JsonParser.parseString(MarkerGson.INSTANCE.toJson(host.registry)).getAsJsonObject();
        var markers = json.getAsJsonObject(KEY).getAsJsonObject("markers");
        int count = 0;
        int maximum = Integer.MIN_VALUE;
        for (var value : markers.entrySet()) {
            var marker = value.getValue().getAsJsonObject();
            assertEquals(depthTest, marker.get("depthTest").getAsBoolean());
            if (!marker.get("type").getAsString().equals("extrude")) { continue; }
            count++;
            for (var point : marker.getAsJsonArray("shape")) {
                maximum = Math.max(maximum, point.getAsJsonObject().get("x").getAsInt());
            }
        }
        assertEquals(volumes, count);
        assertEquals(eastEdge, maximum);
    }

    @Test void liveMarkersFollowConsecutiveEditsWithoutReset() {
        adapter.reset(new DomainMaps.Snapshot(1, context, List.of(feature(1, home))));
        var set = host.registry.get(KEY);
        assertExtent(132, 1, false);
        update(2, east);
        assertExtent(140, 1, false);
        assertEquals(1, set.getMarkers().size());
        update(3, stepped);
        assertExtent(148, 3, false);
        assertTrue(set.getMarkers().values().stream().anyMatch(LineMarker.class::isInstance));
        var step = set.getMarkers().values().stream().filter(ExtrudeMarker.class::isInstance).map(ExtrudeMarker.class::cast)
                .filter(marker -> marker.getShape().getMax().getX() == 148).findFirst().orElseThrow();
        assertEquals(-60, step.getShapeMinY());
        assertEquals(-43, step.getShapeMaxY());
        update(4, home.add("island", box(150, -64, 100, 159, -41, 107)));
        assertExtent(160, 2, false);
        update(5, home);
        update(6, home);
        assertSame(set, host.registry.get(KEY));
        assertExtent(132, 1, false);
        assertEquals(1, set.getMarkers().size());
        adapter.update(new DomainMaps.Change(7, List.of(), Set.of(id)));
        assertTrue(set.getMarkers().isEmpty());
        assertFalse(adapter.needsReset());
    }

    @Test void recoversMissingRoutesAndLayersWithoutTakingOverForeignSets() {
        host.ready = false;
        var initial = new DomainMaps.Snapshot(1, context, List.of(feature(1, home)));
        adapter.reset(initial);
        assertTrue(host.registry.isEmpty());
        assertFalse(adapter.needsReset());
        host.ready = true;
        assertTrue(adapter.needsReset());
        adapter.reset(initial);
        host.registry.remove(KEY);
        assertTrue(adapter.needsReset());
        update(2, stepped);
        assertExtent(148, 3, false);
        var markers = host.registry.get(KEY).getMarkers();
        markers.remove(id + "_1");
        assertTrue(adapter.needsReset());
        var latest = new DomainMaps.Snapshot(2, context, List.of(feature(2, stepped)));
        adapter.reset(latest);
        assertFalse(adapter.needsReset());
        assertExtent(148, 3, false);
        host.registry.get(KEY).getMarkers().clear();
        assertTrue(adapter.needsReset());
        var foreign = new MarkerSet(host.registry.get(KEY).getLabel());
        foreign.setSorting(host.registry.get(KEY).getSorting());
        host.registry.put(KEY, foreign);
        assertThrows(IllegalStateException.class, () -> adapter.reset(latest));
        adapter.close();
        assertSame(foreign, host.registry.get(KEY));
        assertTrue(foreign.getMarkers().isEmpty());
    }

    @Test void reloadCanEnableTerrainOcclusionForBothVolumesAndEdges() throws Exception {
        adapter.reset(new DomainMaps.Snapshot(1, context, List.of(feature(1, stepped))));
        assertExtent(148, 3, false);
        Files.writeString(java.nio.file.Files.createDirectories(directory.resolve("advanced")).resolve("maps.yml"), "adapters:\n  bluemap:\n    volume-depth-test: true\n");
        context = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader())).context();
        adapter.reset(new DomainMaps.Snapshot(2, context, List.of(feature(1, stepped))));
        assertExtent(148, 3, true);
    }

    private static final class Host extends BlueMapAPI {
        final Map<String, MarkerSet> registry = new ConcurrentHashMap<>();
        boolean ready = true;
        private final BlueMapMap map = (BlueMapMap) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { BlueMapMap.class }, (proxy, method, arguments) -> switch (method.getName()) {
                    case "getId" -> "day";
                    case "getMarkerSets" -> registry;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        private final BlueMapWorld world = new BlueMapWorld() {
            public String getId() { return "world"; }
            @SuppressWarnings("deprecation")
            public Path getSaveFolder() { throw new UnsupportedOperationException(); }
            public List<BlueMapMap> getMaps() { return List.of(map); }
        };

        void start() throws Exception { registerInstance(this); assertSame(this, getInstance().orElseThrow()); }
        void stop() throws Exception { unregisterInstance(this); }
        public List<BlueMapMap> getMaps() { return List.of(map); }
        public List<BlueMapWorld> getWorlds() { return List.of(world); }
        public Optional<BlueMapWorld> getWorld(Object key) { return ready && WORLD.equals(key) ? Optional.of(world) : Optional.empty(); }
        public Optional<BlueMapMap> getMap(String key) { return Optional.of(map).filter(value -> value.getId().equals(key)); }
        public String getBlueMapVersion() { return "test"; }
        public RenderManager getRenderManager() { throw new UnsupportedOperationException(); }
        public WebApp getWebApp() { throw new UnsupportedOperationException(); }
        public Plugin getPlugin() { throw new UnsupportedOperationException(); }
    }
}
