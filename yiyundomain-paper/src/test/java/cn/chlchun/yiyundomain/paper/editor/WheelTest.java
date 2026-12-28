/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WheelTest {

    private final Wheel wheel = new Wheel();

    @Test
    void slowScrollingMovesOneBlockAtATime() {
        for (long now = 1000; now < 10_000; now += 200) {
            assertEquals(1, wheel.turn(now, 0, 8), "从第一格往上滚到最后一格");
        }
    }

    @Test
    void fastScrollingSpeedsUpAndStopsWhenPausing() {
        int last = 1;
        for (int i = 0; i < 30; i++) {
            int step = -wheel.turn(1000 + i * 50L, 0, 1);
            assertTrue(step >= last);
            last = step;
        }
        assertEquals(8, last);
        assertEquals(-1, wheel.turn(5000, 0, 1));
        for (int i = 1; i < 10; i++) {
            last = wheel.turn(5000 + i * 50L, 0, 1);
        }
        assertEquals(-2, last);
        assertEquals(1, wheel.turn(5500, 0, 8), "换了方向从头开始");
    }

    @Test
    void numberKeysAreNotScrolling() {
        assertEquals(0, wheel.turn(1000, 0, 4));
        assertFalse(wheel.isTurning(1000), "按数字键不算在滚");
        assertEquals(-1, wheel.turn(2000, 8, 1), "一次滚过两格");
        assertTrue(wheel.isTurning(2300));
        assertFalse(wheel.isTurning(2301));
    }

    /// 网络有延迟：退回去的通知没有到之前，一路滚过了整条快捷栏。每一下都要认出来，方向也不能反。
    @Test
    void scrollingAheadOfTheServerKeepsItsDirection() {
        for (int i = 1; i <= 20; i++) {
            int slot = i % 9;
            if (slot != 0) {
                assertTrue(wheel.turn(1000 + i * 40L, 0, slot) < 0, "第 " + i + " 下");
            }
        }
        // 通知到了，客户端回到工具所在的格子再接着滚。
        assertTrue(wheel.turn(1840, 0, 1) < 0);
    }

    @Test
    void turningBackIsNoticedAtOnce() {
        assertEquals(-1, wheel.turn(1000, 4, 5));
        assertEquals(1, wheel.turn(1200, 4, 3));
        assertEquals(1, wheel.turn(1400, 4, 3));
        assertEquals(-1, wheel.turn(1600, 4, 5));
    }
}
