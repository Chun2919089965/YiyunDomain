/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.border.GroundPath.Run;
import java.util.List;
import java.util.Random;
import java.util.function.IntFunction;
import java.util.function.IntToDoubleFunction;
import org.junit.jupiter.api.Test;

class GroundPathTest {

    private static final BorderLines.Edge EDGE = new BorderLines.Edge(true, 0, 0, 16, 1);

    @Test
    void localInvalidationIncludesBothDirectionsAndPreservesDistantSegments() {
        for (boolean alongX : List.of(false, true)) {
            for (int inside : List.of(-1, 1)) {
                int[] height = {64};
                int[] reads = {0};
                GroundPath path = new GroundPath((east, south) -> {
                    reads[0]++;
                    return (alongX ? east : south) == -17 ? height[0] : 64;
                }, 64);
                var edge = new BorderLines.Edge(alongX, inside > 0 ? 0 : 1, -128, 128, inside);
                path.along(edge);
                int before = reads[0];
                height[0] = 65;
                path.invalidate(alongX ? -17 : 0, alongX ? 0 : -17);
                assertEquals(65, path.height(edge, -17));
                path.along(edge);
                assertEquals(GroundPath.PIECE, reads[0] - before);
            }
        }
    }

    private static GroundPath path(IntToDoubleFunction heights) {
        return new GroundPath((x, _) -> heights.applyAsDouble(x), 64);
    }

    @Test
    void equalHeightsBecomeOneRun() {
        List<Run> runs = path(x -> x < 3 ? 64 : 65).along(EDGE);
        assertEquals(List.of(new Run(0, 3, 64), new Run(3, 16, 65)), runs);
        assertTrue(GroundPath.isJoined(runs.get(0), runs.get(1)));
        assertFalse(GroundPath.isJoined(new Run(0, 3, 64), new Run(3, 5, 80)), "悬崖");
    }

    /// 找不到地面的地方接着前面的高度，线不断开。
    @Test
    void unknownGroundIsBridged() {
        assertEquals(List.of(new Run(0, 9, 64), new Run(9, 16, 70)), path(x -> x == 5 || x == 6 ? Double.NaN : x < 9 ? 64 : 70).along(EDGE));
        assertEquals(List.of(new Run(-40, 40, 64)), path(_ -> Double.NaN).along(EDGE.part(-40, 40)), "虚空");
        assertEquals(List.of(new Run(-40, 40, 70)), path(x -> x == 0 ? 70 : Double.NaN).along(EDGE.part(-40, 40)));
    }

    /// 同一个地方的线总是一样的：画的是整条边，还是走近之后只画其中一段，都不影响。
    @Test
    void theShapeDoesNotDependOnWhichPartIsDrawn() {
        Random random = new Random(7);
        for (int round = 0; round < 50; round++) {
            double[] heights = random.doubles(200, 60, 60 + 1 + random.nextInt(12)).map(Math::rint).toArray();
            GroundPath path = path(x -> heights[Math.floorMod(x, 200)]);
            BorderLines.Edge whole = EDGE.part(-70, 90);
            int from = -70 + random.nextInt(100);
            int to = from + 1 + random.nextInt(50);
            for (int at = from; at < to; at++) {
                assertEquals(height(path.along(whole), at), height(path.along(whole.part(from, to)), at));
                assertEquals(height(path.along(whole), at), path.height(whole, at));
            }
        }
    }

    private static double height(List<Run> runs, int at) {
        return runs.stream().filter(run -> run.from() <= at && at < run.to()).findFirst().orElseThrow().height();
    }

    /// 起伏再多也每一格都贴着真实的地面，不悬空也不埋进地里。
    @Test
    void everyBlockIsFollowedExactly() {
        IntToDoubleFunction slope = x -> 64 + x;
        List<Run> runs = path(slope).along(EDGE.part(0, 64));
        assertEquals(64, runs.size());
        Random random = new Random(3);
        // 隔一格才变一次，没有两格宽以内的柱子。
        double[] heights = new double[64];
        for (int x = 0; x < 64; x++) {
            heights[x] = x % 3 == 0 ? 60 + random.nextInt(20) : heights[x - 1];
        }
        GroundPath path = path(x -> heights[Math.floorMod(x, 64)]);
        for (int x = 0; x < 64; x++) {
            assertEquals(heights[x], path.height(EDGE.part(0, 64), x), "第 " + x + " 格");
        }
    }

    /// 边界穿过一棵树：线不跳到树顶上去，树在两段交界的地方也一样。
    @Test
    void postsAndTrunksAreIgnored() {
        for (int at : new int[] {3, 15, 16, 31}) {
            assertEquals(List.of(new Run(0, 48, 64)), path(x -> x == at ? 72 : 64).along(EDGE.part(0, 48)), "树在 " + at);
            assertEquals(List.of(new Run(0, 48, 64)), path(x -> x == at || x == at + 1 ? 72 : 64).along(EDGE.part(0, 48)), "两格宽的树在 " + at);
        }
        assertEquals(List.of(new Run(0, 1, 64), new Run(1, 16, 72)), path(x -> x < 1 ? 64 : 72).along(EDGE), "这是悬崖");
    }

    /// 只看领地自己这一侧：取了另一侧的高度，自己这一侧就会悬空。
    @Test
    void theOwnSideIsFollowed() {
        GroundPath slope = new GroundPath((_, z) -> z < 10 ? 64 : 65, 64);
        assertEquals(List.of(new Run(0, 16, 65)), slope.along(new BorderLines.Edge(true, 10, 0, 16, 1)));
        assertEquals(List.of(new Run(0, 16, 64)), slope.along(new BorderLines.Edge(true, 10, 0, 16, -1)));
    }

    /// 没有加载的地方空着，加载之后补上，不会记住空着的样子。
    @Test
    void unloadedGroundIsLeftOutUntilItIsKnown() {
        boolean[] loaded = {false};
        GroundPath path = path(x -> x >= 16 && x < 32 && !loaded[0] ? GroundPath.UNKNOWN : x < 24 ? 64 : 66);
        List<Run> runs = path.along(EDGE.part(0, 48));
        assertEquals(List.of(new Run(0, 16, 64), new Run(32, 48, 66)), runs);
        assertFalse(GroundPath.isJoined(runs.get(0), runs.get(1)), "中间空着，光点不能飞过去");
        assertTrue(Double.isNaN(path.height(EDGE.part(0, 48), 20)));
        assertEquals(List.of(), path(_ -> GroundPath.UNKNOWN).along(EDGE));
        loaded[0] = true;
        assertEquals(List.of(new Run(0, 24, 64), new Run(24, 48, 66)), path.along(EDGE.part(0, 48)));
    }

    /// @param below 每一格底下的几层
    private static GroundPath layered(IntToDoubleFunction top, IntFunction<List<Double>> below) {
        return new GroundPath(new GroundPath.Ground() {
            @Override
            public double at(int x, int z) {
                return top.applyAsDouble(x);
            }

            @Override
            public List<Double> below(int x, int z) {
                return below.apply(x);
            }
        }, 64);
    }

    /// 屋檐、桥、伸出来的平台底下是空的，两边的地面连得上，线从底下走，不挂在半空。
    @Test
    void theGroundUnderAnOverhangIsFollowed() {
        for (int width : new int[] {3, 10, 30}) {
            for (int from : new int[] {1, 10, 15, 16}) {
                GroundPath bridge = layered(x -> x >= from && x < from + width ? 72 : 64, _ -> List.of(64.0));
                assertEquals(List.of(new Run(-16, 64, 64)), bridge.along(EDGE.part(-16, 64)), width + " 格宽，从 " + from);
            }
        }
        // 悬崖上伸出来的一块：走到崖壁才上去。
        GroundPath ledge = layered(x -> x < 5 ? 64 : 80, x -> x < 9 ? List.of(64.0) : List.of());
        assertEquals(List.of(new Run(0, 9, 64), new Run(9, 16, 80)), ledge.along(EDGE));
    }

    /// 桥顺着边界走，两头搭在崖上：桥面和两边接得上，走在桥上。
    @Test
    void aBridgeAlongTheBorderIsFollowed() {
        GroundPath bridge = layered(_ -> 80, x -> x >= 4 && x < 20 ? List.of(64.0) : List.of());
        assertEquals(List.of(new Run(0, 32, 80)), bridge.along(EDGE.part(0, 32)));
        GroundPath stepped = layered(x -> x < 26 ? 80 : 60, x -> x >= 4 && x < 20 ? List.of(64.0) : List.of());
        assertEquals(List.of(new Run(0, 26, 80), new Run(26, 32, 60)), stepped.along(EDGE.part(0, 32)));
    }

    /// 房子的墙一直到地面，照实际情况走屋顶，不钻到屋里去。
    @Test
    void aHouseIsFollowedOverItsRoof() {
        GroundPath house = layered(x -> x >= 4 && x < 14 ? 72 : 64, x -> x > 4 && x < 13 ? List.of(65.0) : List.of());
        assertEquals(List.of(new Run(0, 4, 64), new Run(4, 14, 72), new Run(14, 16, 64)), house.along(EDGE));
        // 屋檐伸出墙外两格：贴着墙上去，不从屋檐边上吊下来。
        GroundPath eaves = layered(x -> x >= 4 && x < 14 ? 72 : 64, x -> x == 4 || x == 5 || x == 12 || x == 13 ? List.of(64.0)
                : x > 6 && x < 11 ? List.of(65.0) : List.of());
        assertEquals(List.of(new Run(0, 6, 64), new Run(6, 12, 72), new Run(12, 16, 64)), eaves.along(EDGE));
    }

    /// 地底下的矿洞不是地面，旁边有悬崖也不下去。
    @Test
    void cavesAreIgnored() {
        GroundPath cave = layered(x -> x < 8 ? 64 : 70, _ -> List.of(30.0));
        assertEquals(List.of(new Run(0, 8, 64), new Run(8, 16, 70)), cave.along(EDGE));
    }
}
