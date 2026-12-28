package cn.chlchun.yiyundomain.paper.extension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.DomainVisuals.Point;
import cn.chlchun.yiyundomain.api.DomainVisuals.Shape;
import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.nms.Overlay;
import java.util.List;
import org.junit.jupiter.api.Test;

class VisualGeometryTest {
    @Test
    void segmentsAreIndependentOfLineLengthAndBoundedPerVisual() {
        var start = new Point(0, 64, 0);
        var end = new Point(300, 64, 400);
        var path = new Shape.Path(List.of(start, end, new Point(0, 64, 400)), true, 0xFF0000);
        var shape = VisualGeometry.compile(List.of(path));
        assertEquals(3, shape.fixed().size());
        assertEquals(500, ((Overlay.Segment) shape.fixed().getFirst()).length());
        assertTrue(shape.personalized().isEmpty());
        var circle = new Shape.Circle(start, Axis.Y, 5, 12, 0xFF0000);
        var ring = VisualGeometry.compile(List.of(circle));
        assertEquals(12, ring.fixed().size());
        for (var element : ring.fixed()) {
            var segment = (Overlay.Segment) element;
            assertEquals(0, segment.deltaY());
            assertEquals(5, Math.hypot(segment.east(), segment.south()), 1e-9);
        }
        var sphere = new Shape.Sphere(start, 5, 128, 0xFFFFFF);
        assertEquals(384, VisualGeometry.compile(List.of(sphere)).fixed().size());
        assertThrows(IllegalArgumentException.class, () -> VisualGeometry.compile(List.of(sphere, sphere)));
        assertThrows(IllegalArgumentException.class, () -> new Shape.Circle(start, Axis.X, Double.NaN, 12, 0));
        assertThrows(IllegalArgumentException.class, () -> new Shape.Line(start, start, 0));
    }
}
