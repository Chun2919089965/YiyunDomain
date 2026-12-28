package cn.chlchun.yiyundomain.api.domain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/// 不可变的领地形状。区域在三维空间中不得重叠，允许共面相邻或上下分层。
/// `envelope` 仅用于粗筛，可能包含空洞；保护判断须使用真实区域。占地按水平投影的并集计算。
public record DomainShape(List<RegionView> regions, int nextId, boolean flat, Cuboid envelope, long footprintArea, long volume) {
    public static final int MAX_REGIONS = 128;

    public DomainShape {
        regions = List.copyOf(regions);
        if (regions.isEmpty() || regions.size() > MAX_REGIONS) {
            throw new IllegalArgumentException("Invalid region count");
        }
        envelope = regions.getFirst().bounds();
        volume = 0;
        for (int index = 0; index < regions.size(); index++) {
            RegionView part = regions.get(index);
            Cuboid box = part.bounds();
            if (flat && (box.minY() != envelope.minY() || box.maxY() != envelope.maxY())) {
                throw new IllegalArgumentException("Flat regions must share a display height");
            }
            if (part.id() >= nextId || box.sizeX() <= 0 || box.sizeY() <= 0 || box.sizeZ() <= 0) {
                throw new IllegalArgumentException("Invalid region bounds or sequence");
            }
            for (int prior = 0; prior < index; prior++) {
                RegionView other = regions.get(prior);
                if (part.id() == other.id() || box.intersects(other.bounds())) {
                    throw new IllegalArgumentException("Duplicate or overlapping regions");
                }
            }
            if (index != 0) { envelope = unionBox(envelope, box); }
            volume = Math.addExact(volume, Math.multiplyExact(box.area(), box.sizeY()));
        }
        if (envelope.sizeX() <= 0 || envelope.sizeY() <= 0 || envelope.sizeZ() <= 0) {
            throw new IllegalArgumentException("Region span overflow");
        }
        footprintArea = regions.size() == 1 ? envelope.area() : flat ? volume / envelope.sizeY()
                : projectedArea(regions.stream().map(RegionView::bounds).toList());
    }

    public DomainShape(List<RegionView> regions, int nextId) {
        this(regions, nextId, false);
    }

    public DomainShape(List<RegionView> regions, int nextId, boolean flat) {
        this(regions, nextId, flat, firstBounds(regions), 0, 0);
    }

    private static Cuboid firstBounds(List<RegionView> regions) {
        if (regions.isEmpty()) { throw new IllegalArgumentException("Empty shape"); }
        return regions.getFirst().bounds();
    }

    public static DomainShape of(Cuboid bounds) {
        return new DomainShape(List.of(new RegionView(1, "", bounds)), 2);
    }

    public static DomainShape flat(Cuboid bounds) {
        return new DomainShape(List.of(new RegionView(1, "", bounds)), 2, true);
    }

    public static DomainShape flat(int west, int north, int east, int south) {
        return flat(Cuboid.ofCorners(west, 0, north, east, 0, south));
    }

    public DomainShape asFlat(int bottom, int top) {
        if (flat && envelope.minY() == bottom && envelope.maxY() == top) { return this; }
        return new DomainShape(regions.stream().map(part -> new RegionView(part.id(), part.name(),
                part.bounds().withHeight(bottom, top))).toList(), nextId, true);
    }

    public DomainShape bounded(int bottom, int top) {
        return new DomainShape(regions.stream().map(part -> new RegionView(part.id(), part.name(),
                part.bounds().withHeight(bottom, top))).toList(), nextId);
    }

    private Cuboid align(Cuboid box) {
        return flat ? box.withHeight(envelope.minY(), envelope.maxY()) : box;
    }

    public boolean containsXZ(int east, int south) {
        if (!envelope.containsXZ(east, south)) { return false; }
        if (regions.size() == 1) { return true; }
        for (int index = 0; index < regions.size(); index++) {
            if (regions.get(index).bounds().containsXZ(east, south)) { return true; }
        }
        return false;
    }

    public OptionalLong protectedVolume() {
        return flat ? OptionalLong.empty() : OptionalLong.of(volume);
    }

    public static long projectedArea(List<Cuboid> boxes) {
        long[] edges = new long[boxes.size() * 2];
        int cursor = 0;
        for (Cuboid box : boxes) {
            edges[cursor++] = box.minX();
            edges[cursor++] = (long) box.maxX() + 1;
        }
        Arrays.sort(edges);
        var ordered = boxes.stream().sorted(Comparator.comparingInt(Cuboid::minZ)).toList();
        long area = 0;
        for (int index = 1; index < edges.length; index++) {
            long start = edges[index - 1];
            if (edges[index] == start) { continue; }
            long end = Long.MIN_VALUE;
            long length = 0;
            for (Cuboid box : ordered) {
                if (box.minX() > start || box.maxX() < start || box.maxZ() < end) { continue; }
                long next = (long) box.maxZ() + 1;
                length += next - Math.max(end, box.minZ());
                end = next;
            }
            area = Math.addExact(area, Math.multiplyExact(edges[index] - start, length));
        }
        return area;
    }

    private static Cuboid unionBox(Cuboid first, Cuboid second) {
        return new Cuboid(Math.min(first.minX(), second.minX()), Math.min(first.minY(), second.minY()),
                Math.min(first.minZ(), second.minZ()), Math.max(first.maxX(), second.maxX()),
                Math.max(first.maxY(), second.maxY()), Math.max(first.maxZ(), second.maxZ()));
    }

    public boolean contains(int east, int height, int south) {
        if (flat) { return containsXZ(east, south); }
        if (!envelope.contains(east, height, south)) { return false; }
        if (regions.size() == 1) { return true; }
        for (int index = 0; index < regions.size(); index++) {
            if (regions.get(index).bounds().contains(east, height, south)) { return true; }
        }
        return false;
    }

    public Optional<RegionView> at(int east, int height, int south) {
        return regions.stream().filter(region -> region.bounds().contains(east, flat ? envelope.minY() : height, south)).findFirst();
    }

    public boolean covers(Cuboid box) {
        box = align(box);
        if (!envelope.encloses(box)) { return false; }
        if (regions.size() == 1) { return true; }
        long covered = 0;
        for (RegionView part : regions) {
            Cuboid common = part.bounds().intersection(box);
            if (common != null) { covered += common.volume(); }
        }
        return covered > 0 && box.sizeY() <= Long.MAX_VALUE / box.area() && covered == box.volume();
    }

    public boolean covers(DomainShape other) {
        return (flat || !other.flat) && other.regions.stream().allMatch(part -> covers(part.bounds()));
    }

    public boolean strictlyCovers(DomainShape other) {
        return (flat ? !other.flat || footprintArea > other.footprintArea : volume > other.volume) && covers(other);
    }

    public boolean intersects(Cuboid box) {
        Cuboid query = align(box);
        return envelope.intersects(query) && regions.stream().anyMatch(part -> part.bounds().intersects(query));
    }

    public boolean intersects(DomainShape other) {
        if (other.flat && !flat) { return other.intersects(this); }
        return other.regions.stream().anyMatch(part -> intersects(part.bounds()));
    }

    public int horizontalGap(Cuboid box) {
        int best = Integer.MAX_VALUE;
        for (RegionView part : regions) { best = Math.min(best, part.bounds().horizontalGap(box)); }
        return best;
    }

    public Cuboid nearestHorizontal(double east, double south) {
        if (regions.size() == 1) { return envelope; }
        return regions.stream().map(RegionView::bounds).min(Comparator.comparingDouble(box ->
                distanceSquared(box, east, box.minY(), south))).orElseThrow();
    }

    public Cuboid nearest(double east, double height, double south) {
        if (flat) { return nearestHorizontal(east, south); }
        if (regions.size() == 1) { return envelope; }
        return regions.stream().map(RegionView::bounds).min(Comparator.comparingDouble(box ->
                distanceSquared(box, east, height, south))).orElseThrow();
    }

    public static double distanceSquared(Cuboid box, double east, double height, double south) {
        double dx = east - Math.clamp(east, box.minX(), box.maxX());
        double dy = height - Math.clamp(height, box.minY(), box.maxY());
        double dz = south - Math.clamp(south, box.minZ(), box.maxZ());
        return dx * dx + dy * dy + dz * dz;
    }

    public boolean connected() { return connected(0); }

    public boolean connected(int gap) {
        var reached = new ArrayList<RegionView>();
        var pending = new ArrayList<>(regions);
        reached.add(pending.removeFirst());
        for (int index = 0; index < reached.size(); index++) {
            Cuboid current = reached.get(index).bounds();
            for (int next = pending.size() - 1; next >= 0; next--) {
                Cuboid other = pending.get(next).bounds();
                long distance = separation(current.minX(), current.maxX(), other.minX(), other.maxX())
                        + separation(current.minY(), current.maxY(), other.minY(), other.maxY())
                        + separation(current.minZ(), current.maxZ(), other.minZ(), other.maxZ());
                if (distance <= 1L + gap) { reached.add(pending.remove(next)); }
            }
        }
        return pending.isEmpty();
    }

    private static long separation(int low, int high, int otherLow, int otherHigh) {
        return Math.max(0L, Math.max((long) low - otherHigh, (long) otherLow - high));
    }

    public RegionView region(int id) {
        return regions.stream().filter(part -> part.id() == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown region: " + id));
    }

    public DomainShape add(String name, Cuboid bounds) {
        var result = new ArrayList<>(regions);
        result.add(new RegionView(nextId, name, align(bounds)));
        return new DomainShape(result, Math.incrementExact(nextId), flat);
    }

    public DomainShape addUncovered(Cuboid bounds) {
        List<Cuboid> uncovered = uncovered(bounds);
        if (uncovered.isEmpty()) { return this; }
        var result = new ArrayList<>(regions);
        int sequence = nextId;
        for (Cuboid piece : uncovered) {
            result.add(new RegionView(sequence, "", piece));
            sequence = Math.incrementExact(sequence);
        }
        return new DomainShape(result, sequence, flat);
    }

    public List<Cuboid> uncovered(Cuboid bounds) {
        bounds = align(bounds);
        List<Cuboid> uncovered = List.of(bounds);
        for (RegionView part : regions) {
            if (!part.bounds().intersects(bounds)) { continue; }
            var remaining = new ArrayList<Cuboid>();
            for (Cuboid piece : uncovered) {
                remaining.addAll(difference(piece, part.bounds()));
                if (remaining.size() > MAX_REGIONS) { throw new IllegalArgumentException("Too many fragments"); }
            }
            if (remaining.isEmpty()) { return List.of(); }
            uncovered = remaining;
        }
        return List.copyOf(uncovered);
    }

    public DomainShape remove(int id) {
        var result = new ArrayList<>(regions);
        result.remove(region(id));
        if (result.isEmpty()) { throw new IllegalArgumentException("Cannot remove last region"); }
        return new DomainShape(result, nextId, flat);
    }

    public DomainShape resize(int id, Cuboid bounds) { return replace(id, region(id).name(), bounds); }
    public DomainShape rename(int id, String name) { return replace(id, name, region(id).bounds()); }

    private DomainShape replace(int id, String name, Cuboid box) {
        var result = new ArrayList<>(regions);
        result.set(result.indexOf(region(id)), new RegionView(id, name, align(box)));
        return new DomainShape(result, nextId, flat);
    }

    public DomainShape split(int id, Axis axis, int after) {
        if (flat && axis == Axis.Y) { throw new IllegalArgumentException("Cannot split a flat region vertically"); }
        Face upper = switch (axis) { case X -> Face.EAST; case Y -> Face.UP; case Z -> Face.SOUTH; };
        Face lower = switch (axis) { case X -> Face.WEST; case Y -> Face.DOWN; case Z -> Face.NORTH; };
        Cuboid box = region(id).bounds();
        if (after < box.coordinate(lower) || after >= box.coordinate(upper)) { throw new IllegalArgumentException("Invalid cut"); }
        return resize(id, box.withFace(upper, after)).add("", box.withFace(lower, after + 1));
    }

    public DomainShape merge(int target, int source) {
        Cuboid first = region(target).bounds();
        Cuboid second = region(source).bounds();
        Cuboid combined = unionBox(first, second);
        if (target == source || !coversPair(first, second, combined)) { throw new IllegalArgumentException("Not a cuboid"); }
        return remove(source).resize(target, combined);
    }

    private static boolean coversPair(Cuboid first, Cuboid second, Cuboid combined) {
        return combined.sizeY() <= Long.MAX_VALUE / combined.area() && first.volume() + second.volume() == combined.volume();
    }

    public DomainShape optimize() {
        for (RegionView first : regions) {
            for (RegionView second : regions) {
                if (first.id() < second.id() && first.name().isEmpty() && second.name().isEmpty()
                        && coversPair(first.bounds(), second.bounds(), unionBox(first.bounds(), second.bounds()))) {
                    return merge(first.id(), second.id()).optimize();
                }
            }
        }
        return this;
    }

    public DomainShape subtract(Cuboid cut) {
        cut = align(cut);
        var result = new ArrayList<RegionView>();
        int sequence = nextId;
        for (RegionView part : regions) {
            boolean original = true;
            for (Cuboid piece : difference(part.bounds(), cut)) {
                result.add(new RegionView(original ? part.id() : sequence, original ? part.name() : "", piece));
                if (!original) { sequence = Math.incrementExact(sequence); }
                original = false;
            }
        }
        if (result.isEmpty()) { throw new IllegalArgumentException("Cannot remove last region"); }
        return new DomainShape(result, sequence, flat);
    }

    private static List<Cuboid> difference(Cuboid rest, Cuboid cut) {
        Cuboid common = rest.intersection(cut);
        if (common == null) { return List.of(rest); }
        var result = new ArrayList<Cuboid>(6);
        for (Face face : Face.values()) {
            if (rest.coordinate(face) == common.coordinate(face)) { continue; }
            result.add(rest.withFace(face.opposite(), common.coordinate(face) + face.direction()));
            rest = rest.withFace(face, common.coordinate(face));
        }
        return result;
    }
}
