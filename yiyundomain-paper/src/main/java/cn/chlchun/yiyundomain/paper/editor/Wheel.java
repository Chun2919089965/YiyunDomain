/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

/// 从快捷栏的变化认出滚轮：往哪个方向滚、这一次推几格。慢慢滚每次 1 格，滚得快就越走越快。
///
/// 圈地工具所在的那一格是锁住的，每滚一下都会被退回去。网络有延迟时，退回去的通知还没有到，玩家已经接着滚出了好几格，
/// 所以既要和工具所在的格子比，也要和上次报告的格子比。
final class Wheel {

    /// 两次之间不超过这么久，算同一次滚动：推的是同一个面，松开潜行后也还锁着。
    private static final long TURNING_MILLIS = 300;
    /// 两次之间不超过这么久，算是连着滚。
    private static final long CONTINUOUS_MILLIS = 120;
    /// 一次报告最多可能滚过几格，再多就是按了数字键。
    private static final int MOST_NOTCHES = 2;

    private long last = Long.MIN_VALUE / 2;
    private int streak;
    private int direction;
    private int reported;

    /// 还在滚。
    boolean isTurning(long now) {
        return now - last <= TURNING_MILLIS;
    }

    /// 快捷栏变了一次。
    ///
    /// @param held 工具所在的格子
    /// @param slot 玩家想换到的格子
    /// @return 推几格，向上滚为正；0 是按了数字键
    int turn(long now, int held, int slot) {
        int found = direction(isTurning(now), notches(held, slot), notches(reported, slot));
        if (found == 0) {
            return 0;
        }
        streak = found == direction && now - last <= CONTINUOUS_MILLIS ? streak + 1 : 0;
        direction = found;
        reported = slot;
        last = now;
        return found * (streak < 5 ? 1 : streak < 10 ? 2 : streak < 18 ? 4 : 8);
    }

    private int direction(boolean turning, int fromHeld, int fromReported) {
        if (!turning) {
            return Math.abs(fromHeld) <= MOST_NOTCHES ? Integer.signum(fromHeld) : 0;
        }
        // 两种可能里有一种和刚才同一个方向，就是还在往那边滚。
        if (Integer.signum(fromHeld) == direction || Integer.signum(fromReported) == direction) {
            return direction;
        }
        return -direction;
    }

    /// 从一格滚到另一格最少要几下，向上滚为正。槽位从 8 回到 0 也是向下滚。
    private static int notches(int from, int to) {
        int down = Math.floorMod(to - from, 9);
        return down <= 4 ? -down : 9 - down;
    }
}
