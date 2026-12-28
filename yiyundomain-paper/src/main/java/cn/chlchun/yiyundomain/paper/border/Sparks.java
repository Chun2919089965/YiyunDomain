/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

/// 边界用的光点。
///
/// 用的是 `TRAIL`：颜色和持续时间都能指定，夜里和洞穴里也是全亮的，并且会平滑地移到目标位置。
/// `DUST` 受光照影响，晚上看不清，持续时间也是随机的，画出来的线会闪。
public final class Sparks {

    private Sparks() {
    }

    /// 只给这名玩家看，客户端调低了粒子数量也照样显示。
    ///
    /// @param ticks 从起点移到终点用多久，到达后消失
    public static void send(Player player, double x, double y, double z, double toX, double toY, double toZ, Color color, int ticks) {
        player.spawnParticle(Particle.TRAIL, x, y, z, 1, 0, 0, 0, 0,
                new Particle.Trail(new Location(player.getWorld(), toX, toY, toZ), color, ticks), true);
    }
}
