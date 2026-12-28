/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.index;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import java.util.List;
import org.junit.jupiter.api.Test;

class WorldIndexTest {

    @Test
    void strictParentChecksBothLayersAndExcludesIdenticalBounds() {
        Cuboid region = box(-1024, -64, -1024, 1023, 319, 1023);
        Cuboid child = box(-18, 30, -18, 18, 60, 18);
        WorldIndex index = WorldIndex.EMPTY.apply(List.of(IndexChange.add(7, region, 0), IndexChange.add(5, child, 1)));
        assertEquals(-1, index.strictlyEnclosing(region));
        assertEquals(7, index.strictlyEnclosing(child));
        assertEquals(5, index.strictlyEnclosing(box(-18, 30, -18, 18, 59, 18)));
        assertEquals(7, index.strictlyEnclosing(box(-18, 30, -18, 18, 61, 18)));
        assertEquals(-1, index.strictlyEnclosing(box(-18, 30, -18, 1024, 59, 18)));
    }

    @Test
    void deeperCoverageWinsOverFragmentedParentTiles() {
        Cuboid west = box(0, 0, 0, 255, 90, 511);
        Cuboid east = box(256, 0, 0, 511, 90, 511);
        Cuboid child = box(0, 1, 0, 511, 70, 511);
        WorldIndex index = WorldIndex.EMPTY.apply(List.of(IndexChange.add(0, west, 0), IndexChange.add(0, east, 0),
                IndexChange.add(1, child, 1)));
        assertEquals(1, index.lookup(300, 50, 1));
        assertEquals(0, index.lookup(300, 75, 1));
        assertArrayEquals(new int[]{0, 1}, index.query(child));
        WorldIndex changed = index.apply(List.of(IndexChange.remove(1, child), IndexChange.remove(0, east)));
        assertEquals(0, changed.lookup(100, 75, 1));
        assertEquals(-1, changed.lookup(300, 75, 1));
    }

    @Test
    void sharedTilesRemainIndependentAcrossSnapshots() {
        Cuboid outer = box(0, 0, 0, 63, 63, 63);
        Cuboid inner = box(0, 0, 0, 15, 15, 15);
        WorldIndex before = WorldIndex.EMPTY.apply(List.of(IndexChange.add(0, outer, 0)));
        WorldIndex after = before.apply(List.of(IndexChange.add(1, inner, 1)));
        assertEquals(0, before.lookup(1, 1, 1));
        assertEquals(1, after.lookup(1, 1, 1));
        assertEquals(0, after.lookup(20, 1, 1));
        assertArrayEquals(new int[]{0}, after.apply(List.of(IndexChange.remove(1, inner))).query(outer));
        assertArrayEquals(new int[]{0, 1}, after.query(outer));
    }

    @Test
    void emptyIndexIsWildernessEverywhere() {
        assertEquals(-1, WorldIndex.EMPTY.lookup(0, 64, 0));
        assertTrue(WorldIndex.EMPTY.isWilderness(0, 0));
        assertEquals(0, WorldIndex.EMPTY.query(box(-100, -64, -100, 100, 319, 100)).length);
    }

    @Test
    void findsSingleDomainWithClosedBounds() {
        WorldIndex index = WorldIndex.EMPTY.apply(List.of(IndexChange.add(3, box(10, 0, 10, 20, 50, 20), 0)));
        assertEquals(3, index.lookup(10, 0, 10));
        assertEquals(3, index.lookup(20, 50, 20));
        assertEquals(-1, index.lookup(21, 0, 10));
        assertEquals(-1, index.lookup(10, 51, 10));
        assertEquals(-1, index.lookup(10, -1, 10));
        assertEquals(1, index.version());
    }

    @Test
    void deepestDomainWinsRegardlessOfInsertionOrder() {
        Cuboid parent = box(0, -64, 0, 99, 319, 99);
        Cuboid child = box(10, 0, 10, 30, 80, 30);
        Cuboid grandchild = box(15, 10, 15, 20, 20, 20);
        WorldIndex index = WorldIndex.EMPTY.apply(List.of(
                IndexChange.add(2, grandchild, 2),
                IndexChange.add(0, parent, 0),
                IndexChange.add(1, child, 1)));
        assertEquals(2, index.lookup(17, 15, 17));
        assertEquals(1, index.lookup(12, 5, 12));
        assertEquals(0, index.lookup(50, 100, 50));
        assertEquals(0, index.lookup(17, 100, 17), "子领地高度范围之外回到父领地");
    }

    @Test
    void handlesNegativeCoordinatesAcrossRegionAndChunkBorders() {
        Cuboid bounds = box(-520, -10, -17, -1, 10, 15);
        WorldIndex index = WorldIndex.EMPTY.apply(List.of(IndexChange.add(7, bounds, 0)));
        assertEquals(7, index.lookup(-520, 0, -17));
        assertEquals(7, index.lookup(-1, 0, 15));
        assertEquals(7, index.lookup(-513, 0, 0));
        assertEquals(-1, index.lookup(0, 0, 0));
        assertEquals(-1, index.lookup(-521, 0, 0));
        assertFalse(index.isWilderness(-1, -1));
        assertTrue(index.isWilderness(0, 0));
    }

    @Test
    void hugeDomainGoesToCoverageLayerAndKeepsChildrenDeeper() {
        // 跨越多个 512×512 区域的主城：中间的区域整块被覆盖。
        Cuboid city = box(-1100, -64, -1100, 1100, 319, 1100);
        Cuboid shop = box(5, 60, 5, 12, 70, 12);
        WorldIndex index = WorldIndex.EMPTY.apply(List.of(
                IndexChange.add(0, city, 0),
                IndexChange.add(1, shop, 1)));
        IndexStats stats = index.stats();
        assertTrue(stats.coverageEntries() > 0, "完全覆盖的区域应使用覆盖层");
        assertTrue(stats.tileEntries() < 20_000, "不应为主城生成上万个格子条目: " + stats);
        assertEquals(1, index.lookup(8, 65, 8));
        assertEquals(0, index.lookup(8, 100, 8));
        assertEquals(0, index.lookup(-1000, 0, 900));
        assertEquals(-1, index.lookup(1101, 0, 0));
    }

    @Test
    void removalAndMoveReleaseOldChunks() {
        Cuboid first = box(0, 0, 0, 40, 10, 40);
        WorldIndex added = WorldIndex.EMPTY.apply(List.of(IndexChange.add(1, first, 0)));
        Cuboid moved = box(1000, 0, 1000, 1010, 10, 1010);
        WorldIndex afterMove = added.apply(List.of(IndexChange.move(1, first, moved, 0)));
        assertEquals(-1, afterMove.lookup(5, 5, 5));
        assertEquals(1, afterMove.lookup(1005, 5, 1005));
        assertTrue(afterMove.isWilderness(0, 0));
        assertEquals(1, added.lookup(5, 5, 5), "旧索引不受影响");

        WorldIndex removed = afterMove.apply(List.of(IndexChange.remove(1, moved)));
        assertEquals(-1, removed.lookup(1005, 5, 1005));
        assertEquals(0, removed.stats().pages(), "空页应被回收");
    }

    @Test
    void slotCanBeReleasedAndReusedInOneBatch() {
        Cuboid a = box(0, 0, 0, 10, 10, 10);
        Cuboid b = box(5, 0, 5, 20, 10, 20);
        WorldIndex index = WorldIndex.EMPTY.apply(List.of(IndexChange.add(4, a, 0)))
                .apply(List.of(IndexChange.add(4, b, 0), IndexChange.remove(4, a)));
        assertEquals(4, index.lookup(15, 5, 15));
        assertEquals(-1, index.lookup(1, 5, 1));
    }

    @Test
    void queryReturnsDistinctIntersectingSlots() {
        WorldIndex index = WorldIndex.EMPTY.apply(List.of(
                IndexChange.add(0, box(0, 0, 0, 100, 100, 100), 0),
                IndexChange.add(1, box(10, 10, 10, 20, 20, 20), 1),
                IndexChange.add(2, box(500, 0, 500, 600, 100, 600), 0)));
        assertArrayEquals(new int[]{0, 1}, index.query(box(15, 15, 15, 30, 30, 30)));
        assertArrayEquals(new int[]{0}, index.query(box(50, 50, 50, 60, 60, 60)));
        assertArrayEquals(new int[]{0, 1, 2}, index.query(box(-30_000_000, -64, -30_000_000, 30_000_000, 319, 30_000_000)));
        assertArrayEquals(new int[]{}, index.query(box(0, 101, 0, 100, 200, 100)));
    }
}
