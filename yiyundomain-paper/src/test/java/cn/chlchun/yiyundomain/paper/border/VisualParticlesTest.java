package cn.chlchun.yiyundomain.paper.border;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.List;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

class VisualParticlesTest {
    @Test
    void diagonalIsClippedToViewerAndRespectsParticleCap() {
        var eye = new Location(null, 0, 64, 0);
        var config = new BorderConfig.FallbackParticles(10, 8);
        var diagonal = new Overlay.Segment(-30, 64, -40, 60, 0, 80, 100, 0xFF0000);
        var points = ParticleOverlay.sample(List.of(diagonal), eye, config);
        assertEquals(8, points.size());
        for (var point : points) {
            assertTrue(Math.hypot(point.east(), point.south()) <= 10);
            assertEquals(point.east() * 4, point.south() * 3, 1e-8);
        }
        eye.setY(100);
        assertTrue(ParticleOverlay.sample(List.of(diagonal), eye, config).isEmpty());
    }
}
