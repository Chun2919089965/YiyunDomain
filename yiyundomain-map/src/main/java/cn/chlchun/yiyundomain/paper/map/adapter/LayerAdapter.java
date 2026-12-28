package cn.chlchun.yiyundomain.paper.map.adapter;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Layer;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

abstract class LayerAdapter implements DomainMaps.Adapter {
    protected DomainMaps.Context context;
    private final Map<DomainId, List<Runnable>> markers = new HashMap<>();
    private final List<Runnable> layers = new ArrayList<>();
    private final Map<DomainMaps.World, DomainMaps.Route> routes = new HashMap<>();

    static String key(Layer layer) { return "yiyundomain_" + layer.name().toLowerCase(Locale.ROOT); }
    abstract List<String> localTargets(DomainMaps.World world);
    abstract void draw(String target, MapFeature feature, List<Runnable> cleanup);
    abstract void open();
    abstract void clear();
    boolean overwriteMarkers() { return false; }
    void trackLayer(Runnable cleanup) { layers.add(cleanup); }

    boolean localRoutesChanged() {
        return routes.entrySet().stream().anyMatch(entry -> entry.getValue().automatic()
                && !entry.getValue().targets().equals(localTargets(entry.getKey())));
    }

    @Override public final void reset(DomainMaps.Snapshot snapshot) {
        close();
        context = snapshot.context();
        open();
        snapshot.features().forEach(this::put);
    }

    @Override public final void update(DomainMaps.Change change) {
        change.removals().forEach(this::remove);
        change.upserts().forEach(this::put);
    }

    private void put(MapFeature feature) {
        var route = routes.computeIfAbsent(feature.world(), world -> context.route(id(), feature, this::localTargets));
        if (!overwriteMarkers()) { remove(feature.id()); }
        var cleanup = new ArrayList<Runnable>();
        for (String target : route.targets()) { draw(target, feature, cleanup); }
        var previous = markers.put(feature.id(), cleanup);
        if (previous != null) { previous.forEach(Runnable::run); }
    }

    private void remove(DomainId id) {
        List<Runnable> cleanup = markers.remove(id);
        if (cleanup != null) { cleanup.forEach(Runnable::run); }
    }

    @Override public final void close() {
        markers.clear();
        routes.clear();
        try {
            for (Runnable cleanup : layers) {
                try { cleanup.run(); }
                catch (IllegalStateException | IllegalArgumentException ignored) { }
            }
        } finally { layers.clear(); clear(); }
    }
}
