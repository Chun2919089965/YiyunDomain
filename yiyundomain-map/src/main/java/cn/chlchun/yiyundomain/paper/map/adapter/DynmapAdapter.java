package cn.chlchun.yiyundomain.paper.map.adapter;

import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Capability;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Layer;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import cn.chlchun.yiyundomain.api.map.MapGeometry.Point;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.dynmap.DynmapCommonAPI;
import org.dynmap.markers.MarkerAPI;
import org.dynmap.markers.MarkerSet;

public final class DynmapAdapter extends LayerAdapter {
    private final DynmapCommonAPI plugin;
    private final Function<UUID, String> names;
    private final Map<Layer, MarkerSet> layers = new EnumMap<>(Layer.class);
    private MarkerAPI api;

    public DynmapAdapter(Object plugin, Function<UUID, String> names) {
        this.plugin = (DynmapCommonAPI) plugin;
        this.names = names;
    }

    @Override public String id() { return "dynmap"; }
    @Override public Set<Capability> capabilities() {
        return Set.of(Capability.POLYGON, Capability.LAYERS, Capability.PRIORITY, Capability.POPUP, Capability.LABEL, Capability.POLYLINE);
    }
    @Override public boolean needsReset() { return api != plugin.getMarkerAPI(); }
    @Override void open() { api = plugin.getMarkerAPI(); }
    @Override void clear() { api = null; layers.clear(); }
    @Override List<String> localTargets(DomainMaps.World world) {
        String name = names.apply(world.id());
        return name == null ? List.of() : List.of(name);
    }

    @Override void draw(String target, MapFeature feature, List<Runnable> cleanup) {
        if (api == null) { return; }
        feature.styles().forEach((layer, style) -> {
            var set = layers.computeIfAbsent(layer, ignored -> {
                String key = key(layer);
                if (api.getMarkerSet(key) != null) { throw new IllegalStateException("Dynmap layer conflict: " + key); }
                var created = api.createMarkerSet(key, MapFeature.escape(style.title()), null, false);
                trackLayer(created::deleteMarkerSet);
                created.setLayerPriority(style.priority());
                created.setHideByDefault(style.hidden());
                return created;
            });
            String base = feature.id() + "_" + target + "_";
            if (layer == Layer.LABEL) {
                var point = feature.geometry().labelPoint();
                var marker = set.createMarker(base, feature.label(), false, target, point.east(), context.planeY(), point.south(),
                        api.getMarkerIcon("default"), false);
                if (marker != null) { cleanup.add(marker::deleteMarker); marker.setDescription(feature.popupHtml()); }
                return;
            }
            int index = 0;
            boolean split = feature.geometry().polygons().stream().anyMatch(part -> !part.holes().isEmpty());
            for (var polygon : feature.geometry().footprint(capabilities())) {
                var marker = set.createAreaMarker(base + index++, feature.label(), false, target,
                        polygon.outer().stream().mapToDouble(Point::east).toArray(),
                        polygon.outer().stream().mapToDouble(Point::south).toArray(), false);
                if (marker == null) { continue; }
                cleanup.add(marker::deleteMarker);
                marker.setLineStyle(style.width(), split ? 0 : style.strokeOpacity(), style.stroke());
                marker.setFillStyle(style.opacity(), style.fill());
                marker.setDescription(feature.popupHtml());
            }
            if (split && style.width() > 0 && style.strokeOpacity() > 0) {
                for (var ring : feature.geometry().outlines()) {
                    var closed = new ArrayList<>(ring);
                    closed.add(ring.getFirst());
                    line(set, base + index++, target, feature, closed, style.width(), style.strokeOpacity(), style.stroke(), cleanup);
                }
            }
            var divider = context.divider();
            if (divider.enabled()) {
                for (var seam : feature.geometry().dividers()) {
                    line(set, base + index++, target, feature, seam, divider.width(), 1, divider.color(), cleanup);
                }
            }
        });
    }

    private void line(MarkerSet set, String id, String target, MapFeature feature, List<Point> path, int width,
                      double opacity, int color, List<Runnable> cleanup) {
        var marker = set.createPolyLineMarker(id, feature.label(), false, target, path.stream().mapToDouble(Point::east).toArray(),
                path.stream().mapToDouble(point -> context.planeY()).toArray(), path.stream().mapToDouble(Point::south).toArray(), false);
        if (marker == null) { return; }
        cleanup.add(marker::deleteMarker);
        marker.setLineStyle(width, opacity, color);
        marker.setDescription(feature.popupHtml());
    }
}
