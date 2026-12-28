/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import org.junit.jupiter.api.Test;

class OccupiedTest {

    @Test
    void aBoxInsideOneCellTakesThatCell() {
        assertEquals(new Cuboid(5, -60, 7, 5, -60, 7), Occupied.cells(5.15, -60, 7.15, 5.85, -59.2, 7.85));
        assertEquals(new Cuboid(5, -60, 7, 5, -60, 7), Occupied.cells(5, -60, 7, 6, -59, 8));
    }

    @Test
    void aBoxAcrossCellsTakesAllOfThem() {
        assertEquals(new Cuboid(5, -60, 7, 6, -59, 7), Occupied.cells(5, -60, 7, 7, -58.5, 8));
        assertEquals(new Cuboid(-2, 0, -1, -1, 0, -1), Occupied.cells(-2, 0, -1, 0, 1, 0));
    }

    @Test
    void reachingOutALittleDoesNotCount() {
        assertEquals(new Cuboid(5, 0, 5, 5, 0, 5), Occupied.cells(4.95, 0, 4.95, 6.05, 1, 6.05));
        assertEquals(new Cuboid(4, 0, 5, 6, 0, 5), Occupied.cells(4.8, 0, 5, 6.2, 1, 6));
    }

    @Test
    void aBoxThinnerThanTheMarginIsWhereItsMiddleIs() {
        assertEquals(new Cuboid(5, 0, 5, 5, 0, 5), Occupied.cells(5.96, 0, 5, 6.02, 1, 6));
        assertEquals(new Cuboid(5, 3, 5, 5, 3, 5), Occupied.cells(5, 3, 5, 6, 3, 6));
    }
}
