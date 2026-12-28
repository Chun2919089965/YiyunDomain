package cn.chlchun.yiyundomain.core.map;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.api.map.MapGeometry;
import cn.chlchun.yiyundomain.core.geometry.ShapeBoundary;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.LongStream;

public final class ProjectedShape implements MapGeometry {
    private final List<Cuboid> boxes;
    private final boolean flat;
    private final Cuboid bounds;
    private final long area;
    private final long volume;
    private final List<Polygon> footprint;
    private final Point label;
    private volatile List<Extrusion> layers;
    private volatile List<Polygon> parts;
    private volatile Lines lines;

    public ProjectedShape(DomainShape shape) {
        flat = shape.flat();
        boxes = shape.regions().stream().map(RegionView::bounds).toList();
        bounds = shape.envelope();
        area = shape.footprintArea();
        volume = shape.volume();
        footprint = project(boxes);
        var largest = boxes.stream().max(Comparator.comparingLong(Cuboid::area)).orElseThrow();
        label = new Point(((long) largest.minX() + largest.maxX() + 1) / 2.0,
                ((long) largest.minZ() + largest.maxZ() + 1) / 2.0);
    }

    public List<Cuboid> cuboids() { return boxes; }
    public boolean isFlat() { return flat; }
    public Cuboid bounds() { return bounds; }
    public long area() { return area; }
    public long volume() { return volume; }
    public List<Polygon> polygons() { return footprint; }
    public Point labelPoint() { return label; }

    private record Lines(List<Line3D> frame, List<List<Point>> seams) {}

    public List<Line3D> wireframe() { return lines().frame(); }
    public List<List<Point>> dividers() { return boxes.size() == 1 ? List.of() : lines().seams(); }

    private Lines lines() {
        var cached = lines;
        if (cached != null) { return cached; }
        var boundary = ShapeBoundary.of(boxes);
        var frame = boundary.ridges().stream().map(line -> switch (line.axis()) {
            case X -> new Line3D(line.from(), line.level(), line.plane(), line.to(), line.level(), line.plane(), line.divider());
            case Y -> new Line3D(line.plane(), line.from(), line.level(), line.plane(), line.to(), line.level(), line.divider());
            case Z -> new Line3D(line.plane(), line.level(), line.from(), line.plane(), line.level(), line.to(), line.divider());
        }).toList();
        var seams = new ArrayList<List<Point>>();
        var walls = boundary.walls().stream().filter(ShapeBoundary.Wall::divider)
                .sorted(Comparator.comparing(ShapeBoundary.Wall::alongX).thenComparingLong(ShapeBoundary.Wall::plane)
                        .thenComparingLong(ShapeBoundary.Wall::from)).toList();
        for (int index = 0; index < walls.size();) {
            var wall = walls.get(index++);
            long end = wall.to();
            while (index < walls.size()) {
                var next = walls.get(index);
                if (next.alongX() != wall.alongX() || next.plane() != wall.plane() || next.from() > end) { break; }
                end = Math.max(end, next.to());
                index++;
            }
            seams.add(wall.alongX() ? List.of(new Point(wall.from(), wall.plane()), new Point(end, wall.plane()))
                    : List.of(new Point(wall.plane(), wall.from()), new Point(wall.plane(), end)));
        }
        var result = new Lines(frame, List.copyOf(seams));
        lines = result;
        return result;
    }

    public List<Polygon> slice(int height) {
        if (flat) { return footprint; }
        return project(boxes.stream().filter(box -> box.minY() <= height && height <= box.maxY()).toList());
    }

    public List<Extrusion> extrusions() {
        if (layers != null) { return layers; }
        long[] cuts = boxes.stream().flatMapToLong(box -> LongStream.of(box.minY(), box.maxY() + 1L)).distinct().sorted().toArray();
        List<Extrusion> result = new ArrayList<>();
        for (int index = 1; index < cuts.length; index++) {
            long bottom = cuts[index - 1];
            for (Polygon polygon : cuts.length == 2 ? footprint : slice((int) bottom)) {
                result.add(new Extrusion(bottom, cuts[index], polygon));
            }
        }
        layers = List.copyOf(result);
        return layers;
    }

    public List<Polygon> rectangles() {
        if (parts != null) { return parts; }
        long[] cuts = boxes.stream().flatMapToLong(box -> LongStream.of(box.minX(), box.maxX() + 1L)).distinct().sorted().toArray();
        List<Cuboid> ordered = boxes.stream().sorted(Comparator.comparingInt(Cuboid::minZ)).toList();
        List<Polygon> result = new ArrayList<>();
        for (int index = 1; index < cuts.length; index++) {
            long start = cuts[index - 1];
            long north = Long.MIN_VALUE;
            long south = Long.MIN_VALUE;
            for (Cuboid box : ordered) {
                if (box.minX() > start || box.maxX() < start) { continue; }
                if (box.minZ() > south) {
                    if (north != Long.MIN_VALUE) { result.add(rectangle(start, north, cuts[index], south)); }
                    north = box.minZ();
                }
                south = Math.max(south, box.maxZ() + 1L);
            }
            if (north != Long.MIN_VALUE) { result.add(rectangle(start, north, cuts[index], south)); }
        }
        parts = List.copyOf(result);
        return parts;
    }

    private static Polygon rectangle(long west, long north, long east, long south) {
        return new Polygon(List.of(new Point(west, north), new Point(west, south), new Point(east, south), new Point(east, north)), List.of());
    }

    private record Ring(List<Point> points, Path2D.Double path, double area, List<List<Point>> holes) {}

    private static List<Polygon> project(List<Cuboid> boxes) {
        if (boxes.isEmpty()) { return List.of(); }
        if (boxes.size() == 1) {
            Cuboid box = boxes.getFirst();
            return List.of(rectangle(box.minX(), box.minZ(), box.maxX() + 1L, box.maxZ() + 1L));
        }
        Path2D.Double combined = new Path2D.Double(Path2D.WIND_NON_ZERO);
        for (Cuboid box : boxes) {
            combined.append(new Rectangle2D.Double(box.minX(), box.minZ(), box.sizeX(), box.sizeZ()), false);
        }
        List<Ring> shells = new ArrayList<>();
        List<Ring> holes = new ArrayList<>();
        List<Point> ring = new ArrayList<>();
        double[] coords = new double[6];
        for (PathIterator path = new Area(combined).getPathIterator(null); !path.isDone(); path.next()) {
            int type = path.currentSegment(coords);
            if (type == PathIterator.SEG_CLOSE) {
                addRing(ring, shells, holes);
                ring = new ArrayList<>();
            } else {
                Point point = new Point(coords[0], coords[1]);
                int prior = ring.indexOf(point);
                if (prior >= 0) {
                    addRing(new ArrayList<>(ring.subList(prior, ring.size())), shells, holes);
                    ring.subList(prior, ring.size()).clear();
                }
                ring.add(point);
            }
        }
        for (Ring hole : holes) {
            Point first = hole.points.getFirst();
            Point next = hole.points.get(1);
            shells.stream().filter(shell -> shell.path.contains((first.east() + next.east()) / 2, (first.south() + next.south()) / 2))
                    .min(Comparator.comparingDouble(Ring::area)).orElseThrow().holes.add(hole.points);
        }
        return shells.stream().map(shell -> new Polygon(shell.points, shell.holes)).toList();
    }

    private static void addRing(List<Point> points, List<Ring> shells, List<Ring> holes) {
        if (points.size() < 4) { return; }
        Path2D.Double outline = new Path2D.Double();
        List<Point> kept = new ArrayList<>();
        double area = 0;
        for (int index = 0; index < points.size(); index++) {
            Point before = points.get((index + points.size() - 1) % points.size());
            Point current = points.get(index);
            Point next = points.get((index + 1) % points.size());
            area += (current.east() - points.getFirst().east()) * (next.south() - current.south());
            if (before.east() == next.east() || before.south() == next.south()) { continue; }
            if (kept.isEmpty()) { outline.moveTo(current.east(), current.south()); }
            else { outline.lineTo(current.east(), current.south()); }
            kept.add(current);
        }
        outline.closePath();
        (area < 0 ? shells : holes).add(new Ring(kept, outline, Math.abs(area), new ArrayList<>()));
    }
}
