package cn.chlchun.yiyundomain.core.geometry;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShapeBoundaryTest {
    private static final Cuboid FIRST = new Cuboid(-8, 0, 0, -1, 7, 7);

    @Test
    void joinedBoxesHaveTwelveOuterRidgesAndOneSharedFrame() {
        for (var next : List.of(new Cuboid(0, 0, 0, 7, 7, 7), new Cuboid(-8, 8, 0, -1, 15, 7))) {
            var shape = ShapeBoundary.of(List.of(FIRST, next));
            assertEquals(shape, ShapeBoundary.of(List.of(next, FIRST)));
            assertEquals(12, shape.ridges().stream().filter(line -> !line.divider()).count());
            assertEquals(4, shape.ridges().stream().filter(ShapeBoundary.Ridge::divider).count());
            assertEquals(4, shape.walls().stream().filter(wall -> !wall.divider()).count());
            assertEquals(next.minY() == 0 ? 1 : 0, shape.walls().stream().filter(ShapeBoundary.Wall::divider).count());
        }
    }

    @Test
    void offsetWingOnlySharesTheIntersectionAtMatchingHeights() {
        var shape = ShapeBoundary.of(List.of(FIRST, new Cuboid(0, 3, 2, 9, 10, 5)));
        var shared = shape.walls().stream().filter(ShapeBoundary.Wall::divider).toList();
        assertEquals(List.of(new ShapeBoundary.Wall(false, 0, 2, 6, 3, 8, 0)), shared);
        assertTrue(shared.getFirst().contains(3));
        assertFalse(shared.getFirst().contains(8));
        assertTrue(shape.walls().contains(new ShapeBoundary.Wall(false, 0, 2, 6, 0, 3, -1)));
        assertTrue(shape.walls().contains(new ShapeBoundary.Wall(false, 0, 2, 6, 8, 11, 1)));
    }

    @Test
    void touchingOnlyAtCornersOrEdgesDoesNotMakeADivider() {
        for (var next : List.of(new Cuboid(0, 0, 8, 2, 4, 15), new Cuboid(0, 8, 8, 3, 17, 12),
                new Cuboid(29000000, -64, 8, 29000003, 319, 12))) {
            var shape = ShapeBoundary.of(List.of(FIRST, next));
            assertFalse(shape.ridges().stream().anyMatch(ShapeBoundary.Ridge::divider));
            assertFalse(shape.walls().stream().anyMatch(ShapeBoundary.Wall::divider));
        }
    }

    @Test
    void courtyardAndCrossroadsKeepDistinctEdges() {
        var ring = ShapeBoundary.of(List.of(new Cuboid(0, 0, 0, 7, 7, 1), new Cuboid(0, 0, 6, 7, 7, 7),
                new Cuboid(0, 0, 2, 1, 7, 5), new Cuboid(6, 0, 2, 7, 7, 5)));
        assertEquals(8, ring.walls().stream().filter(wall -> !wall.divider()).count());
        assertEquals(24, ring.ridges().stream().filter(line -> !line.divider()).count());
        var grid = ShapeBoundary.of(List.of(FIRST, new Cuboid(0, 0, 0, 7, 7, 7),
                new Cuboid(-8, 0, 8, -1, 7, 15), new Cuboid(0, 0, 8, 7, 7, 15)));
        assertEquals(12, grid.ridges().stream().filter(line -> !line.divider()).count());
        assertEquals(1, grid.ridges().stream().filter(line -> line.axis() == Axis.Y && line.plane() == 0 && line.level() == 8).count());
        assertEquals(2, grid.walls().stream().filter(ShapeBoundary.Wall::divider).count());
    }
}
