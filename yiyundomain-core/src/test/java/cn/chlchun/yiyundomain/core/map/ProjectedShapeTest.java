package cn.chlchun.yiyundomain.core.map;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.map.MapGeometry;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ProjectedShapeTest {
    @Test void onlySharedVerticalWallsProjectAsDividers() {
        var lower = DomainShape.of(box(-8, 0, 0, -1, 4, 7)).add("east", box(0, 0, 0, 7, 4, 7));
        var geometry = new ProjectedShape(lower);
        assertEquals(12, geometry.wireframe().stream().filter(line -> !line.divider()).count());
        assertEquals(4, geometry.wireframe().stream().filter(MapGeometry.Line3D::divider).count());
        assertTrue(geometry.wireframe().stream().filter(MapGeometry.Line3D::divider).allMatch(line -> line.x1() == 0 && line.x2() == 0));
        var twoLevels = new ProjectedShape(lower.add("upper", box(-8, 9, 1, -1, 10, 8)).add("upper-east", box(0, 9, 1, 7, 10, 8)));
        assertEquals(List.of(List.of(new MapGeometry.Point(0, 0), new MapGeometry.Point(0, 9))), twoLevels.dividers());
        var stacked = new ProjectedShape(DomainShape.of(box(0, 0, 0, 7, 4, 7)).add("up", box(0, 5, 0, 7, 8, 7)));
        assertTrue(stacked.dividers().isEmpty());
        assertEquals(4, stacked.wireframe().stream().filter(MapGeometry.Line3D::divider).count());
    }

    @Test void courtyardIslandAndStackedFloors() {
        var shape = DomainShape.of(box(-5, 0, -5, 4, 3, 4)).subtract(box(-3, 0, -3, 2, 3, 2))
                .add("island", box(0, 1, 0, 0, 2, 0)).add("roof", box(-5, 4, -5, -4, 5, 4));
        var geometry = new ProjectedShape(shape);
        assertEquals(2, geometry.polygons().size());
        assertEquals(3, geometry.outlines().size());
        assertEquals(65, area(geometry.polygons()));
        assertEquals(65, area(geometry.rectangles()));
        assertEquals(64, area(geometry.slice(0)));
        assertEquals(20, area(geometry.slice(4)));
        assertEquals(0, area(geometry.slice(6)));
        assertTrue(geometry.outlines().stream().allMatch(ring -> ring.size() == 4));
        assertEquals(shape.volume(), geometry.extrusions().stream().mapToDouble(part ->
                area(List.of(part.polygon())) * (part.topExclusive() - part.bottom())).sum());
    }

    @Test void randomUnionsNeverFillGapsOrLoseABlock() {
        Random random = new Random(467);
        for (int trial = 0; trial < 120; trial++) {
            var shape = DomainShape.of(box(0, 0, 0, 0, 0, 0));
            for (int level = 1; level < 20; level++) {
                int east = random.nextInt(-10, 10);
                int south = random.nextInt(-10, 10);
                shape = shape.add("", box(east, level, south, east + random.nextInt(5), level, south + random.nextInt(5)));
            }
            var geometry = new ProjectedShape(shape);
            assertEquals(shape.footprintArea(), area(geometry.polygons()), shape.toString());
            assertEquals(shape.footprintArea(), area(geometry.rectangles()));
            assertTrue(geometry.cuboids().stream().anyMatch(box -> box.minX() <= geometry.labelPoint().east()
                    && geometry.labelPoint().east() < box.maxX() + 1L && box.minZ() <= geometry.labelPoint().south()
                    && geometry.labelPoint().south() < box.maxZ() + 1L));
        }
    }

    private static double area(List<MapGeometry.Polygon> polygons) {
        return polygons.stream().mapToDouble(part -> ring(part.outer()) - part.holes().stream().mapToDouble(ProjectedShapeTest::ring).sum()).sum();
    }
    private static double ring(List<MapGeometry.Point> points) {
        double sum = 0;
        for (int index = 0; index < points.size(); index++) {
            var first = points.get(index);
            var second = points.get((index + 1) % points.size());
            sum += first.east() * second.south() - second.east() * first.south();
        }
        return Math.abs(sum / 2);
    }
}
