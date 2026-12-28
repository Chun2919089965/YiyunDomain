/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;

/// 撞上禁止进入的边界时往外弹开。
///
/// 只取消移动的话，玩家每次都回到上一刻的位置，连高度也一样：跳起来按着前进就一直贴着边界掉不下来。
/// 弹开半格到一格之后，再撞上来之前已经落了一段，所以总会落地。
final class Rebound {

    /// 地上有摩擦，要推得更用力，两种情况弹开的距离才差不多。
    private static final double GROUND = 0.45;
    private static final double AIR = 0.2;
    /// 背后是悬崖、岩浆时，只推开一点点，不会掉下去。
    private static final double GENTLE = 0.1;
    /// 背后低下去这么多格算悬崖。
    private static final int CLIFF = 3;

    private Rebound() {
    }

    /// 从 `from` 离开这块范围的水平方向，长度是一；在正上方、正下方时是零。
    static Vector away(Cuboid bounds, Location from) {
        Vector away = new Vector(side(from.getBlockX(), bounds.minX(), bounds.maxX()), 0, side(from.getBlockZ(), bounds.minZ(), bounds.maxZ()));
        return away.isZero() ? away : away.normalize();
    }

    private static int side(int at, int min, int max) {
        return at < min ? -1 : at > max ? 1 : 0;
    }

    /// 被拦下之后往哪里弹。在 `mover` 所在的线程上调用。
    ///
    /// @param mover 走路的玩家，或者他驾驶的坐骑、船
    /// @return 不用弹开时是零
    static Vector of(Entity mover, Cuboid bounds, Location from, Location to) {
        Vector away = away(bounds, from);
        // 在梯子上推开会掉下去。
        if (away.isZero() || Tag.CLIMBABLE.isTagged(from.getBlock().getType())) {
            return new Vector();
        }
        // 往上跳的改成开始下落，正在下落的照常落。
        double fall = Math.min(0, to.getY() - from.getY());
        double speed = !mover.isOnGround() ? AIR : isLedge(from, away) ? GENTLE : GROUND;
        return away.multiply(speed).setY(fall);
    }

    private static boolean isLedge(Location from, Vector away) {
        Block feet = from.clone().add(away).getBlock();
        if (!feet.isPassable()) {
            return false;
        }
        for (int down = 0; down <= CLIFF; down++) {
            Block block = feet.getRelative(0, -down, 0);
            if (block.isLiquid() || !block.isPassable()) {
                return block.getType() == Material.LAVA;
            }
        }
        return true;
    }
}
