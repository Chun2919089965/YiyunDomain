package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DomainSpatial {
    record RegionMatch(DomainView domain, RegionView region) {}

    List<DomainView> intersecting(UUID world, Cuboid bounds);
    List<DomainView> intersecting(UUID world, DomainShape shape);
    List<DomainView> stackAt(UUID world, int east, int height, int south);
    Optional<DomainView> enclosing(UUID world, Cuboid bounds);
    boolean isWilderness(UUID world, int east, int height, int south);

    default Optional<DomainView> flatAt(UUID world, int east, int south) {
        return stackAt(world, east, 0, south).stream().filter(DomainView::isFlat).findFirst();
    }

    default Optional<RegionMatch> regionAt(UUID world, int east, int height, int south) {
        return stackAt(world, east, height, south).stream().findFirst().flatMap(domain ->
                domain.shape().at(east, height, south).map(region -> new RegionMatch(domain, region)));
    }

    default Optional<DomainView> enclosing(UUID world, DomainShape shape) {
        Cuboid first = shape.regions().getFirst().bounds();
        return stackAt(world, first.minX(), first.minY(), first.minZ()).stream()
                .filter(domain -> domain.shape().covers(shape)).findFirst();
    }

    default List<DomainView> containedIn(UUID world, DomainShape shape) {
        return intersecting(world, shape).stream().filter(domain -> shape.covers(domain.shape())).toList();
    }

    default List<DomainView> containedIn(UUID world, Cuboid bounds) {
        return intersecting(world, bounds).stream().filter(view -> (!view.isFlat() || bounds.minY() == Integer.MIN_VALUE
                && bounds.maxY() == Integer.MAX_VALUE) && bounds.encloses(view.bounds())).toList();
    }

    default List<DomainView> inChunk(UUID world, int chunkX, int chunkZ) {
        int east = Math.multiplyExact(chunkX, 16);
        int south = Math.multiplyExact(chunkZ, 16);
        return intersecting(world, new Cuboid(east, Integer.MIN_VALUE, south, east + 15, Integer.MAX_VALUE, south + 15));
    }

    default List<DomainView> nearby(UUID world, int east, int height, int south, int radius) {
        if (radius < 0) {
            throw new IllegalArgumentException("半径不能为负");
        }
        return intersecting(world, new Cuboid(Math.subtractExact(east, radius), (int) Math.max(Integer.MIN_VALUE, (long) height - radius),
                Math.subtractExact(south, radius), Math.addExact(east, radius), (int) Math.min(Integer.MAX_VALUE, (long) height + radius),
                Math.addExact(south, radius)));
    }

    default Optional<DomainView> nearest(UUID world, int east, int height, int south, int radius) {
        return nearby(world, east, height, south, radius).stream().min(java.util.Comparator.comparingDouble(view -> {
            Cuboid box = view.shape().nearest(east, height, south);
            double horizontal = (double) east - Math.clamp(east, box.minX(), box.maxX());
            double vertical = view.isFlat() ? 0 : (double) height - Math.clamp(height, box.minY(), box.maxY());
            double depth = (double) south - Math.clamp(south, box.minZ(), box.maxZ());
            return horizontal * horizontal + vertical * vertical + depth * depth;
        }));
    }
}
