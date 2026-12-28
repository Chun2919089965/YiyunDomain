/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NearbyPageTest {

    private static final Cuboid BOX = new Cuboid(10, 0, 10, 20, 50, 20);

    private static String direction(int x, int z) {
        return NearbyPage.direction(new View.Spot(new UUID(0, 1), x, 64, z, 0), BOX);
    }

    /// 南是 z 增大的方向，东是 x 增大的方向。
    @Test
    void directionPointsFromThePlayerToTheDomain() {
        assertEquals("south", direction(15, -30));
        assertEquals("north", direction(15, 60));
        assertEquals("east", direction(-30, 15));
        assertEquals("west", direction(60, 15));
        assertEquals("southeast", direction(-30, -30));
        assertEquals("northeast", direction(-30, 60));
        assertEquals("southwest", direction(60, -30));
        assertEquals("northwest", direction(60, 60));
    }
}
