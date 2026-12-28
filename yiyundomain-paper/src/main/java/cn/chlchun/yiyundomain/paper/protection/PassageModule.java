/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import com.destroystokyo.paper.event.entity.ThrownEggHatchEvent;
import io.papermc.paper.event.entity.EntityMoveEvent;
import io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Shulker;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;

/// 生物、空的船和矿车、鸡蛋、铜傀儡从外面进来。
final class PassageModule implements Listener {

    private final Guard guard;
    private final Passage passage;
    private final int spawnEgg;
    private final int dispenser;

    PassageModule(Guard guard, Passage passage) {
        this.guard = guard;
        this.passage = passage;
        spawnEgg = guard.id("entity.spawn_egg");
        dispenser = guard.id("cross.dispenser");
    }

    /// 每只走动的生物每 tick 都会触发，所以先排除没有换格子的。骑在别人身上的由最下面的坐骑或载具决定。
    ///
    /// 玩家驾驶的坐骑不触发这个事件，由移动模块检查。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMove(EntityMoveEvent event) {
        if (!event.hasChangedBlock() || event.getEntity().isInsideVehicle()) {
            return;
        }
        if (passage.deniesMob(event.getEntity(), event.getFrom(), event.getTo())) {
            event.setCancelled(true);
        } else {
            passage.crossed(event.getEntity(), event.getFrom(), event.getTo());
        }
    }

    /// 只管会自己瞬移的生物，命令和其他插件的传送不拦截。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTeleport(EntityTeleportEvent event) {
        Location to = event.getTo();
        if (to != null && (event.getEntity() instanceof Enderman || event.getEntity() instanceof Shulker)
                && passage.deniesMob(event.getEntity(), event.getFrom(), to)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onVehicleMove(VehicleMoveEvent event) {
        if (MovementModule.isSameBlock(event.getFrom(), event.getTo())) {
            return;
        }
        // 这个事件不能取消，只能放回去。
        if (passage.deniesVehicle(event.getVehicle(), event.getFrom(), event.getTo())) {
            Passage.turnBack(event.getVehicle(), event.getFrom());
        } else {
            passage.crossed(event.getVehicle(), event.getFrom(), event.getTo());
        }
    }

    /// 铜傀儡挑选下一个箱子时触发。
    @EventHandler(priority = EventPriority.LOW)
    void onTransport(ItemTransportingEntityValidateTargetEvent event) {
        if (event.isAllowed() && passage.deniesTransport(event.getEntity(), event.getBlock().getLocation())) {
            event.setAllowed(false);
        }
    }

    /// 鸡蛋照样可以扔，只是孵不出小鸡。
    @EventHandler(priority = EventPriority.LOW)
    void onHatch(ThrownEggHatchEvent event) {
        if (!event.isHatching()) {
            return;
        }
        Location at = event.getEgg().getLocation();
        UUID thrower = Culprit.resolve(event.getEgg());
        Location origin = event.getEgg().getOrigin();
        // 发射器射出来的没有主人，按发射器跨边界处理。
        if (thrower != null ? guard.denies(thrower, at, spawnEgg)
                : origin != null && at.getWorld().equals(origin.getWorld())
                        && guard.deniesCrossing(origin.getBlock(), at.getBlock(), dispenser)) {
            event.setHatching(false);
        }
    }
}
