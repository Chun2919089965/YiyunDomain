/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.paper.border.Crossing.Point;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class CrossingTest {

    /// 边界在 0 和 32，上下是 64 和 80。
    private static final Cuboid BOX = new Cuboid(0, 64, 0, 31, 79, 31);

    private static void crosses(@Nullable Crossing crossing, Face face, double x, double y, double z) {
        assertEquals(new Crossing(face, x, y, z), crossing);
    }

    @Test
    void walkingInAndOut() {
        crosses(Crossing.between(BOX, new Point(-0.5, 65, 10), new Point(0.5, 65, 11), true), Face.WEST, 0, 65, 10.5);
        crosses(Crossing.between(BOX, new Point(31.5, 65, 10), new Point(32.5, 65, 10), false), Face.EAST, 32, 65, 10);
        crosses(Crossing.between(BOX, new Point(10, 65, 32), new Point(10, 65, 31), true), Face.SOUTH, 10, 65, 32);
        crosses(Crossing.between(BOX, new Point(10, 65, 1), new Point(10, 65, -1), false), Face.NORTH, 10, 65, 0);
    }

    /// 骑马、用鞘翅飞得很快，一下就进去了好几格：仍然是穿过墙面的那一点，高度也按那一刻算。
    @Test
    void fastMovementFindsThePointOnTheWall() {
        crosses(Crossing.between(BOX, new Point(-2, 74, 10), new Point(6, 70, 10), true), Face.WEST, 0, 73, 10);
    }

    @Test
    void jumpingInFromTheTopAndFallingOut() {
        crosses(Crossing.between(BOX, new Point(10, 81, 10), new Point(10, 79, 10), true), Face.UP, 10, 80, 10);
        crosses(Crossing.between(BOX, new Point(10, 65, 10), new Point(10, 63, 10), false), Face.DOWN, 10, 64, 10);
    }

    @Test
    void teleportsHaveNoCrossing() {
        assertNull(Crossing.between(BOX, new Point(-100, 65, 10), new Point(10, 65, 10), true));
        assertNull(Crossing.between(BOX, new Point(-5, 65, 10), new Point(-3, 65, 10), true));
    }
}
