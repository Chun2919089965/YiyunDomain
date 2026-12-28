/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

class ReboundTest {

    private static final Cuboid BOUNDS = new Cuboid(-10, 0, 100, 9, 50, 119);

    private static Vector away(double x, double y, double z) {
        return Rebound.away(BOUNDS, new Location(null, x, y, z));
    }

    /// 撞上哪一面，就朝那一面的外侧弹。
    @Test
    void theBounceLeavesTheFaceThatWasHit() {
        assertEquals(new Vector(-1, 0, 0), away(-10.01, 20, 110.5));
        assertEquals(new Vector(1, 0, 0), away(10, 20, 110.5));
        assertEquals(new Vector(0, 0, -1), away(0, 20, 99.99));
        assertEquals(new Vector(0, 0, 1), away(0, 20, 120));
    }

    @Test
    void cornersBounceDiagonally() {
        Vector away = away(10.2, 20, 120.3);
        assertEquals(1, away.length(), 1e-9);
        assertEquals(away.getX(), away.getZ(), 1e-9);
        assertTrue(away.getX() > 0);
    }

    /// 正上方、正下方没有该往哪边弹。
    @Test
    void aboveAndBelowDoNotBounce() {
        assertTrue(away(0, 51, 110).isZero());
        assertTrue(away(-9.99, -1, 100).isZero());
    }
}
