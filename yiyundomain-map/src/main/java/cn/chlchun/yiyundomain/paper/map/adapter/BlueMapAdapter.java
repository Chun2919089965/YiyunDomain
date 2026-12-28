package cn.chlchun.yiyundomain.paper.map.adapter;

import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Capability;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Layer;
import cn.chlchun.yiyundomain.api.map.DomainMaps.LayerStyle;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import cn.chlchun.yiyundomain.api.map.MapGeometry;
import com.flowpowered.math.vector.Vector2d;
import com.flowpowered.math.vector.Vector3d;
import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.markers.ExtrudeMarker;
import de.bluecolored.bluemap.api.markers.LineMarker;
import de.bluecolored.bluemap.api.markers.Marker;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.markers.POIMarker;
import de.bluecolored.bluemap.api.markers.ShapeMarker;
import de.bluecolored.bluemap.api.math.Color;
import de.bluecolored.bluemap.api.math.Line;
import de.bluecolored.bluemap.api.math.Shape;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BlueMapAdapter extends LayerAdapter {
    private BlueMapAPI api;
    private final Map<String, Map<String, MarkerSet>> maps = new HashMap<>();
    private final Map<String, PublishedLayer> owned = new HashMap<>();

    @Override public String id() { return "bluemap"; }
    @Override public Set<Capability> capabilities() {
        return Set.of(Capability.POLYGON, Capability.HOLES, Capability.EXTRUSION, Capability.LAYERS,
                Capability.PRIORITY, Capability.LABEL, Capability.POPUP, Capability.POLYLINE);
    }

    @Override public boolean needsReset() {
        BlueMapAPI current = BlueMapAPI.getInstance().orElse(null);
        if (current != api) { return true; }
        if (current == null) { return false; }
        var active = current.getMaps();
        return active.size() != maps.size() || active.stream().anyMatch(map -> maps.get(map.getId()) != map.getMarkerSets())
                || localRoutesChanged() || owned.values().stream().anyMatch(PublishedLayer::missing);
    }

    @Override void open() {
        api = BlueMapAPI.getInstance().orElse(null);
        if (api != null) { api.getMaps().forEach(map -> maps.put(map.getId(), map.getMarkerSets())); }
    }

    @Override void clear() { api = null; maps.clear(); owned.clear(); }
    @Override boolean overwriteMarkers() { return true; }

    @Override List<String> localTargets(DomainMaps.World world) {
        return api == null ? List.of() : api.getWorld(world.id()).stream().flatMap(value -> value.getMaps().stream())
                .map(BlueMapMap::getId).sorted().toList();
    }

    @Override void draw(String target, MapFeature feature, List<Runnable> cleanup) {
        var sets = maps.get(target);
        if (sets == null) { return; }
        feature.styles().forEach((layer, style) -> {
            String key = key(layer);
            var published = owned.computeIfAbsent(target + ":" + key, ignored -> {
                var created = new PublishedLayer(sets, key, style);
                trackLayer(created::close);
                return created;
            });
            cleanup.add(published.publish(feature.id() + "_", render(feature, layer, style, context)));
        });
    }

    private static final class PublishedLayer {
        private final Map<String, MarkerSet> registry;
        private final String key;
        private final MarkerSet set;
        private int expected;

        PublishedLayer(Map<String, MarkerSet> registry, String key, LayerStyle style) {
            this.registry = registry;
            this.key = key;
            set = new MarkerSet(MapFeature.escape(style.title()));
            set.setDefaultHidden(style.hidden());
            set.setSorting(style.priority());
        }

        boolean missing() { return registry.get(key) != set || set.getMarkers().size() != expected; }

        Runnable publish(String prefix, List<Marker> markers) {
            var registered = registry.putIfAbsent(key, set);
            if (registered != null && registered != set) { throw new IllegalStateException("BlueMap layer conflict: " + key); }
            for (int index = 0; index < markers.size(); index++) { set.put(prefix + index, markers.get(index)); }
            expected += markers.size();
            return () -> {
                for (int index = 0; index < markers.size(); index++) {
                    var old = markers.get(index);
                    set.getMarkers().computeIfPresent(prefix + index, (id, current) -> current == old ? null : current);
                }
                expected -= markers.size();
            };
        }

        void close() { registry.computeIfPresent(key, (id, current) -> current == set ? null : current); }
    }

    static List<Marker> render(MapFeature feature, Layer layer, LayerStyle style, DomainMaps.Context context) {
        String title = MapFeature.escape(feature.label());
        MapGeometry geometry = feature.geometry();
        var point = geometry.labelPoint();
        if (layer == Layer.LABEL) {
            var marker = new POIMarker(title, new Vector3d(point.east(), context.planeY(), point.south()));
            marker.setDetail(feature.popupHtml());
            return List.of(marker);
        }
        var result = new ArrayList<Marker>();
        Color line = new Color(style.stroke(), (float) style.strokeOpacity());
        Color fill = new Color(style.fill(), (float) style.opacity());
        var divider = context.divider();
        if (feature.renderVolume(context.mode())) {
            var layers = geometry.extrusions();
            var frame = geometry.cuboids().size() > 1 && (layers.size() > 1 || divider.enabled())
                    ? geometry.wireframe() : List.<MapGeometry.Line3D>of();
            for (var part : layers) {
                var marker = new ExtrudeMarker(title, shape(part.polygon().outer()), part.bottom(), part.topExclusive());
                part.polygon().holes().forEach(hole -> marker.getHoles().add(shape(hole)));
                marker.setLineColor(frame.isEmpty() ? line : new Color(style.stroke(), 0f));
                marker.setFillColor(fill);
                marker.setLineWidth(frame.isEmpty() ? style.width() : 0);
                marker.setDepthTestEnabled(context.volumeDepthTest());
                marker.setDetail(feature.popupHtml());
                marker.setListed(result.isEmpty());
                result.add(marker);
            }
            for (var part : frame) {
                if (part.divider() ? !divider.enabled() : style.width() == 0 || style.strokeOpacity() == 0) { continue; }
                var path = new Line(new Vector3d(part.x1(), part.y1(), part.z1()), new Vector3d(part.x2(), part.y2(), part.z2()));
                result.add(stroke(title, feature, path, part.divider() ? new Color(divider.color(), 1f) : line,
                        part.divider() ? divider.width() : style.width(), context.volumeDepthTest()));
            }
        } else {
            for (var polygon : geometry.polygons()) {
                var marker = new ShapeMarker(title, shape(polygon.outer()), context.planeY());
                polygon.holes().forEach(hole -> marker.getHoles().add(shape(hole)));
                marker.setLineColor(line);
                marker.setFillColor(fill);
                marker.setLineWidth(style.width());
                marker.setDepthTestEnabled(false);
                marker.setDetail(feature.popupHtml());
                marker.setListed(result.isEmpty());
                result.add(marker);
            }
            if (divider.enabled()) {
                for (var seam : geometry.dividers()) {
                    var path = new Line(seam.stream().map(vertex -> new Vector3d(vertex.east(), context.planeY(), vertex.south())).toList());
                    result.add(stroke(title, feature, path, new Color(divider.color(), 1f), divider.width(), false));
                }
            }
        }
        return result;
    }

    private static LineMarker stroke(String title, MapFeature feature, Line path, Color color, int width, boolean depth) {
        var marker = new LineMarker(title, path);
        marker.setLineColor(color);
        marker.setLineWidth(width);
        marker.setListed(false);
        marker.setDepthTestEnabled(depth);
        marker.setDetail(feature.popupHtml());
        return marker;
    }

    private static Shape shape(List<MapGeometry.Point> points) {
        return new Shape(points.stream().map(point -> new Vector2d(point.east(), point.south())).toList());
    }
}
