package cn.chlchun.yiyundomain.core.geometry;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// 组合区域的真实棱线和侧壁。所有坐标都在方块面上，区间左闭右开，计算量与区域数量而非方块数量相关。
public record ShapeBoundary(List<Ridge> ridges, List<Wall> walls) {
    public ShapeBoundary {
        ridges = List.copyOf(ridges);
        walls = List.copyOf(walls);
    }

    /// 横棱固定坐标为横向平面和 Y，竖棱固定坐标为 X 和 Z。方向用于将线宽偏移到实体内部，0 表示居中。
    public record Ridge(Axis axis, long plane, long level, long from, long to, int inward, int vertical, boolean divider) {}

    /// 垂直侧壁，inside 为 0 表示两侧都受同一领地保护。
    public record Wall(boolean alongX, long plane, long from, long to, long bottom, long top, int inside) {
        public boolean divider() { return inside == 0; }
        public boolean contains(double height) { return height >= bottom && height < top; }
    }

    private record Support(Axis axis, long plane, long level) {}
    private record Side(boolean alongX, long plane) {}
    private record Patch(long from, long to, long bottom, long top, int mask) {}

    public static ShapeBoundary of(List<Cuboid> boxes) {
        var supports = new HashSet<Support>();
        var sides = new HashMap<Side, List<Patch>>();
        for (var box : boxes) {
            for (var axis : Axis.values()) {
                Axis across = axis == Axis.X ? Axis.Z : Axis.X;
                Axis up = axis == Axis.Y ? Axis.Z : Axis.Y;
                for (long plane : new long[]{min(box, across), end(box, across)}) {
                    supports.add(new Support(axis, plane, min(box, up)));
                    supports.add(new Support(axis, plane, end(box, up)));
                    if (axis != Axis.Y) {
                        var side = new Side(axis == Axis.X, plane);
                        sides.computeIfAbsent(side, _ -> new ArrayList<>()).add(new Patch(min(box, axis), end(box, axis),
                                box.minY(), box.maxY() + 1L, plane == min(box, across) ? 1 : 2));
                    }
                }
            }
        }
        var ridges = new ArrayList<Ridge>();
        for (var support : supports) { sweep(support, boxes, ridges); }
        ridges.sort(Comparator.comparing(Ridge::divider).thenComparing(Ridge::axis).thenComparingLong(Ridge::plane)
                .thenComparingLong(Ridge::level).thenComparingLong(Ridge::from));
        var walls = new ArrayList<Wall>();
        sides.forEach((side, patches) -> walls(side, patches, walls));
        walls.sort(Comparator.comparing(Wall::divider).thenComparing(Wall::alongX).thenComparingLong(Wall::plane)
                .thenComparingInt(Wall::inside).thenComparingLong(Wall::bottom).thenComparingLong(Wall::top).thenComparingLong(Wall::from));
        return new ShapeBoundary(ridges, walls);
    }

    private static long min(Cuboid box, Axis axis) {
        return switch (axis) { case X -> box.minX(); case Y -> box.minY(); case Z -> box.minZ(); };
    }

    private static long end(Cuboid box, Axis axis) {
        return switch (axis) { case X -> box.maxX() + 1L; case Y -> box.maxY() + 1L; case Z -> box.maxZ() + 1L; };
    }

    private static int sides(Cuboid box, Axis axis, long at) {
        if (at < min(box, axis) || at > end(box, axis)) { return 0; }
        return at == min(box, axis) ? 2 : at == end(box, axis) ? 1 : 3;
    }

    /// 沿候选棱扫描四个象限。低四位记录占用，高四位仅记录在此转角的区域，避免把穿过整面的直线误认作接缝。
    private static void sweep(Support line, List<Cuboid> boxes, List<Ridge> output) {
        var events = new TreeMap<Long, Integer>();
        for (var box : boxes) {
            int across = sides(box, line.axis == Axis.X ? Axis.Z : Axis.X, line.plane);
            int up = sides(box, line.axis == Axis.Y ? Axis.Z : Axis.Y, line.level);
            if (across == 0 || up == 0) { continue; }
            int mask = ((up & 1) != 0 ? across : 0) | ((up & 2) != 0 ? across << 2 : 0);
            if (Integer.bitCount(mask) == 1) { mask |= mask << 4; }
            toggle(events, min(box, line.axis), mask);
            toggle(events, end(box, line.axis), mask);
        }
        int active = 0;
        long start = 0;
        for (var event : events.entrySet()) {
            long stop = event.getKey();
            if (active >= 16) {
                int filled = active & 15;
                boolean diagonal = filled == 6 || filled == 9;
                int count = Integer.bitCount(filled);
                boolean divider = !diagonal && (count == 2 || count == 4);
                int corner = diagonal ? Integer.lowestOneBit(filled) : count == 3 ? 15 ^ filled : filled;
                int towardInterior = count == 3 ? -1 : 1;
                int inward = towardInterior * direction(corner, 5, 10);
                int vertical = towardInterior * direction(corner, 3, 12);
                if (!output.isEmpty()) {
                    var last = output.getLast();
                    if (last.axis == line.axis && last.plane == line.plane && last.level == line.level && last.to == start
                            && last.inward == inward && last.vertical == vertical && last.divider == divider) {
                        start = output.removeLast().from;
                    }
                }
                output.add(new Ridge(line.axis, line.plane, line.level, start, stop, inward, vertical, divider));
            }
            start = stop;
            active ^= event.getValue();
        }
    }

    private static int direction(int mask, int negative, int positive) {
        return (mask & negative) == 0 ? 1 : (mask & positive) == 0 ? -1 : 0;
    }

    private static void toggle(Map<Long, Integer> events, long at, int mask) {
        events.merge(at, mask, (before, after) -> before ^ after);
    }

    private static void walls(Side side, List<Patch> faces, List<Wall> output) {
        long[] cuts = faces.stream().flatMapToLong(face -> java.util.stream.LongStream.of(face.from, face.to)).distinct().sorted().toArray();
        record Strip(long low, long high, int inside) {}
        var last = new HashMap<Strip, Integer>();
        for (int index = 1; index < cuts.length; index++) {
            long start = cuts[index - 1];
            var heights = new TreeMap<Long, Integer>();
            for (var face : faces) {
                if (face.from > start || face.to <= start) { continue; }
                toggle(heights, face.bottom, face.mask);
                toggle(heights, face.top, face.mask);
            }
            long low = 0;
            int active = 0;
            for (var event : heights.entrySet()) {
                if (event.getValue() == 0) { continue; }
                long high = event.getKey();
                if (active != 0) {
                    int inside = active == 3 ? 0 : active == 1 ? 1 : -1;
                    var key = new Strip(low, high, inside);
                    var previous = last.get(key);
                    if (previous != null && output.get(previous).to == start) {
                        output.set(previous, new Wall(side.alongX, side.plane, output.get(previous).from, cuts[index], low, high, inside));
                    } else {
                        last.put(key, output.size());
                        output.add(new Wall(side.alongX, side.plane, start, cuts[index], low, high, inside));
                    }
                }
                active ^= event.getValue();
                low = high;
            }
        }
    }
}
