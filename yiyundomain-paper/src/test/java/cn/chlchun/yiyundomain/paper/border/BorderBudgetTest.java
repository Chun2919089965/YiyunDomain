package cn.chlchun.yiyundomain.paper.border;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class BorderBudgetTest {
    private final BorderBudget.Global shared = new BorderBudget.Global();
    private final BorderBudget budget = new BorderBudget();

    @Test
    void everyFallbackPointIsScheduledExactlyOncePerCycleIncludingSmallOutlines() {
        for (int count : List.of(0, 1, 4, 9, 10, 11, 299, 300, 2000)) {
            int scheduled = 0;
            for (int phase = 0; phase < ParticleOverlay.PHASES; phase++) {
                int size = ParticleOverlay.frameSize(count, phase);
                assertTrue(size >= 0 && size <= Math.ceilDiv(count, ParticleOverlay.PHASES));
                scheduled += size;
            }
            assertEquals(count, scheduled);
        }
    }

    @Test
    void decorativeFlowCannotSpendTheNextFallbackFrames() {
        var limits = new BorderConfig.Network(new BorderConfig.PerPlayer(true, 330, 96), new BorderConfig.Global(false, 1));
        for (int frame = 0; frame < 10; frame++) {
            budget.begin(limits, shared, frame * 100_000_000L);
            for (int index = 0; index < 30; index++) {
                assertTrue(budget.take());
                budget.fallback++;
            }
            budget.preserveOutline();
            for (int index = 0; index < 90; index++) {
                budget.take();
            }
            assertEquals(33, budget.sent);
            budget.finish();
        }
    }

    @Test
    void personalLimitsApplyToEveryRefreshAndNeverCarryDebt() {
        var limits = new BorderConfig.Network(new BorderConfig.PerPlayer(true, 5, 3), new BorderConfig.Global(false, 1));
        for (int refresh = 0; refresh < 4; refresh++) {
            budget.begin(limits, shared, refresh * 400_000_000L);
            for (int attempt = 0; attempt < 20; attempt++) {
                budget.take();
            }
            budget.finish();
            assertEquals(List.of(3, 2, 0, 3).get(refresh), budget.sent);
            assertEquals(20, budget.sent + budget.dropped);
        }
    }

    @Test
    void globalReservationsAreSharedAndReturnedOnlyToTheSameWindow() {
        var limits = new BorderConfig.Network(new BorderConfig.PerPlayer(false, 1, 1), new BorderConfig.Global(true, 3));
        BorderBudget other = new BorderBudget();
        budget.begin(limits, shared, 0);
        assertTrue(budget.take());
        budget.finish();
        other.begin(limits, shared, 100);
        assertTrue(other.take());
        assertTrue(other.take());
        assertFalse(other.take());
        other.finish();
        budget.begin(limits, shared, 1_000_000_000L);
        assertTrue(budget.take());
        other.begin(limits, shared, 2_000_000_000L);
        assertTrue(other.take());
        budget.finish();
        assertTrue(other.take());
        assertTrue(other.take());
        assertFalse(other.take());
        other.finish();
    }

    @Test
    void fallbackSamplesAcrossAllEdgesEvenWhenThereAreMoreEdgesThanPoints() {
        List<Overlay.Element> boxes = new ArrayList<>();
        for (int index = -20; index < 20; index++) {
            boxes.add(new Overlay.Box(index, 60, 0, 1, 0.1, 0.1, Material.STONE, 0xFFFFFF));
        }
        boxes.add(new Overlay.Box(0, 60, 0, 10, 10, 0.1, Material.STONE, 0xFFFFFF));
        var samples = ParticleOverlay.sample(boxes, new Location(null, 0, 60, 0), new BorderConfig.FallbackParticles(32, 4));
        assertEquals(List.of(-15.0, -5.0, 5.0, 15.0), samples.stream().map(ParticleOverlay.Point::east).toList());
    }

    @Test
    void renderingCountersSeparateParticlesAndEntityPackets() {
        BorderStats stats = new BorderStats();
        budget.sent = 18;
        budget.fallback = 6;
        budget.dropped = 2;
        stats.frame(budget, 27_300);
        stats.sent(12, 3, 1, 28, 1);
        var report = stats.report();
        assertEquals(18, report.particles());
        assertEquals(6, report.fallback());
        assertEquals(2, report.dropped());
        assertEquals(28, report.packets());
        assertEquals(1, report.bundles());
        assertEquals(27, report.meanMicros());
        assertEquals(32, report.p99Micros());
        assertTrue(report.particleRate() > 0);
        assertTrue(report.packetRate() > 0);
        assertEquals(0, stats.report().particleRate());
        assertEquals(0, stats.report().packetRate());
    }
}
