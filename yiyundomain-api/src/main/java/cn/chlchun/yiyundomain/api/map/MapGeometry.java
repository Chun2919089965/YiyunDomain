package cn.chlchun.yiyundomain.api.map;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import java.util.List;
import java.util.Set;

/// 领地几何快照。坐标落在方块面上，最大边界比最大方块坐标多 1；平面坐标依次为 X、Z。
public interface MapGeometry {
    record Point(double east, double south) {}
    record Polygon(List<Point> outer, List<List<Point>> holes) {
        public Polygon {
            outer = List.copyOf(outer);
            holes = holes.stream().map(List::copyOf).toList();
        }
        public List<List<Point>> outlines() {
            return java.util.stream.Stream.concat(java.util.stream.Stream.of(outer), holes.stream()).toList();
        }
    }
    record Extrusion(long bottom, long topExclusive, Polygon polygon) {}
    /// 去重后的空间线段。divider 为真表示同一领地内部的区域分界，而不是保护边界。
    record Line3D(double x1, double y1, double z1, double x2, double y2, double z2, boolean divider) {}
    default boolean isFlat() { return false; }
    long area();
    long volume();
    Cuboid bounds();
    List<Cuboid> cuboids();
    List<Polygon> polygons();
    List<Polygon> rectangles();
    List<Polygon> slice(int height);
    List<Extrusion> extrusions();
    Point labelPoint();
    /// 合并共线段的三维线框。没有提供线框时，适配器可回退到分层体的原生描边。
    default List<Line3D> wireframe() { return List.of(); }
    /// 真实竖直共享面的平面投影，不含仅在高度上相接的楼层。每条折线都是开放路径。
    default List<List<Point>> dividers() { return List.of(); }
    default List<List<Point>> outlines() { return polygons().stream().flatMap(part -> part.outlines().stream()).toList(); }
    default List<Polygon> footprint(Set<DomainMaps.Capability> capabilities) {
        if (!capabilities.contains(DomainMaps.Capability.POLYGON) && !capabilities.contains(DomainMaps.Capability.MULTI_POLYGON)) {
            return rectangles();
        }
        return capabilities.contains(DomainMaps.Capability.HOLES) || polygons().stream().allMatch(part -> part.holes().isEmpty())
                ? polygons() : rectangles();
    }
}
