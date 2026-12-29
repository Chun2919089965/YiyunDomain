/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.paper.config.Interactions;
import com.destroystokyo.paper.event.block.AnvilDamagedEvent;
import io.papermc.paper.event.block.TargetHitEvent;
import io.papermc.paper.event.player.PlayerInsertLecternBookEvent;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Beehive;
import org.bukkit.entity.AbstractWindCharge;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BellRingEvent;
import org.bukkit.event.block.CauldronLevelChangeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/// 右键方块、使用工具、讲台、唱片等交互。需要什么权限由 `advanced/interactions.yml` 决定。
final class InteractionModule implements Listener {

    private final Guard guard;
    private final int anvilDamage;
    private final int pour;
    private final int honey;
    private final int mobTrigger;
    private final int projectileTrigger;
    private final int itemTrigger;
    private final int windTrigger;
    private final int cauldron;
    private final int lectern;
    private final int spawnEgg;
    private final int bell;
    private final int redstone;

    InteractionModule(Guard guard) {
        this.guard = guard;
        anvilDamage = guard.id("block.anvil_damage");
        pour = guard.id("build.liquid.place");
        honey = guard.id("farming.honey");
        mobTrigger = guard.id("trigger.mob");
        projectileTrigger = guard.id("trigger.projectile");
        itemTrigger = guard.id("trigger.item");
        windTrigger = guard.id("trigger.wind_charge");
        cauldron = guard.id("interact.cauldron");
        lectern = guard.id("container.lectern");
        spawnEgg = guard.id("entity.spawn_egg");
        bell = guard.id("interact.bell");
        redstone = guard.id("redstone.other");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onAnvilDamage(AnvilDamagedEvent event) {
        var location = event.getInventory().getLocation();
        if (location != null && guard.deniesEnvironment(location, anvilDamage)) { event.setCancelled(true); }
    }

    @EventHandler(priority = EventPriority.LOW)
    void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        boolean blockDenied = event.useInteractedBlock() == Event.Result.DENY;
        if (block == null || blockDenied && (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.useItemInHand() == Event.Result.DENY)) {
            return;
        }
        int flag = switch (event.getAction()) {
            case RIGHT_CLICK_BLOCK -> !blockDenied && usesBlock(event) ? guard.interactions().block(block.getType()) : Interactions.NONE;
            case PHYSICAL -> guard.interactions().block(block.getType());
            // 左键就会触发的方块；其他方块的左键是破坏，由建造模块检查。
            case LEFT_CLICK_BLOCK -> block.getType() == Material.NOTE_BLOCK || block.getType() == Material.DRAGON_EGG
                    ? guard.interactions().block(block.getType()) : Interactions.NONE;
            default -> Interactions.NONE;
        };
        if (flag != Interactions.NONE && guard.denies(event.getPlayer(), block, flag)) {
            event.setCancelled(true);
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getItem() == null || event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        Material held = event.getItem().getType();
        if (held.name().equals("SULFUR_CUBE_BUCKET") && guard.denies(event.getPlayer(), block.getRelative(event.getBlockFace()), pour)) {
            event.setUseItemInHand(Event.Result.DENY);
            return;
        }
        if ((held == Material.GLASS_BOTTLE || held == Material.SHEARS) && block.getBlockData() instanceof Beehive hive
                && hive.getHoneyLevel() == hive.getMaximumHoneyLevel() && guard.denies(event.getPlayer(), block, honey)) {
            event.setCancelled(true);
            return;
        }
        int item = itemFlag(held);
        if (item == Interactions.NONE) {
            return;
        }
        Block target = item == spawnEgg && block.getType() != Material.SPAWNER && block.getType() != Material.TRIAL_SPAWNER
                && !block.getCollisionShape().getBoundingBoxes().isEmpty() ? block.getRelative(event.getBlockFace()) : block;
        if (flag != Interactions.NONE && item != flag && consumesClick(block.getType())) {
            if (!guard.allows(event.getPlayer().getUniqueId(), target.getWorld(), target.getX(), target.getY(), target.getZ(), item)
                    && !guard.platform().settings().advanced().protection().observeOnly()) {
                event.setUseItemInHand(Event.Result.DENY);
            }
        } else if (guard.denies(event.getPlayer(), target, item)) {
            event.setUseItemInHand(Event.Result.DENY);
            event.setUseInteractedBlock(Event.Result.DENY);
        }
    }

    private static boolean consumesClick(Material type) {
        return Tag.DOORS.isTagged(type) || Tag.TRAPDOORS.isTagged(type) || Tag.FENCE_GATES.isTagged(type)
                || Tag.SHULKER_BOXES.isTagged(type) || Tag.COPPER_CHESTS.isTagged(type) || Tag.BUTTONS.isTagged(type)
                || switch (type) {
                    case CHEST, TRAPPED_CHEST, BARREL, HOPPER, DISPENSER, DROPPER, CRAFTER, BREWING_STAND,
                            FURNACE, BLAST_FURNACE, SMOKER, CRAFTING_TABLE, LEVER, ENCHANTING_TABLE -> true;
                    default -> false;
                };
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onCauldron(CauldronLevelChangeEvent event) {
        UUID culprit = Culprit.resolve(event.getEntity());
        if (culprit != null && guard.denies(culprit, event.getBlock(), cauldron)) {
            event.setCancelled(true);
        }
    }

    /// 潜行并且手里有物品时，原版只使用物品，不和方块交互。
    private static boolean usesBlock(PlayerInteractEvent event) {
        PlayerInventory inventory = event.getPlayer().getInventory();
        return !event.getPlayer().isSneaking()
                || isEmpty(inventory.getItemInMainHand()) && isEmpty(inventory.getItemInOffHand());
    }

    private static boolean isEmpty(ItemStack item) {
        return item.isEmpty();
    }

    private int itemFlag(Material type) {
        int mapped = guard.interactions().itemOnBlock(type);
        return mapped == Interactions.NONE && type.name().endsWith("_SPAWN_EGG") ? spawnEgg : mapped;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && ContainerAccess.denies(guard, player, event.getInventory())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player && (ContainerAccess.denies(guard, player, event.getInventory())
                || ContainerAccess.deniesEquipment(guard, player, event))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && (ContainerAccess.denies(guard, player, event.getInventory())
                || ContainerAccess.deniesEquipment(guard, player, event))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onInsertBook(PlayerInsertLecternBookEvent event) {
        if (guard.denies(event.getPlayer(), event.getBlock(), lectern)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTakeBook(PlayerTakeLecternBookEvent event) {
        if (guard.denies(event.getPlayer(), event.getLectern().getBlock(), lectern)) {
            event.setCancelled(true);
        }
    }

    // ———————————————————————— 用投射物、丢出的物品隔空触发 ————————————————————————

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onEntityInteract(EntityInteractEvent event) {
        Material type = event.getBlock().getType();
        if (type != Material.TRIPWIRE && !Tag.PRESSURE_PLATES.isTagged(type) && !Tag.BUTTONS.isTagged(type)) {
            return;
        }
        UUID culprit = Culprit.trigger(event.getEntity());
        int flag = guard.interactions().block(type);
        int trigger = switch (event.getEntity()) {
            case Item _ -> itemTrigger;
            case AbstractWindCharge _ -> windTrigger;
            case Projectile _ -> projectileTrigger;
            default -> mobTrigger;
        };
        if (guard.deniesEnvironment(event.getBlock(), trigger)
                || flag != Interactions.NONE && culprit != null && guard.denies(culprit, event.getBlock(), flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTargetHit(TargetHitEvent event) {
        UUID culprit = Culprit.resolve(event.getEntity());
        if (event.getHitBlock() != null && (guard.deniesEnvironment(event.getHitBlock(), projectileTrigger)
                || culprit != null && guard.denies(culprit, event.getHitBlock(), redstone))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBell(BellRingEvent event) {
        UUID culprit = Culprit.resolve(event.getEntity());
        if (event.getEntity() instanceof Projectile projectile && guard.deniesEnvironment(event.getBlock(),
                projectile instanceof AbstractWindCharge ? windTrigger : projectileTrigger)
                || culprit != null && guard.denies(culprit, event.getBlock(), bell)) {
            event.setCancelled(true);
        }
    }
}
