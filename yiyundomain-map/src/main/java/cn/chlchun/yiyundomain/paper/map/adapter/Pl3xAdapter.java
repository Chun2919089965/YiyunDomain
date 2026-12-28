package cn.chlchun.yiyundomain.paper.map.adapter;

import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Capability;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Layer;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.pl3x.map.core.Pl3xMap;
import net.pl3x.map.core.markers.Point;
import net.pl3x.map.core.markers.layer.SimpleLayer;
import net.pl3x.map.core.markers.marker.Marker;
import net.pl3x.map.core.markers.marker.Polygon;
import net.pl3x.map.core.markers.marker.Polyline;
import net.pl3x.map.core.markers.option.Options;
import net.pl3x.map.core.world.World;

public final class Pl3xAdapter extends LayerAdapter {
    private final Function<UUID, String> names;
    private final Map<String, World> worlds = new HashMap<>();
    private final Map<String, SimpleLayer> layers = new HashMap<>();

    public Pl3xAdapter(Function<UUID, String> names) { this.names = names; }
    @Override public String id() { return "pl3xmap"; }
    @Override public Set<Capability> capabilities() {
        return Set.of(Capability.POLYGON, Capability.MULTI_POLYGON, Capability.HOLES, Capability.HOVER,
                Capability.POPUP, Capability.LAYERS, Capability.LABEL, Capability.PRIORITY, Capability.POLYLINE);
    }
    @Override public boolean needsReset() {
        var current = Pl3xMap.api().getWorldRegistry().values();
        return current.size() != worlds.size() || current.stream().anyMatch(world -> worlds.get(world.getName()) != world);
    }
    @Override void open() { Pl3xMap.api().getWorldRegistry().forEach(world -> worlds.put(world.getName(), world)); }
    @Override void clear() { worlds.clear(); layers.clear(); }
    @Override List<String> localTargets(DomainMaps.World world) {
        String name = names.apply(world.id());
        return name == null ? List.of() : List.of(name);
    }
    @Override void draw(String target, MapFeature feature, List<Runnable> cleanup) {
        var world = worlds.get(target);
        if (world == null || !world.isEnabled()) { return; }
        feature.styles().forEach((layer, style) -> {
            var provider = layers.computeIfAbsent(target + ":" + key(layer), ignored -> {
                String key = key(layer);
                var registry = world.getLayerRegistry();
                if (registry.has(key)) { throw new IllegalStateException("Pl3xMap layer conflict: " + key); }
                var created = new SimpleLayer(key, () -> MapFeature.escape(style.title()));
                created.setDefaultHidden(style.hidden()).setShowControls(true).setPriority(style.priority()).setZIndex(style.priority());
                registry.register(created);
                trackLayer(() -> { if (registry.get(key) == created) { registry.unregister(key); } });
                return created;
            });
            String id = feature.id().toString();
            var point = feature.geometry().labelPoint();
            Marker<?> marker = layer == Layer.LABEL ? Marker.circle(id, point.east(), point.south(), 1.5) : polygon(id, feature);
            marker.setOptions(Options.builder().stroke(true).strokeWeight(style.width()).strokeColor(argb(style.stroke(), style.strokeOpacity()))
                    .fill(true).fillColor(argb(style.fill(), style.opacity())).tooltipContent(MapFeature.escape(feature.label()))
                    .tooltipPermanent(layer == Layer.LABEL).popupContent(feature.popupHtml()));
            provider.addMarker(marker);
            cleanup.add(() -> provider.removeMarker(id));
            var divider = context.divider();
            if (layer == Layer.LABEL || !divider.enabled()) { return; }
            int index = 0;
            for (var seam : feature.geometry().dividers()) {
                String lineId = id + "_divider_" + index++;
                var line = Marker.polyline(lineId, seam.stream().map(vertex -> Point.of(vertex.east(), vertex.south())).toList());
                line.setOptions(Options.builder().stroke(true).strokeWeight(divider.width()).strokeColor(argb(divider.color(), 1))
                        .fill(false).popupContent(feature.popupHtml()));
                provider.addMarker(line);
                cleanup.add(() -> provider.removeMarker(lineId));
            }
        });
    }

    private static int argb(int color, double opacity) { return color | (int) Math.round(opacity * 255) << 24; }

    private static Marker<?> polygon(String id, MapFeature feature) {
        List<Polygon> parts = new ArrayList<>();
        for (var part : feature.geometry().polygons()) {
            List<Polyline> lines = new ArrayList<>();
            for (var ring : part.outlines()) {
                lines.add(Marker.polyline(id + "_" + parts.size() + "_" + lines.size(),
                        ring.stream().map(point -> Point.of(point.east(), point.south())).toList()));
            }
            parts.add(Marker.polygon(id + "_" + parts.size(), lines));
        }
        return Marker.multiPolygon(id, parts);
    }
}
