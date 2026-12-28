/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.rules.ProtectedAreas;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.jspecify.annotations.Nullable;

/// 原版出生点保护范围（`server.properties` 的 `spawn-protection`），只对主世界有效。
final class VanillaSpawnArea implements ProtectedAreas {

    @Override
    public @Nullable String conflict(UUID world, Cuboid bounds) {
        int radius = Bukkit.getSpawnRadius();
        World main = Bukkit.getWorlds().getFirst();
        if (radius <= 0 || !main.getUID().equals(world)) {
            return null;
        }
        Location spawn = main.getSpawnLocation();
        return bounds.maxX() >= spawn.getBlockX() - radius && bounds.minX() <= spawn.getBlockX() + radius
                && bounds.maxZ() >= spawn.getBlockZ() - radius && bounds.minZ() <= spawn.getBlockZ() + radius
                ? "spawn" : null;
    }
}
