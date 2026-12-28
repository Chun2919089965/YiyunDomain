/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import cn.chlchun.yiyundomain.paper.protection.Culprit;
import cn.chlchun.yiyundomain.paper.protection.Guard;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/// 射向 CraftEngine 按钮的箭。
///
/// 箭碰到按钮时 CraftEngine 直接按下，不触发事件也不询问，命中事件又在按下之后。所以箭飞行时每刻先看它这一步会碰到什么，
/// 碰到不能按的按钮就让它掉下来。没有能被箭按下的按钮时不看。
final class CraftEngineArrows implements Listener {

    /// 箭的碰撞箱是半格宽、半格高，再多留一点余量。
    private static final double SIDE = 0.31;
    private static final double BELOW = 0.06;
    private static final double ABOVE = 0.56;
    /// 沿着路线每隔多远看一次。
    private static final double STEP = 0.25;

    private final Guard guard;
    private final CraftEngineRules rules;

    CraftEngineArrows(Guard guard, CraftEngineRules rules) {
        this.guard = guard;
        this.rules = rules;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof AbstractArrow arrow) || !rules.hasArrowButtons()) {
            return;
        }
        UUID shooter = Culprit.resolve(arrow);
        if (shooter == null) {
            return;
        }
        if (hitsDeniedButton(arrow, shooter)) {
            event.setCancelled(true);
            drop(arrow);
            return;
        }
        guard.platform().schedulers().repeat(arrow, 1, () -> {
            if (arrow.isValid() && !arrow.isInBlock() && hitsDeniedButton(arrow, shooter)) {
                drop(arrow);
                arrow.remove();
            }
        });
    }

    private static void drop(AbstractArrow arrow) {
        if (arrow.getPickupStatus() == AbstractArrow.PickupStatus.ALLOWED) {
            arrow.getWorld().dropItem(arrow.getLocation(), arrow.getItemStack());
        }
    }

    /// 实体的任务在它移动之前执行，所以这一步的路线就是从现在的位置加上速度。
    private boolean hitsDeniedButton(AbstractArrow arrow, UUID shooter) {
        Location start = arrow.getLocation();
        Vector path = arrow.getVelocity();
        double length = path.length();
        int steps = Math.max(1, (int) Math.ceil(length / STEP));
        Set<Location> seen = new HashSet<>();
        for (int i = 0; i <= steps; i++) {
            Location at = start.clone().add(path.clone().multiply((double) i / steps));
            for (int x = floor(at.getX() - SIDE); x <= floor(at.getX() + SIDE); x++) {
                for (int y = floor(at.getY() - BELOW); y <= floor(at.getY() + ABOVE); y++) {
                    for (int z = floor(at.getZ() - SIDE); z <= floor(at.getZ() + SIDE); z++) {
                        Location cell = new Location(at.getWorld(), x, y, z);
                        if (seen.add(cell) && isReachable(cell) && presses(start, path, length, cell.getBlock())
                                && rules.deniesArrow(shooter, cell.getBlock())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static boolean isReachable(Location cell) {
        World world = cell.getWorld();
        int x = cell.getBlockX() >> 4;
        int z = cell.getBlockZ() >> 4;
        return Bukkit.isOwnedByCurrentRegion(world, x, z) && world.isChunkLoaded(x, z);
    }

    /// 路线会碰到这个能被箭按下的按钮，并且中间没有东西挡住。
    private static boolean presses(Location start, Vector path, double length, Block block) {
        if (!CraftEngineRules.isArrowButton(block)) {
            return false;
        }
        BoundingBox shape = block.getBoundingBox().expand(SIDE, ABOVE, SIDE, SIDE, BELOW, SIDE);
        if (shape.contains(start.toVector())) {
            return true;
        }
        RayTraceResult hit = length == 0 ? null : shape.rayTrace(start.toVector(), path, length);
        if (hit == null) {
            return false;
        }
        double distance = hit.getHitPosition().distance(start.toVector());
        return distance == 0 || start.getWorld().rayTraceBlocks(start, path, distance, FluidCollisionMode.NEVER, true) == null;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
