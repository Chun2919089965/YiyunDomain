/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.geometry.ShapeBoundary;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleUnaryOperator;
import java.util.function.LongConsumer;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.jspecify.annotations.Nullable;

/// 绘制选区与领地边界。三维模式始终绘制真实棱线，平面模式在不描边时改画水平轮廓。
///
/// 形状只由领地和地形决定，玩家怎么走都不变；离得越远画得越粗，远处的领地也看得清形状。
/// 每块领地的线都画在自己这一侧，不和方块的面重合；父子领地共用的边只画先给出的那块。
/// 同一个位置上叠着两条线时，客户端不知道先画哪条，看上去就是闪烁，所以后画的线总是让开已经画了的。
public final class Outline {

    /// 离方块面的距离。
    private static final double OFFSET = 0.01;
    /// 两个方向都不超过这么长的领地，画完整一圈。
    static final int WHOLE = 128;
    /// 比 [#WHOLE] 更长的边，每这么多格算一次粗细。
    private static final int WIDTH_GRID = 64;
    /// 找重叠的线时，按这么大的格子分开找。
    private static final int CELL = 16;
    private static final int LIMIT_REACH = 24;
    private static final double FACE_OFFSET = 0.05;
    private static final double FACE_THICKNESS = 0.02;
    private static final int FACE_REACH = 64;
    /// 很大的面只画附近一块时，中心按这么多格取整。
    private static final int FACE_GRID = 16;
    /// 让开之后剩下的部分比这还短就不画了。
    private static final double SHORTEST = 0.05;
    private static final double TOUCHING = 1e-6;

    /// 一块范围画成什么样。
    public enum Frame {
        /// 完整的长方体，可附加贴地的一圈。
        BOX,
        /// 只画一圈。
        LOOP;

        public static Frame of(DomainShape shape) {
            return shape.flat() ? LOOP : BOX;
        }
    }

    private final List<Overlay.Element> out;
    private final List<Caption> captions = new ArrayList<>();
    private final @Nullable GroundPath path;
    private final double x;
    private final double z;
    private final double footing;
    private final BorderLines.Covered covered = new BorderLines.Covered();
    /// 画过的线，按所在的格子存放。
    private final Map<Long, List<Overlay.Box>> lines = new HashMap<>();
    /// 多远以内的领地要画。
    private final double reach;
    private final Map<BorderLines.Edge, Double> widths;

    Outline(List<Overlay.Element> out, @Nullable GroundPath path, double x, double z, double footing, double reach) {
        this(out, path, x, z, footing, reach, new HashMap<>());
    }

    Outline(List<Overlay.Element> out, @Nullable GroundPath path, double x, double z, double footing, double reach,
            Map<BorderLines.Edge, Double> widths) {
        this.widths = widths;
        this.out = out;
        this.path = path;
        this.x = x;
        this.z = z;
        this.footing = footing;
        this.reach = reach;
    }

    /// 离得越远越粗，看上去差不多一样清楚。
    static double width(Paint paint, double distance) {
        return paint.width() * (distance <= 24 ? 1 : distance <= 48 ? 2 : 3.5);
    }

    static double stableDistance(@Nullable Double previous, double distance) {
        if (previous == null) { return distance; }
        if (previous <= 24 && distance <= 28 || previous > 48 && distance > 44
                || previous > 24 && previous <= 48 && distance > 20 && distance <= 52) { return previous; }
        return distance;
    }

    /// 一条边只有一种粗细，按离玩家最近的地方算：走动时整条一起变，不会切成几截。
    private double width(BorderLines.Edge whole, int at, Paint paint) {
        int from = Math.floorDiv(at, WIDTH_GRID) * WIDTH_GRID;
        var edge = whole.length() <= WHOLE ? whole : whole.part(Math.max(from, whole.from()), Math.min(from + WIDTH_GRID, whole.to()));
        double distance = edge.distance(x, z);
        Double before = widths.get(edge);
        double stable = stableDistance(before, distance);
        if (before == null || before != stable) {
            if (before == null && widths.size() >= 8192) { widths.clear(); }
            widths.put(edge, stable);
        }
        return width(paint, stable);
    }

    /// 转角和接在上面的两条边里较粗的一样粗。
    private double width(BorderLines.Corner corner, Cuboid b, Paint paint) {
        return BorderLines.edges(b).stream().filter(edge -> edge.touches(corner))
                .mapToDouble(edge -> width(edge, end(edge, corner), paint)).max().orElseThrow();
    }

    /// 边上挨着这个角的那一格。
    private static int end(BorderLines.Edge edge, BorderLines.Corner corner) {
        return (edge.alongX() ? corner.x() : corner.z()) == edge.from() ? edge.from() : edge.to() - 1;
    }

    /// 文字放大几倍，远处才看得清。
    static float textScale(double distance) {
        return distance <= 16 ? 1 : distance <= 32 ? 1.6F : distance <= 64 ? 2.6F : 4;
    }

    /// 正在圈的范围和冲突的部分：不管多大、多远都画完整。
    public void whole(Cuboid b, Paint paint, Frame frame) {
        draw(b, paint, frame, BorderLines.edges(b), BorderLines.corners(b));
    }

    /// 邻居、父领地、子领地和点开的领地。
    public void domain(Cuboid b, Paint paint, Frame frame) {
        if (BorderLines.gap(b, x, z) > reach) {
            return;
        }
        boolean small = b.sizeX() <= WHOLE && b.sizeZ() <= WHOLE;
        draw(b, paint, frame, BorderLines.around(b, x, z, reach, WHOLE), BorderLines.corners(b).stream()
                .filter(corner -> small || corner.distance(x, z) <= reach).toList());
    }

    private record Stroke(Material material, int rgb, double width) {}

    void composite(Cuboid bounds, ShapeBoundary shape, Paint paint, Frame frame, BorderConfig.@Nullable Divider divider) {
        if (frame == Frame.LOOP) { bounds = bounds.withHeight(Integer.MIN_VALUE, Integer.MAX_VALUE); }
        if (!BorderLines.isInside(bounds, x, z) && BorderLines.gap(bounds, x, z) > reach) { return; }
        var outer = new Stroke(paint.material(), paint.rgb(), paint.width());
        var inner = divider == null ? null : new Stroke(divider.material(), divider.rgb(), divider.width());
        for (boolean seam : new boolean[]{false, true}) {
            Stroke stroke = seam ? inner : outer;
            if (stroke == null) { continue; }
            if (frame == Frame.BOX) {
                for (var ridge : shape.ridges()) {
                    if (ridge.divider() == seam) { ridge(bounds, ridge, paint, stroke); }
                }
                if (path == null) { continue; }
            }
            for (var wall : shape.walls()) {
                if (wall.divider() != seam) { continue; }
                var whole = BorderLines.edge(wall);
                var edge = BorderLines.visible(whole, bounds, x, z, reach, WHOLE);
                if (edge == null) { continue; }
                GroundPath.Run previous = null;
                for (var run : runs(edge, bounds)) {
                    if (frame == Frame.LOOP || wall.contains(run.height())) {
                        horizontal(whole, run.from(), run.to(), wall.inside(), run.height() + OFFSET, 0, paint, stroke, true);
                    }
                    if (previous != null && previous.to() == run.from()) {
                        double low = Math.min(previous.height(), run.height());
                        double high = Math.max(previous.height(), run.height());
                        if (frame == Frame.BOX) { low = Math.max(wall.bottom(), low); high = Math.min(wall.top(), high); }
                        if (high > low) {
                            double weight = width(whole, run.from(), paint) * stroke.width / paint.width();
                            double along = run.from() - (previous.height() < run.height() ? weight : 0);
                            double side = inset(edge.plane(), wall.inside(), weight);
                            add(Axis.Y, new Overlay.Box(edge.alongX() ? along : side, low, edge.alongX() ? side : along,
                                    weight, high - low, weight, stroke.material, stroke.rgb));
                        }
                    }
                    previous = run;
                }
            }
        }
    }

    private void ridge(Cuboid bounds, ShapeBoundary.Ridge ridge, Paint paint, Stroke stroke) {
        if (ridge.axis() == Axis.Y) {
            double distance = Math.hypot(x - ridge.plane(), z - ridge.level());
            if (distance > reach && (bounds.sizeX() > WHOLE || bounds.sizeZ() > WHOLE)) { return; }
            var key = new BorderLines.Edge(true, (int) ridge.level(), (int) ridge.plane(), (int) ridge.plane(), 1);
            double weight = width(key, key.from(), paint) * stroke.width / paint.width();
            add(Axis.Y, new Overlay.Box(inset(ridge.plane(), ridge.inward(), weight), ridge.from(),
                    inset(ridge.level(), ridge.vertical(), weight), weight, ridge.to() - ridge.from(), weight, stroke.material, stroke.rgb));
        } else {
            var whole = new BorderLines.Edge(ridge.axis() == Axis.X, (int) ridge.plane(), (int) ridge.from(), (int) ridge.to(), ridge.inward());
            var edge = BorderLines.visible(whole, bounds, x, z, reach, WHOLE);
            if (edge != null) {
                horizontal(whole, edge.from(), edge.to(), ridge.inward(), ridge.level(), ridge.vertical(), paint, stroke, false);
            }
        }
    }

    private static double inset(double at, int direction, double weight) {
        return direction == 0 ? at - weight / 2 : direction > 0 ? at + OFFSET : at - OFFSET - weight;
    }

    private void horizontal(BorderLines.Edge whole, int from, int to, int inside, double height, int vertical, Paint paint, Stroke stroke, boolean terrain) {
        for (int start = from; start < to; ) {
            int end = whole.length() <= WHOLE ? to : Math.min(to, (Math.floorDiv(start, WIDTH_GRID) + 1) * WIDTH_GRID);
            double weight = width(whole, start, paint) * stroke.width / paint.width();
            double side = inset(whole.plane(), inside, weight);
            double level = terrain ? height : inset(height, vertical, weight);
            boolean east = whole.alongX();
            add(east ? Axis.X : Axis.Z, new Overlay.Box(east ? start : side, level, east ? side : start,
                    east ? end - start : weight, weight, east ? weight : end - start, stroke.material, stroke.rgb));
            start = end;
        }
    }

    public boolean regionName(Cuboid bounds, boolean flat, Component name, boolean focus) {
        if (!BorderLines.isInside(bounds, x, z) && BorderLines.gap(bounds, x, z) > reach) { return false; }
        double east = anchor(x, bounds.minX(), bounds.maxX());
        double south = anchor(z, bounds.minZ(), bounds.maxZ());
        double ground = path == null ? footing : path.surface(east, south);
        double level = Math.abs(ground - footing) > 4 && !flat ? footing : ground;
        double height = flat ? level + 2.8 : Math.clamp(level + 2.8, bounds.minY() + 0.5, bounds.maxY() + 0.5);
        double distance = Math.hypot(Math.hypot(east - x, south - z), height - footing);
        float scale = textScale(distance) * (focus ? 1.18F : 1);
        return caption(east, height, south, name, scale, flat ? Double.POSITIVE_INFINITY : bounds.maxY() + 0.5);
    }

    private static double anchor(double viewer, int low, int high) {
        double middle = (low + (double) high + 1) / 2;
        double near = Math.rint(viewer / 4) * 4;
        return Math.clamp(Math.clamp(middle, near - 8, near + 8), low + 0.5, high + 0.5);
    }

    private record Caption(double yaw, double pitch, double radius) {
        boolean overlaps(Caption other) {
            double distance = radius + other.radius;
            double turn = Math.abs(yaw - other.yaw);
            return Math.abs(pitch - other.pitch) < distance && Math.min(turn, Math.TAU - turn) * Math.cos(pitch) < distance * 3;
        }
    }

    private boolean caption(double east, double height, double south, Component name, float scale, double ceiling) {
        double horizontal = Math.hypot(east - x, south - z);
        double yaw = Math.atan2(south - z, east - x);
        for (int step = 0; step <= 2; step++) {
            double level = height + step * scale * 0.9;
            if (level > ceiling) { break; }
            double vertical = level - footing - 1.62;
            var candidate = new Caption(yaw, Math.atan2(vertical, horizontal),
                    Math.atan2(scale * 0.36, Math.hypot(horizontal, vertical)));
            if (captions.stream().anyMatch(candidate::overlaps)) { continue; }
            captions.add(candidate);
            out.add(new Overlay.Label(east, level, south, name, scale));
            return true;
        }
        return false;
    }

    private void draw(Cuboid b, Paint paint, Frame frame, List<BorderLines.Edge> parts, List<BorderLines.Corner> corners) {
        boolean box = frame == Frame.BOX;
        if (!box) { b = b.withHeight(Integer.MIN_VALUE, Integer.MAX_VALUE); }
        double floor = b.minY();
        double ceiling = b.maxY() + 1.0;
        for (BorderLines.Edge part : parts) {
            BorderLines.Edge whole = BorderLines.edges(b).stream().filter(edge -> edge.alongX() == part.alongX() && edge.inside() == part.inside())
                    .findFirst().orElseThrow();
            if (!box || path != null) {
                ground(whole, part, b, paint, box);
            }
            // 两块地的顶边、底边不在同一个高度，所以不看地面那条画过没有。
            if (box) {
                line(b, whole, part.from(), part.to(), w -> ceiling - OFFSET - w, paint);
                line(b, whole, part.from(), part.to(), _ -> floor + OFFSET, paint);
            }
        }
        for (BorderLines.Corner corner : corners) {
            if (box) {
                post(corner, floor + OFFSET, ceiling - OFFSET, width(corner, b, paint), paint);
            } else {
                joint(corner, b, paint);
            }
        }
    }

    /// 没有竖线的转角：把两条边接上，高低不同时也不断开。
    private void joint(BorderLines.Corner corner, Cuboid b, Paint paint) {
        double w = width(corner, b, paint);
        if (path == null) {
            double level = clamp(planeHeight(b), b, w);
            post(corner, level, level + w, w, paint);
            return;
        }
        double[] heights = BorderLines.edges(b).stream().filter(edge -> edge.touches(corner))
                .mapToDouble(edge -> path.height(edge, end(edge, corner))).filter(Double::isFinite).map(height -> clamp(height, b, w)).sorted().toArray();
        if (heights.length == 0) {
            return;
        }
        post(corner, heights[0], heights[heights.length - 1] + w, w, paint);
    }

    private double planeHeight(Cuboid bounds) {
        return Math.clamp(footing, bounds.minY(), bounds.maxY());
    }

    private List<GroundPath.Run> runs(BorderLines.Edge edge, Cuboid bounds) {
        return path == null ? List.of(new GroundPath.Run(edge.from(), edge.to(), planeHeight(bounds))) : path.along(edge);
    }

    /// 贴着地面首尾相接的几段，高低不同的地方用竖线连起来。先画的领地已经画了的部分跳过。
    private void ground(BorderLines.Edge whole, BorderLines.Edge part, Cuboid b, Paint paint, boolean box) {
        GroundPath.Run previous = null;
        boolean drawing = false;
        double first = whole.from() + corner(b, whole, whole.from(), paint);
        double last = whole.to() - corner(b, whole, whole.to(), paint);
        for (GroundPath.Run run : runs(part, b)) {
            BorderLines.Edge edge = part.part(run.from(), run.to());
            List<BorderLines.Edge> left = covered.left(edge);
            // 中间有没加载的地方时不连起来。
            if (previous != null && previous.to() == run.from() && (drawing || !left.isEmpty())) {
                step(whole, run.from(), previous.height(), run.height(), first, last, b, paint);
            }
            left.forEach(piece -> level(whole, new GroundPath.Run(piece.from(), piece.to(), run.height()), b, paint, box));
            // 地面在它的上面或下面时，线停在了顶面、底面，地面上还是空的，例如二楼的子领地。
            if (run.height() >= b.minY() && run.height() < b.maxY() + 1.0) {
                covered.add(edge);
            }
            previous = run;
            drawing = !left.isEmpty();
        }
    }

    /// 地面在领地的上面或下面时，线停在顶面、底面。
    private static double clamp(double height, Cuboid b, double width) {
        double low = b.minY() + OFFSET;
        return Math.clamp(height + OFFSET, low, Math.max(low, b.maxY() + 1.0 - OFFSET - width));
    }

    private void level(BorderLines.Edge whole, GroundPath.Run run, Cuboid b, Paint paint, boolean box) {
        double y = clamp(run.height(), b, paint.width());
        // 和已经画了的顶边、底边重合时不再画。
        if (box && (y + 2 * paint.width() >= b.maxY() + 1.0 - OFFSET || y - paint.width() <= b.minY() + OFFSET)) {
            return;
        }
        line(b, whole, run.from(), run.to(), w -> clamp(run.height(), b, w), paint);
    }

    /// 台阶上竖着的一小段，画在较低的那一格里，接在两段横线之间。
    ///
    /// @param first 从这里到 `last` 可以画，再往外是转角的竖线占着的地方
    private void step(BorderLines.Edge whole, int at, double before, double after, double first, double last, Cuboid b, Paint paint) {
        double w = width(whole, at, paint);
        double start = clamp(before, b, w);
        double end = clamp(after, b, w);
        double low = Math.min(start, end) + w;
        double high = Math.max(start, end);
        double from = start < end ? at - w : at;
        if (high > low && from >= first && from + w <= last) {
            box(whole, from, w, low, high - low, w, paint);
        }
    }

    /// 两头在转角上时让出多少，留给竖线。
    private double corner(Cuboid b, BorderLines.Edge whole, int at, Paint paint) {
        return OFFSET + width(BorderLines.corners(b).stream().filter(corner -> whole.touches(corner) && (whole.alongX() ? corner.x() : corner.z()) == at)
                .findFirst().orElseThrow(), b, paint);
    }

    /// @param height 这么粗的线画在什么高度
    private void line(Cuboid b, BorderLines.Edge whole, int from, int to, DoubleUnaryOperator height, Paint paint) {
        for (int at = from; at < to; ) {
            double width = width(whole, at, paint);
            int end = to;
            if (whole.length() > WHOLE) {
                // 粗细相同的几段连成一条。
                end = Math.min(to, (Math.floorDiv(at, WIDTH_GRID) + 1) * WIDTH_GRID);
                while (end < to && width(whole, end, paint) == width) {
                    end = Math.min(to, end + WIDTH_GRID);
                }
            }
            double start = at == whole.from() ? at + corner(b, whole, at, paint) : at;
            double stop = end == whole.to() ? end - corner(b, whole, end, paint) : end;
            if (stop > start) {
                box(whole, start, stop - start, height.applyAsDouble(width), width, width, paint);
            }
            at = end;
        }
    }

    private void box(BorderLines.Edge edge, double along, double length, double y, double height, double width, Paint paint) {
        double side = edge.inside() > 0 ? edge.plane() + OFFSET : edge.plane() - OFFSET - width;
        if (edge.alongX()) {
            add(length >= height ? Axis.X : Axis.Y, new Overlay.Box(along, y, side, length, height, width, paint.material(), paint.rgb()));
        } else {
            add(length >= height ? Axis.Z : Axis.Y, new Overlay.Box(side, y, along, width, height, length, paint.material(), paint.rgb()));
        }
    }

    private void post(BorderLines.Corner corner, double low, double high, double w, Paint paint) {
        if (high > low) {
            add(Axis.Y, new Overlay.Box(corner.insideX() > 0 ? corner.x() + OFFSET : corner.x() - OFFSET - w, low,
                    corner.insideZ() > 0 ? corner.z() + OFFSET : corner.z() - OFFSET - w, w, high - low, w, paint.material(), paint.rgb()));
        }
    }

    /// 沿着长的方向切掉和已有的线重叠的部分，画剩下的。
    private void add(Axis axis, Overlay.Box box) {
        List<Overlay.Box> left = List.of(box);
        Set<Overlay.Box> near = new LinkedHashSet<>();
        cells(box, cell -> near.addAll(lines.getOrDefault(cell, List.of())));
        for (Overlay.Box drawn : near) {
            if (overlaps(drawn, box)) {
                left = left.stream().flatMap(part -> without(axis, part, drawn)).toList();
            }
        }
        left.forEach(part -> cells(part, cell -> lines.computeIfAbsent(cell, _ -> new ArrayList<>()).add(part)));
        out.addAll(left);
    }

    private static void cells(Overlay.Box box, LongConsumer cell) {
        for (int cx = cell(box.x()); cx <= cell(box.x() + box.sizeX()); cx++) {
            for (int cz = cell(box.z()); cz <= cell(box.z() + box.sizeZ()); cz++) {
                cell.accept((long) cx << 32 | cz & 0xFFFFFFFFL);
            }
        }
    }

    private static int cell(double at) {
        return (int) Math.floor(at / CELL);
    }

    private static boolean overlaps(Overlay.Box a, Overlay.Box b) {
        return Math.min(a.x() + a.sizeX(), b.x() + b.sizeX()) - Math.max(a.x(), b.x()) > TOUCHING
                && Math.min(a.y() + a.sizeY(), b.y() + b.sizeY()) - Math.max(a.y(), b.y()) > TOUCHING
                && Math.min(a.z() + a.sizeZ(), b.z() + b.sizeZ()) - Math.max(a.z(), b.z()) > TOUCHING;
    }

    private static Stream<Overlay.Box> without(Axis axis, Overlay.Box part, Overlay.Box drawn) {
        if (!overlaps(part, drawn)) {
            return Stream.of(part);
        }
        double from = start(axis, part);
        double to = from + length(axis, part);
        double cut = start(axis, drawn);
        return Stream.of(between(axis, part, from, cut), between(axis, part, cut + length(axis, drawn), to))
                .filter(rest -> length(axis, rest) >= SHORTEST);
    }

    private static double start(Axis axis, Overlay.Box box) {
        return switch (axis) {
            case X -> box.x();
            case Y -> box.y();
            case Z -> box.z();
        };
    }

    public static List<Overlay.Element> compact(List<Overlay.Element> elements) {
        int kept = 0;
        for (int index = 0; index < elements.size(); index++) {
            Overlay.Element next = elements.get(index);
            if (kept > 0 && next instanceof Overlay.Box box && elements.get(kept - 1) instanceof Overlay.Box previous
                    && box.color() >= 0 && box.color() == previous.color() && box.material() == previous.material()) {
                Axis axis = box.sizeX() > box.sizeY() && box.sizeX() > box.sizeZ() ? Axis.X : box.sizeZ() > box.sizeY() ? Axis.Z : Axis.Y;
                double from = start(axis, previous);
                double end = start(axis, box) + length(axis, box);
                if (from + length(axis, previous) == start(axis, box) && end - from <= 64 && sameSection(axis, previous, box)) {
                    elements.set(kept - 1, between(axis, previous, from, end));
                    continue;
                }
            }
            if (index != kept) {
                elements.set(kept, next);
            }
            kept++;
        }
        if (kept != elements.size()) {
            elements.subList(kept, elements.size()).clear();
        }
        return elements;
    }

    private static boolean sameSection(Axis axis, Overlay.Box first, Overlay.Box second) {
        return (axis == Axis.X || first.x() == second.x() && first.sizeX() == second.sizeX() && first.sizeX() < 0.5)
                && (axis == Axis.Y || first.y() == second.y() && first.sizeY() == second.sizeY() && first.sizeY() < 0.5)
                && (axis == Axis.Z || first.z() == second.z() && first.sizeZ() == second.sizeZ() && first.sizeZ() < 0.5);
    }

    private static double length(Axis axis, Overlay.Box box) {
        return switch (axis) {
            case X -> box.sizeX();
            case Y -> box.sizeY();
            case Z -> box.sizeZ();
        };
    }

    private static Overlay.Box between(Axis axis, Overlay.Box b, double from, double to) {
        return switch (axis) {
            case X -> new Overlay.Box(from, b.y(), b.z(), to - from, b.sizeY(), b.sizeZ(), b.material(), b.color());
            case Y -> new Overlay.Box(b.x(), from, b.z(), b.sizeX(), to - from, b.sizeZ(), b.material(), b.color());
            case Z -> new Overlay.Box(b.x(), b.y(), from, b.sizeX(), b.sizeY(), to - from, b.material(), b.color());
        };
    }

    // ———————————————————————— 推拉的面 ————————————————————————

    /// 准星指着的面，用半透明薄片高亮。往里让一点，不和方块、隔壁的面重合。
    public void face(Cuboid b, Face face) {
        face(b, face, FACE_REACH);
    }

    public void change(Cuboid piece, boolean flat, boolean added) {
        double centerX = Math.rint(x / FACE_GRID) * FACE_GRID;
        double centerY = Math.rint(footing / FACE_GRID) * FACE_GRID;
        double centerZ = Math.rint(z / FACE_GRID) * FACE_GRID;
        double west = Math.max(piece.minX() + FACE_OFFSET, centerX - FACE_REACH);
        double east = Math.min(piece.maxX() + 1.0 - FACE_OFFSET, centerX + FACE_REACH);
        double north = Math.max(piece.minZ() + FACE_OFFSET, centerZ - FACE_REACH);
        double south = Math.min(piece.maxZ() + 1.0 - FACE_OFFSET, centerZ + FACE_REACH);
        double bottom = flat ? footing + FACE_OFFSET : Math.max(piece.minY() + FACE_OFFSET, centerY - FACE_REACH);
        double top = flat ? bottom + FACE_THICKNESS : Math.min(piece.maxY() + 1.0 - FACE_OFFSET, centerY + FACE_REACH);
        if (west >= east || bottom >= top || north >= south) { return; }
        out.add(new Overlay.Box(west, bottom, north, east - west, top - bottom, south - north,
                added ? Material.LIME_STAINED_GLASS : Material.ORANGE_STAINED_GLASS, -1));
    }

    private void face(Cuboid b, Face face, int reach) {
        double plane = face.direction() > 0 ? b.coordinate(face) + 1.0 - FACE_OFFSET - FACE_THICKNESS : b.coordinate(face) + FACE_OFFSET;
        // 很大的面只画附近的一块，按格取整，走动时不会一直变。
        double cx = Math.rint(x / FACE_GRID) * FACE_GRID;
        double cy = Math.rint(footing / FACE_GRID) * FACE_GRID;
        double cz = Math.rint(z / FACE_GRID) * FACE_GRID;
        double x0 = Math.max(b.minX() + FACE_OFFSET, cx - reach);
        double y0 = Math.max(b.minY() + FACE_OFFSET, cy - reach);
        double z0 = Math.max(b.minZ() + FACE_OFFSET, cz - reach);
        double sx = Math.min(b.maxX() + 1 - FACE_OFFSET, cx + reach) - x0;
        double sy = Math.min(b.maxY() + 1 - FACE_OFFSET, cy + reach) - y0;
        double sz = Math.min(b.maxZ() + 1 - FACE_OFFSET, cz + reach) - z0;
        Material glass = Material.YELLOW_STAINED_GLASS;
        Overlay.Box sheet = switch (face.axis()) {
            case X -> new Overlay.Box(plane, y0, z0, FACE_THICKNESS, sy, sz, glass, -1);
            case Y -> new Overlay.Box(x0, plane, z0, sx, FACE_THICKNESS, sz, glass, -1);
            case Z -> new Overlay.Box(x0, y0, plane, sx, sy, FACE_THICKNESS, glass, -1);
        };
        if (sheet.sizeX() > 0 && sheet.sizeY() > 0 && sheet.sizeZ() > 0) {
            out.add(sheet);
        }
    }

    /// 指着的面最远能推到哪里，用虚线画出来。
    public void limit(Cuboid b, Face face, int coordinate) {
        Cuboid reached = b.withFace(face, coordinate);
        for (BorderLines.Edge whole : BorderLines.edges(reached)) {
            boolean vertical = face.axis() == Axis.Y;
            if (!vertical && (whole.alongX() != (face.axis() == Axis.Z) || whole.inside() == face.direction())) {
                continue;
            }
            for (BorderLines.Edge edge : BorderLines.near(List.of(whole), x, z, Double.MAX_VALUE, LIMIT_REACH)) {
                for (int at = edge.from(); at < edge.to(); at += 2) {
                    DoubleUnaryOperator y;
                    if (vertical) {
                        y = w -> face.direction() > 0 ? coordinate + 1.0 - OFFSET - w : coordinate + OFFSET;
                    } else {
                        double height = path == null ? planeHeight(reached) : path.height(edge, at);
                        if (Double.isNaN(height)) {
                            continue;
                        }
                        y = w -> clamp(height, reached, w);
                    }
                    line(reached, whole, at, Math.min(at + 1, edge.to()), y, Paint.LIMIT);
                }
            }
        }
    }

    // ———————————————————————— 文字 ————————————————————————

    /// 各个方向的长度，写在靠近玩家的边上。高度只在画了完整的框时才写。
    public void lengths(Cuboid b, @Nullable Cuboid original, Frame frame) {
        double nearX = Math.abs(x - b.minX()) < Math.abs(x - b.maxX()) ? b.minX() : b.maxX() + 1.0;
        double nearZ = Math.abs(z - b.minZ()) < Math.abs(z - b.maxZ()) ? b.minZ() : b.maxZ() + 1.0;
        double y = frame == Frame.LOOP ? footing + 1.5 : Math.clamp(footing + 1.5, b.minY(), b.maxY() + 1.0);
        // 按格取整，走动时不会一直变。
        double middleX = Math.clamp(Math.rint(x / 4) * 4, b.minX(), b.maxX() + 1.0);
        double middleZ = Math.clamp(Math.rint(z / 4) * 4, b.minZ(), b.maxZ() + 1.0);
        out.add(new Overlay.Label(middleX, y, nearZ, length("X", b, original, Axis.X)));
        out.add(new Overlay.Label(nearX, y, middleZ, length("Z", b, original, Axis.Z)));
        if (frame == Frame.BOX) {
            out.add(new Overlay.Label(nearX, y + 0.6, nearZ, length("Y", b, original, Axis.Y)));
        }
    }

    private static Component length(String name, Cuboid b, @Nullable Cuboid original, Axis axis) {
        int delta = original == null ? 0 : b.size(axis) - original.size(axis);
        return Component.text(name + " " + b.size(axis) + (delta == 0 ? "" : " (%+d)".formatted(delta)));
    }

    /// 领地的名字，写在离玩家最近的边上。
    public void name(Cuboid b, Component name) {
        BorderLines.edges(b).stream().min(Comparator.comparingDouble(edge -> edge.distance(x, z)))
                .ifPresent(edge -> name(edge, b.minY(), b.maxY() + 1.0, name));
    }

    void name(ShapeBoundary shape, double height, Component name) {
        shape.walls().stream().filter(wall -> !wall.divider() && wall.contains(height))
                .min(Comparator.comparingDouble(wall -> BorderLines.edge(wall).distance(x, z)))
                .ifPresent(wall -> name(BorderLines.edge(wall), wall.bottom(), wall.top(), name));
    }

    private void name(BorderLines.Edge edge, double bottom, double top, Component name) {
        double distance = edge.distance(x, z);
        if (distance > reach) { return; }
        double along = Math.clamp(Math.rint(edge.along(x, z) / 4) * 4, edge.from(), edge.to());
        int block = (int) Math.min(Math.floor(along), edge.to() - 1);
        float scale = textScale(distance);
        double ground = path == null ? footing : path.height(edge, block);
        double level = Math.clamp((Double.isNaN(ground) ? footing : ground) + 1.6 + scale * 0.6, bottom, top);
        caption(edge.alongX() ? along : edge.plane(), level, edge.alongX() ? edge.plane() : along, name, scale, top);
    }

    // ———————————————————————— 附属插件的图形 ————————————————————————

    /// 长方体的 12 条棱，不看地面。
    public static void box(List<Overlay.Element> out, Cuboid b, int color) {
        double w = Paint.DRAFT.width();
        double[] x = {b.minX(), b.maxX() + 1.0};
        double[] y = {b.minY(), b.maxY() + 1.0};
        double[] z = {b.minZ(), b.maxZ() + 1.0};
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                out.add(new Overlay.Box(x[0], y[i] - w / 2, z[j] - w / 2, x[1] - x[0], w, w, Paint.DRAFT.material(), color));
                out.add(new Overlay.Box(x[i] - w / 2, y[0], z[j] - w / 2, w, y[1] - y[0], w, Paint.DRAFT.material(), color));
                out.add(new Overlay.Box(x[i] - w / 2, y[j] - w / 2, z[0], w, w, z[1] - z[0], Paint.DRAFT.material(), color));
            }
        }
    }

    /// 高亮整个面。
    public static void sheet(List<Overlay.Element> out, Cuboid b, Face face) {
        new Outline(out, new GroundPath((_, _) -> Double.NaN, 0), (b.minX() + b.maxX()) / 2.0, (b.minZ() + b.maxZ()) / 2.0, (b.minY() + b.maxY()) / 2.0, 0)
                .face(b, face, Integer.MAX_VALUE / 4);
    }
}
