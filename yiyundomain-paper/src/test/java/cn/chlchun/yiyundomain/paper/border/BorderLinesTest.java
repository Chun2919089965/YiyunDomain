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
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.paper.border.BorderLines.Edge;
import java.util.List;
import org.junit.jupiter.api.Test;

class BorderLinesTest {

    /// 方块坐标 0 到 31，边界在 0 和 32。
    private static final Cuboid BOX = new Cuboid(0, 0, 0, 31, 100, 31);

    private static List<Edge> near(double x, double z) {
        return BorderLines.near(BorderLines.edges(BOX), x, z, 10, 8);
    }

    @Test
    void crossingTheWidthThresholdBackAndForthDoesNotPulse() {
        double distance = Outline.stableDistance(null, 23);
        for (double sample : List.of(26.0, 21.0, 28.0)) {
            distance = Outline.stableDistance(distance, sample);
            assertEquals(23, distance);
        }
        distance = Outline.stableDistance(distance, 29);
        assertEquals(29, Outline.stableDistance(distance, 21));
        assertEquals(20, Outline.stableDistance(distance, 20));
        assertEquals(29, Outline.stableDistance(distance, 52));
        assertEquals(53, Outline.stableDistance(distance, 53));
        assertEquals(53, Outline.stableDistance(53.0, 45));
        assertEquals(44, Outline.stableDistance(53.0, 44));
    }

    @Test
    void exteriorTrimsOnlyTheSharedPartOfASeam() {
        Cuboid wing = new Cuboid(32, 0, 8, 47, 100, 23);
        var shape = DomainShape.of(BOX).add("wing", wing);
        Edge side = new Edge(false, 32, 0, 32, -1);
        var walls = new BoundaryCache().get(shape).walls();
        var edges = walls.stream().filter(wall -> !wall.divider()).map(BorderLines::edge).toList();
        assertFalse(edges.contains(side));
        assertTrue(edges.contains(side.part(0, 8)));
        assertTrue(edges.contains(side.part(24, 32)));
        assertEquals(1, walls.stream().filter(wall -> wall.divider()).count());
        assertEquals(8, edges.size());
    }

    @Test
    void onlyTheNearbyPartIsDrawn() {
        assertEquals(List.of(new Edge(false, 0, 8, 24, 1)), near(-4, 16));
        assertEquals(List.of(new Edge(false, 32, 24, 32, -1), new Edge(true, 32, 24, 32, -1)), near(34, 34));
        assertEquals(List.of(), near(16, 16));
    }

    /// 走几步路，截取的范围不变，线的两端不会跟着抖。
    @Test
    void theWindowMovesInWholeSteps() {
        assertEquals(near(-4, 13.1), near(-3, 15.9));
    }

    @Test
    void smallDomainsAreDrawnWhole() {
        assertEquals(BorderLines.edges(BOX), BorderLines.around(BOX, -4, 16, 8, 32));
        assertEquals(1, BorderLines.around(BOX, -4, 16, 8, 31).size());
    }

    @Test
    void everythingFlowsClockwise() {
        // 北边向东，东边向南，南边向西，西边向北。
        assertEquals(List.of(true, true, false, false), BorderLines.edges(BOX).stream().map(Edge::ascending).toList());
    }

    @Test
    void sharedEdgesAreDrawnOnce() {
        Edge mine = new Edge(false, 32, 0, 32, -1);
        Edge neighbor = new Edge(false, 32, 10, 50, 1);
        Edge child = new Edge(false, 32, 4, 12, -1);
        assertEquals(List.of(new BorderLines.Strand(mine.part(0, 10), Paint.OWN),
                        new BorderLines.Strand(mine.part(10, 32), List.of(Paint.OWN, Paint.OTHER)),
                        new BorderLines.Strand(neighbor.part(32, 50), Paint.OTHER)),
                BorderLines.merge(List.of(new BorderLines.Strand(mine, Paint.OWN), new BorderLines.Strand(neighbor, Paint.OTHER))),
                "光点画在边界上，两侧是同一条，有两种颜色");
        BorderLines.Covered lines = new BorderLines.Covered();
        assertEquals(List.of(child), lines.left(child));
        lines.add(child);
        assertEquals(List.of(mine.part(0, 4), mine.part(12, 32)), lines.left(mine), "父子领地在同一侧");
        lines.add(mine);
        assertEquals(List.of(neighbor), lines.left(neighbor), "实线各在自己一侧");
    }

    /// 同一个主人的两块领地并排：每一段都要说得清属于哪一块，才知道跟着谁展开和收回。
    @Test
    void neighborsInARowStaySeparate() {
        Edge first = new Edge(true, 0, 0, 24, 1);
        Edge second = new Edge(true, 0, 24, 48, 1);
        Edge child = new Edge(true, 0, 8, 16, 1);
        List<Edge> sources = List.of(first, second, child);
        List<BorderLines.Strand> merged = BorderLines.merge(sources.stream().map(edge -> new BorderLines.Strand(edge, Paint.OTHER)).toList());
        assertEquals(List.of(new BorderLines.Strand(first, Paint.OTHER), new BorderLines.Strand(second, Paint.OTHER)), merged);
    }

    @Test
    void gapIsMeasuredFromBothSides() {
        assertEquals(5, BorderLines.gap(BOX, -5, 10));
        assertEquals(3, BorderLines.gap(BOX, 29, 16));
        assertEquals(5, BorderLines.gap(BOX, 35, 36));
        assertTrue(BorderLines.isInside(BOX, 31.9, 0));
        assertFalse(BorderLines.isInside(BOX, 32, 0));
    }

    @Test
    void mergingPreservesFirstOwnerAndOnlyTheFirstTwoDistinctColorsAcrossGaps() {
        var large = new Edge(true, 32, -10, 10, 1);
        var small = new Edge(true, 32, -4, 4, -1);
        var separate = new Edge(true, 32, 12, 16, 1);
        var merged = BorderLines.merge(List.of(new BorderLines.Strand(large, Paint.OTHER), new BorderLines.Strand(small, Paint.OTHER),
                new BorderLines.Strand(small, Paint.OWN), new BorderLines.Strand(small, Paint.JOINED), new BorderLines.Strand(separate, Paint.OTHER)));
        assertEquals(List.of(new BorderLines.Strand(large.part(-10, -4), Paint.OTHER),
                new BorderLines.Strand(large.part(-4, 4), List.of(Paint.OTHER, Paint.OWN)),
                new BorderLines.Strand(large.part(4, 10), Paint.OTHER), new BorderLines.Strand(separate, Paint.OTHER)), merged);
    }
}
