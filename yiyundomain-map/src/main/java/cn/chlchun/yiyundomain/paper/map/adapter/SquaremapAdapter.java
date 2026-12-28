package cn.chlchun.yiyundomain.paper.map.adapter;

import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Capability;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Layer;
import cn.chlchun.yiyundomain.api.map.DomainMaps.LayerStyle;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import cn.chlchun.yiyundomain.api.map.MapGeometry;
import java.awt.Color;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import xyz.jpenilla.squaremap.api.Key;
import xyz.jpenilla.squaremap.api.MapWorld;
import xyz.jpenilla.squaremap.api.Point;
import xyz.jpenilla.squaremap.api.SimpleLayerProvider;
import xyz.jpenilla.squaremap.api.Squaremap;
import xyz.jpenilla.squaremap.api.SquaremapProvider;
import xyz.jpenilla.squaremap.api.marker.Marker;
import xyz.jpenilla.squaremap.api.marker.MarkerOptions;
import xyz.jpenilla.squaremap.api.marker.MultiPolygon;

public final class SquaremapAdapter extends LayerAdapter {
    private final Function<UUID, String> identifiers;
    private final Map<String, MapWorld> worlds = new HashMap<>();
    private final Map<String, SimpleLayerProvider> layers = new HashMap<>();

    public SquaremapAdapter(Function<UUID, String> identifiers) { this.identifiers = identifiers; }
    @Override public String id() { return "squaremap"; }
    @Override public Set<Capability> capabilities() {
        return Set.of(Capability.POLYGON, Capability.MULTI_POLYGON, Capability.HOLES, Capability.LAYERS,
                Capability.PRIORITY, Capability.HOVER, Capability.POPUP, Capability.POLYLINE);
    }

    private static Squaremap current() {
        try { return SquaremapProvider.get(); }
        catch (IllegalStateException unavailable) { return null; }
    }

    @Override public boolean needsReset() {
        var api = current();
        return api == null ? !worlds.isEmpty() : api.mapWorlds().size() != worlds.size()
                || api.mapWorlds().stream().anyMatch(world -> worlds.get(world.identifier().asString()) != world);
    }

    @Override void open() {
        var api = current();
        if (api != null) { api.mapWorlds().forEach(world -> worlds.put(world.identifier().asString(), world)); }
    }

    @Override void clear() { worlds.clear(); layers.clear(); }
    @Override List<String> localTargets(DomainMaps.World world) {
        String key = identifiers.apply(world.id());
        return key == null ? List.of() : List.of(key);
    }

    @Override void draw(String target, MapFeature feature, List<Runnable> cleanup) {
        var world = worlds.get(target);
        if (world == null) { return; }
        feature.styles().forEach((layer, style) -> {
            var provider = layers.computeIfAbsent(target + ":" + key(layer), ignored -> {
                var created = SimpleLayerProvider.builder(MapFeature.escape(style.title())).defaultHidden(style.hidden())
                        .showControls(true).layerPriority(style.priority()).zIndex(style.priority()).build();
                var registry = world.layerRegistry();
                var key = Key.key(key(layer));
                registry.register(key, created);
                trackLayer(() -> { if (registry.hasEntry(key) && registry.get(key) == created) { registry.unregister(key); } });
                return created;
            });
            var id = Key.key(feature.id().toString());
            provider.addMarker(id, render(feature, layer, style));
            cleanup.add(() -> provider.removeMarker(id));
            if (layer != Layer.LABEL && context.divider().enabled() && !feature.geometry().dividers().isEmpty()) {
                var lineId = Key.key(feature.id() + "_dividers");
                provider.addMarker(lineId, divider(feature, context.divider()));
                cleanup.add(() -> provider.removeMarker(lineId));
            }
        });
    }

    static Marker divider(MapFeature feature, DomainMaps.Divider divider) {
        return Marker.multiPolyline(feature.geometry().dividers().stream().map(SquaremapAdapter::points).toList())
                .markerOptions(MarkerOptions.builder().stroke(true).strokeColor(new Color(divider.color()))
                        .strokeOpacity(1).strokeWeight(divider.width()).fill(false).clickTooltip(feature.popupHtml()));
    }

    static Marker render(MapFeature feature, Layer layer, LayerStyle style) {
        var geometry = feature.geometry();
        var point = geometry.labelPoint();
        Marker marker = layer == Layer.LABEL ? Marker.circle(Point.point(point.east(), point.south()), 1.5)
                : Marker.multiPolygon(geometry.polygons().stream().map(part -> MultiPolygon.part(points(part.outer()),
                    part.holes().stream().map(SquaremapAdapter::points).toList())).toList());
        return marker.markerOptions(MarkerOptions.builder().stroke(true).strokeColor(new Color(style.stroke()))
                .strokeOpacity(style.strokeOpacity()).strokeWeight(style.width()).fill(true).fillColor(new Color(style.fill()))
                .fillOpacity(style.opacity()).hoverTooltip(MapFeature.escape(feature.label())).clickTooltip(feature.popupHtml()));
    }

    private static List<Point> points(List<MapGeometry.Point> points) {
        return points.stream().map(point -> Point.point(point.east(), point.south())).toList();
    }
}
