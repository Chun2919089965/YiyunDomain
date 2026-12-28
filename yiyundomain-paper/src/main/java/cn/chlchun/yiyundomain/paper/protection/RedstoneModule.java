/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import java.util.List;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.FallingBlock;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;

/// 活塞、漏斗、发射器跨越领地边界的影响，以及下落的方块。
final class RedstoneModule implements Listener {

    private final Guard guard;
    private final int fallingBlock;
    private final int transport;
    private final int piston;
    private final int hopper;
    private final int dispenser;

    RedstoneModule(Guard guard) {
        this.guard = guard;
        fallingBlock = guard.id("cross.falling_block");
        transport = guard.id("cross.item_transport");
        piston = guard.id("cross.piston");
        hopper = guard.id("cross.hopper");
        dispenser = guard.id("cross.dispenser");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onExtend(BlockPistonExtendEvent event) {
        Block base = event.getBlock();
        Guard.Boundary boundary = guard.crossing(base);
        if (boundary.denies(base.getRelative(event.getDirection()), piston)
                || deniesPush(boundary, event.getBlocks(), event.getDirection())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onRetract(BlockPistonRetractEvent event) {
        if (deniesPush(guard.crossing(event.getBlock()), event.getBlocks(), event.getDirection())) {
            event.setCancelled(true);
        }
    }

    /// 方块原来的位置和将要到达的位置都不能越界。
    private boolean deniesPush(Guard.Boundary boundary, List<Block> blocks, BlockFace direction) {
        for (Block block : blocks) {
            if (boundary.denies(block, piston) || boundary.denies(block.getRelative(direction), piston)) {
                return true;
            }
        }
        return false;
    }

    /// 以发起搬运的一方为"来源"：外面的漏斗既不能抽走领地里的物品，也不能往里塞。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMoveItem(InventoryMoveItemEvent event) {
        Inventory initiator = event.getInitiator();
        Inventory other = initiator.equals(event.getSource()) ? event.getDestination() : event.getSource();
        Location from = initiator.getLocation();
        if (from != null && from.getWorld() != null && deniesTransfer(guard.crossing(from.getBlock()), other)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPickup(InventoryPickupItemEvent event) {
        Location from = event.getInventory().getLocation();
        if (from != null && from.getWorld() != null
                && guard.deniesCrossing(from.getBlock(), event.getItem().getLocation().getBlock(), transport)) {
            event.setCancelled(true);
        }
    }

    private boolean deniesTransfer(Guard.Boundary boundary, Inventory target) {
        if (target instanceof DoubleChestInventory chest) {
            return deniesTransfer(boundary, chest.getLeftSide()) || deniesTransfer(boundary, chest.getRightSide());
        }
        Location to = target.getLocation();
        return to != null && to.getWorld() != null && boundary.denies(to.getBlock(), hopper);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onDispense(BlockDispenseEvent event) {
        Block block = event.getBlock();
        if (block.getBlockData() instanceof Directional directional
                && guard.deniesCrossing(block, block.getRelative(directional.getFacing()), dispenser)) {
            event.setCancelled(true);
        }
    }

    /// 从外面掉进领地的沙子、铁砧。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFall(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock falling && !event.getTo().isAir()) {
            Location origin = falling.getOrigin();
            if (origin != null && origin.getWorld() == event.getBlock().getWorld()
                    && guard.deniesCrossing(origin.getBlock(), event.getBlock(), fallingBlock)) {
                event.setCancelled(true);
            }
        }
    }
}
