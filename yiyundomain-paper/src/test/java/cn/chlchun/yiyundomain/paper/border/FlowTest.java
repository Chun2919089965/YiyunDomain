/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.paper.border.GroundPath.Run;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Color;
import org.junit.jupiter.api.Test;

class FlowTest {

    private static final BorderLines.Edge NORTH = new BorderLines.Edge(true, 0, 0, 32, 1);
    private static final BorderLines.Edge SOUTH = new BorderLines.Edge(true, 32, 0, 32, -1);

    @Test
    void balancedPassesTheSameLengthAtTheSameSpeedWithFewerSends() {
        var defaults = new BorderConfig.Particles(true, 1.4, new BorderConfig.Near(24, 0.8, 2.7), new BorderConfig.Far(1.6, 5.4));
        for (BorderLines.Edge edge : List.of(NORTH.part(-96, 96), SOUTH.part(-96, 96))) {
            List<Run> runs = List.of(new Run(-96, 96, 64));
            var original = Flow.hops(edge, runs, 0, 0, defaults);
            var balanced = Flow.hops(edge, runs, 0, 0, BorderConfig.style(BorderConfig.Profile.BALANCED, defaults));
            assertEquals(192, balanced.stream().mapToDouble(Flow.Hop::length).sum(), 1e-6);
            assertTrue(balanced.stream().allMatch(hop -> Math.abs(hop.speed() - Flow.SPEED) < 1e-8 && hop.step() == Flow.GAP * hop.every()));
            assertTrue(traffic(balanced) < traffic(original));
        }
    }

    private static int traffic(List<Flow.Hop> hops) {
        int[] count = {0};
        for (Flow.Hop hop : hops) {
            hop.fill(0, (_, _, _, _, _) -> count[0]++);
            for (int tick = 0; tick < 600; tick += 2) {
                count[0] += sent(hop, tick);
            }
        }
        return count[0];
    }

    @Test
    void everyHopContinuesWhereTheLastOneEnded() {
        for (BorderLines.Edge edge : List.of(NORTH, SOUTH)) {
            List<Flow.Hop> hops = Flow.hops(edge, List.of(new Run(0, 10, 64), new Run(10, 32, 66)), 16, 16);
            for (int i = 1; i < hops.size(); i++) {
                Flow.Hop last = hops.get(i - 1);
                assertEquals(last.toX(), hops.get(i).x(), 1e-6);
                assertEquals(last.toY(), hops.get(i).y(), 1e-6);
            }
            assertEquals(34, hops.stream().mapToDouble(Flow.Hop::length).sum(), 1e-6, "32 格加一个 2 格高的台阶");
            assertEquals(edge == NORTH ? 0 : 32, hops.getFirst().x());
        }
    }

    @Test
    void theFlowStopsAtACliff() {
        List<Flow.Hop> hops = Flow.hops(NORTH, List.of(new Run(0, 10, 64), new Run(10, 32, 90)), 16, 16);
        assertTrue(hops.stream().allMatch(hop -> hop.y() == hop.toY()));
    }

    private static int sent(Flow.Hop hop, long tick) {
        int[] count = {0};
        hop.due(tick, 2, (_, _, _, _, _) -> count[0]++);
        return count[0];
    }

    /// 每段每秒不到 2 颗，并且各段的时刻错开：一次刷新最多发送三分之一多一点。
    @Test
    void sparksAreSpreadOverTime() {
        List<Flow.Hop> hops = Flow.hops(NORTH, List.of(new Run(0, 32, 64)), 16, 16);
        int total = 0;
        int most = 0;
        for (int tick = 0; tick < 200; tick += 2) {
            int now = tick;
            int sent = hops.stream().mapToInt(hop -> sent(hop, now)).sum();
            total += sent;
            most = Math.max(most, sent);
        }
        assertEquals(hops.size() * 200 * Flow.SPEED / Flow.GAP, total, hops.size());
        assertTrue(most <= hops.size() / 2, most + " / " + hops.size());
    }

    @Test
    void theWaveSpreadsFromTheCrossingPoint() {
        List<Flow.Spark> wave = Flow.wave(NORTH, List.of(new Run(0, 32, 64)), 16, Flow.WAVE_REACH);
        assertTrue(wave.stream().allMatch(spark -> Math.abs(spark.x() - 16) <= Flow.WAVE_REACH));
        assertTrue(wave.stream().allMatch(spark -> Math.abs(spark.toX() - 16) > Math.abs(spark.x() - 16)), "向外");
        assertTrue(wave.stream().filter(spark -> Math.abs(spark.x() - 16) < 1).allMatch(spark -> spark.delay() <= 1));
        assertTrue(wave.stream().filter(spark -> Math.abs(spark.x() - 16) > 12).allMatch(spark -> spark.delay() >= 14));
        assertTrue(wave.stream().allMatch(spark -> spark.toY() > spark.y()), "一边走一边升起来");
    }

    private static final Cuboid TOWN = new Cuboid(0, 0, 0, 31, 200, 31);

    /// 从北边穿过，地面在 64。
    private static List<Flow.Spark> cross(double feet) {
        return Flow.cross(TOWN, new Crossing(Face.NORTH, 16, feet, 0), NORTH, List.of(new Run(0, 32, 64)), 64, (_, _, y, _) -> y > 64);
    }

    private static List<Flow.Spark> onTheGround(List<Flow.Spark> sparks) {
        return sparks.stream().filter(spark -> spark.y() < 65 && Math.abs(spark.x() - 16) > 7.5).toList();
    }

    private static double reach(List<Flow.Spark> sparks, double centre) {
        return sparks.stream().filter(spark -> Math.abs(spark.x() - 16) < 0.5).mapToDouble(spark -> Math.abs(spark.y() - centre)).max().orElse(0);
    }

    /// 贴着地面：小圈加地面上的两排；离地越高圈越大、地面上的越晚越淡；再高就只有圈。
    @Test
    void theEffectFollowsTheHeightOfTheCrossing() {
        List<Flow.Spark> walking = cross(64);
        List<Flow.Spark> jumping = cross(67);
        List<Flow.Spark> flying = cross(90);
        assertTrue(walking.stream().allMatch(spark -> spark.y() > 64 && spark.z() == 0), "不画进地里");
        assertFalse(onTheGround(walking).isEmpty());
        assertFalse(onTheGround(jumping).isEmpty());
        assertTrue(flying.stream().allMatch(spark -> Math.abs(spark.y() - 91) <= Flow.RIPPLE_REACH), "高处看不到地面，不画");
        assertTrue(reach(walking, 65) < reach(flying, 91));
        assertTrue(onTheGround(jumping).stream().mapToInt(Flow.Spark::delay).min().orElseThrow()
                > onTheGround(walking).stream().mapToInt(Flow.Spark::delay).min().orElseThrow());
        assertTrue(onTheGround(jumping).stream().mapToDouble(Flow.Spark::light).max().orElseThrow()
                < onTheGround(walking).stream().mapToDouble(Flow.Spark::light).max().orElseThrow());
        for (List<Flow.Spark> sparks : List.of(walking, jumping, flying)) {
            assertTrue(sparks.size() > 100 && sparks.size() < 230, "" + sparks.size());
        }
    }

    /// 屋顶上的线在头顶，站在屋里看不到。
    @Test
    void linesOverheadAreOutOfSight() {
        assertFalse(Flow.isAway(64, 65));
        assertTrue(Flow.isAway(64, 68));
        assertFalse(Flow.isAway(68, 64));
        assertTrue(Flow.isAway(69, 64));
    }

    /// 竖着的波纹在穿过的那个面上，不超出领地的上下左右。
    @Test
    void theSidewaysRippleStaysOnItsFace() {
        Cuboid low = new Cuboid(0, 64, 0, 31, 67, 31);
        List<Flow.Spark> ripple = Flow.ripple(low, new Crossing(Face.EAST, 32, 64.5, 30), Flow.RIPPLE_REACH, (_, _, _, _) -> true);
        assertFalse(ripple.isEmpty());
        assertTrue(ripple.stream().allMatch(spark -> spark.x() == 32 && spark.toX() == 32 && spark.y() >= 64 && spark.toY() <= 68
                && spark.z() <= 32 && spark.toZ() <= 32));
    }

    /// 从顶面掉进来：水波一圈圈散开，不画到领地外面。
    @Test
    void theRippleStaysInsideTheDomain() {
        Cuboid bounds = new Cuboid(0, 64, 0, 7, 67, 31);
        List<Flow.Spark> ripple = Flow.ripple(bounds, new Crossing(Face.UP, 4, 68, 16), Flow.RIPPLE_REACH, (_, _, _, _) -> true);
        assertTrue(ripple.size() > 40 && ripple.size() < 200, "" + ripple.size());
        assertTrue(ripple.stream().allMatch(spark -> spark.y() == 68 && spark.toX() >= 0 && spark.toX() <= 8 && spark.x() >= 0 && spark.x() <= 8));
        assertTrue(ripple.stream().filter(spark -> Math.hypot(spark.x() - 4, spark.z() - 16) > 5)
                .allMatch(spark -> spark.delay() > ripple.getFirst().delay()));
    }

    /// 地再大，一圈也不超过固定的数量和时间。
    @Test
    void theLapIsBounded() {
        for (int size : new int[] {8, 64, 256}) {
            List<BorderLines.Edge> edges = BorderLines.edges(new Cuboid(0, 0, 0, size - 1, 100, size - 1));
            List<Flow.Spark> lap = Flow.lap(edges, edges.stream().map(edge -> List.of(new Run(edge.from(), edge.to(), 64))).toList());
            assertTrue(lap.size() <= 210, size + ": " + lap.size());
            assertTrue(lap.stream().allMatch(spark -> spark.delay() <= 71));
            assertEquals(0, lap.getFirst().delay());
        }
    }

    /// 同一颗光点在前后两段的编号相同，颜色才不会跳。
    @Test
    void aSparkKeepsItsNumberFromHopToHop() {
        List<Flow.Hop> hops = Flow.hops(NORTH, List.of(new Run(0, 32, 64)), 16, 16);
        Flow.Hop first = hops.get(2);
        Flow.Hop second = hops.get(3);
        List<Long> started = new ArrayList<>();
        List<Long> continued = new ArrayList<>();
        for (long tick = 0; tick < 400; tick += 2) {
            first.due(tick, 2, (number, _, _, _, _) -> started.add(number));
            second.due(tick, 2, (number, _, _, _, _) -> continued.add(number));
        }
        assertTrue(started.size() > 20);
        assertTrue(started.subList(5, 20).stream().allMatch(continued::contains), started + " " + continued);
    }

    /// 刚出现时马上铺满，之后接着流，不会多出来一颗，也不会缺一颗。
    @Test
    void theLineIsFilledAtOnce() {
        for (Flow.Hop hop : Flow.hops(NORTH, List.of(new Run(0, 32, 64)), 16, 60)) {
            List<Double> at = new ArrayList<>();
            hop.fill(100, (_, x, _, _, ticks) -> {
                at.add(x);
                assertEquals((hop.toX() - x) / Flow.SPEED, ticks, 1);
            });
            double gap = Flow.GAP * hop.every();
            assertEquals(hop.length() / gap, at.size(), 1);
            assertTrue(at.stream().allMatch(x -> x >= hop.x() && x < hop.toX()));
        }
    }

    /// 远处一颗点走得更远、间隔更大：同样长的边界，发送的数量只有四分之一。
    @Test
    void distantBordersNeedFewSparks() {
        List<Run> flat = List.of(new Run(0, 32, 64));
        double near = Flow.hops(NORTH, flat, 16, 2).stream().mapToDouble(Flow.Hop::rate).sum();
        double far = Flow.hops(NORTH, flat, 16, 60).stream().mapToDouble(Flow.Hop::rate).sum();
        assertTrue(far <= near / 3.5, far + " / " + near);
    }

    @Test
    void theHeadIsBrightAndSharedBordersAlternate() {
        List<Paint> shared = List.of(Paint.OWN, Paint.OTHER);
        assertEquals(Paint.shade(List.of(Paint.OWN), 7), Paint.shade(shared, 7));
        assertEquals(Paint.shade(List.of(Paint.OTHER), 15), Paint.shade(shared, 15));
        assertEquals(Paint.shade(shared, 7), Paint.shade(shared, 23));
        assertEquals(Paint.shade(shared, -1), Paint.shade(shared, 15), "编号是负数时一样");
        assertTrue(Paint.shade(shared, 7).getRed() > Paint.shade(shared, 0).getRed());
    }

    /// 尾巴是另一种颜色，不是掺了黑色的同一种：每一颗都够亮。
    @Test
    void noSparkIsDark() {
        for (Paint paint : Paint.values()) {
            for (int i = 0; i < Flow.COMET; i++) {
                Color color = Paint.shade(List.of(paint), i);
                assertTrue(Math.max(color.getRed(), Math.max(color.getGreen(), color.getBlue())) >= 210, paint + " " + i + " " + color);
            }
            assertEquals(Paint.shade(List.of(paint), 0), paint.shade(0));
            assertEquals(Paint.shade(List.of(paint), Flow.COMET - 1), paint.shade(1));
        }
    }
}
