/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.block.BlockState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.PortalCreateEvent;

/// 下界传送门和末地平台的生成。
final class PortalModule implements Listener {

    private final Guard guard;
    private final int nether;
    private final int endPlatform;
    private final int place;

    PortalModule(Guard guard) {
        this.guard = guard;
        nether = guard.id("portal.nether");
        endPlatform = guard.id("portal.end_platform");
        place = guard.id("build.place");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPortal(PortalCreateEvent event) {
        // 有建造权限的玩家可以在自己的领地里点亮、生成传送门；否则看环境规则。
        UUID player = Culprit.resolve(event.getEntity());
        int flag = event.getReason() == PortalCreateEvent.CreateReason.END_PLATFORM ? endPlatform : nether;
        for (BlockState state : event.getBlocks()) {
            Location at = state.getLocation();
            boolean mayBuild = player != null && guard.platform().snapshot().at(event.getWorld().getUID(),
                    at.getBlockX(), at.getBlockY(), at.getBlockZ()) != null
                    && guard.allows(player, event.getWorld(), at.getBlockX(), at.getBlockY(),
                    at.getBlockZ(), place);
            if ((!mayBuild || Boolean.FALSE.equals(guard.platform().snapshot().flags().forced(flag)))
                    && guard.deniesEnvironment(at, flag)) {
                event.setCancelled(true);
                return;
            }
        }
    }
}
