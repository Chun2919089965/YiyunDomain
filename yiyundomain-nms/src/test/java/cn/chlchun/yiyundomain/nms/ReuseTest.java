/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.nms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ReuseTest {

    @Test
    void anchorsSwapWithoutMovingLiveBlocks() {
        assertEquals(Reuse.Anchor.KEEP, Reuse.anchor(true, 24 * 24));
        assertEquals(Reuse.Anchor.SWAP, Reuse.anchor(true, 25 * 25));
        assertEquals(Reuse.Anchor.SWAP, Reuse.anchor(true, 48 * 48));
        assertEquals(Reuse.Anchor.REBUILD, Reuse.anchor(true, 49 * 49));
        assertEquals(Reuse.Anchor.REBUILD, Reuse.anchor(false, 0));
    }

    private static Overlay.Box line(double x, double z, double length, int color) {
        return new Overlay.Box(x, 64, z, length, 0.1, 0.1, Material.STONE, color);
    }

    private static Overlay.Box across(double x, double z, double length) {
        return new Overlay.Box(x, 64, z, 0.1, 0.1, length, Material.STONE, 1);
    }

    @Test
    void theNearestLineIsMoved() {
        Overlay.Box north = line(0, 0, 10, 1);
        Overlay.Box south = line(0, 10, 10, 1);
        List<Reuse.Change> changes = Reuse.match(List.of(south, north), List.of(line(0, 0, 11, 1), line(0, 10, 11, 1)));
        assertEquals(Set.of(new Reuse.Change(south, line(0, 10, 11, 1), true), new Reuse.Change(north, line(0, 0, 11, 1), true)),
                Set.copyOf(changes));
    }

    @Test
    void farOrTurnedLinesJumpInsteadOfFlying() {
        assertEquals(List.of(false), Reuse.match(List.of(line(0, 0, 10, 1)), List.of(line(100, 0, 10, 1)))
                .stream().map(Reuse.Change::smooth).toList());
        assertEquals(List.of(false), Reuse.match(List.of(line(0, 0, 10, 1)), List.of(across(0, 0, 10)))
                .stream().map(Reuse.Change::smooth).toList());
    }

    @Test
    void aColorChangeKeepsTheLineInPlace() {
        Overlay.Box white = line(0, 0, 10, 1);
        Overlay.Box red = line(0, 0, 10, 2);
        assertEquals(List.of(new Reuse.Change(white, red, false)), Reuse.match(List.of(line(0, 5, 10, 1), white), List.of(red)));
    }

    @Test
    void nothingIsUsedTwice() {
        List<Overlay.Box> old = List.of(line(0, 0, 1, 1), line(0, 1, 1, 1), line(0, 2, 1, 1));
        List<Overlay.Box> wanted = List.of(line(0, 0, 2, 1), line(0, 0, 3, 1), line(0, 0, 4, 1), line(0, 0, 5, 1));
        List<Reuse.Change> changes = Reuse.match(old, wanted);
        assertEquals(3, changes.size());
        assertEquals(3, changes.stream().map(Reuse.Change::from).distinct().count());
        assertEquals(3, changes.stream().map(Reuse.Change::to).distinct().count());
        assertTrue(Reuse.match(List.of(), wanted).isEmpty());
    }
}
