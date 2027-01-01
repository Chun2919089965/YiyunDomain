/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.paper.config.Interactions;
import com.destroystokyo.paper.event.entity.EntityZapEvent;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreeperPowerEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

/// 和实体交互：骑乘、拴绳、剪毛、喂食、繁殖、命名、盔甲架、载具，以及物品拾取与丢弃。
final class EntityModule implements Listener, NewerEvents {

    private final Guard guard;
    private final EntityActions actions;
    private final int equip;
    private final int tame;
    private final int ride;
    private final int leash;
    private final int shear;
    private final int breed;
    private final int bucket;
    private final int armorStand;
    private final int vehicleRide;
    private final int vehicleBreak;
    private final int mobAttack;
    private final int pickup;
    private final int drop;
    private final int mobPickup;
    private final int board;
    private final int mobBoard;
    private final int transform;
    private final int lightning;
    private final int push;

    EntityModule(Guard guard) {
        this.guard = guard;
        actions = new EntityActions(guard);
        equip = guard.id("entity.equip");
        tame = guard.id("entity.tame");
        ride = guard.id("entity.ride");
        leash = guard.id("entity.leash");
        shear = guard.id("entity.shear");
        breed = guard.id("entity.breed");
        bucket = guard.id("entity.bucket");
        armorStand = guard.id("container.armor_stand");
        vehicleRide = guard.id("vehicle.ride");
        vehicleBreak = guard.id("vehicle.break");
        mobAttack = guard.id("mob.attack");
        pickup = guard.id("item.pickup");
        drop = guard.id("item.drop");
        mobPickup = guard.id("mob.pickup");
        board = guard.id("entity.board");
        mobBoard = guard.id("mob.board");
        transform = guard.id("entity.transform");
        lightning = guard.id("mob.lightning");
        push = guard.id("entity.push");
    }

    @Override
    public void registerNewer(Plugin plugin) {
        NewerEvents.onCollision(plugin, this, (player, target) -> (target instanceof Mob || target instanceof Boat || target instanceof Minecart)
                && EntityActions.isForeign(player, target) && guard.deniesCollision(player, target.getLocation(), push));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onZap(EntityZapEvent event) {
        if (deniesLightning(event.getEntity(), event.getBolt())) { event.setCancelled(true); }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPower(CreeperPowerEvent event) {
        if (event.getCause() == CreeperPowerEvent.PowerCause.LIGHTNING && deniesLightning(event.getEntity(), event.getLightning())) {
            event.setCancelled(true);
        }
    }

    private boolean deniesLightning(Entity target, @Nullable LightningStrike bolt) {
        UUID player = Culprit.resolve(bolt);
        return player == null ? guard.deniesEnvironment(target.getLocation(), lightning)
                : guard.deniesAction(player, target, transform, "LIGHTNING");
    }

    /// 26.1 起，右键实体只触发这个子类事件。它有自己的监听器列表，监听父类收不到。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onInteractAt(PlayerInteractAtEntityEvent event) {
        onInteract(event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onInteract(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        Entity target = event.getRightClicked();
        int flag = actions.resolve(player, target, player.getInventory().getItem(event.getHand()));
        if (flag != Interactions.NONE && guard.deniesAction(player.getUniqueId(), target, flag,
                event.getHand() == EquipmentSlot.HAND ? "INTERACT_MAIN" : "INTERACT_OFF")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTame(EntityTameEvent event) {
        if (event.getOwner() instanceof Player player && guard.denies(player, event.getEntity().getLocation(), tame)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (guard.denies(event.getPlayer(), event.getRightClicked().getLocation(), armorStand)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onShear(PlayerShearEntityEvent event) {
        int flag = EntityActions.equipment(event.getEntity(), Material.SHEARS) ? equip : shear;
        if (guard.denies(event.getPlayer(), event.getEntity().getLocation(), flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onLeash(PlayerLeashEntityEvent event) {
        if (guard.denies(event.getPlayer(), event.getEntity().getLocation(), leash)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onUnleash(PlayerUnleashEntityEvent event) {
        if (guard.denies(event.getPlayer(), event.getEntity().getLocation(), leash)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBucketEntity(PlayerBucketEntityEvent event) {
        Entity target = event.getEntity();
        int mapped = actions.bucketMapping(target);
        UUID player = event.getPlayer().getUniqueId();
        if (mapped != Interactions.NONE && mapped != bucket && guard.deniesAction(player, target, mapped, "BUCKET")
                || guard.deniesAction(player, target, bucket, "BUCKET")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBreed(EntityBreedEvent event) {
        if (event.getBreeder() instanceof Player player
                && guard.denies(player, event.getEntity().getLocation(), breed)) {
            event.setCancelled(true);
        }
    }

    // ———————————————————————— 载具 ————————————————————————

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMount(EntityMountEvent event) {
        if (event.getEntity() instanceof Mob passenger && (event.getMount() instanceof Boat || event.getMount() instanceof Minecart)) {
            UUID player = Culprit.controller(event.getMount());
            if (player == null ? guard.deniesEnvironment(passenger.getLocation(), mobBoard)
                    : guard.deniesAction(player, passenger, board, "BOARD")) {
                event.setCancelled(true);
            }
            return;
        }
        if (event.getEntity() instanceof Player player && event.getMount() instanceof Vehicle mount && EntityActions.isForeign(player, mount)) {
            Integer custom = actions.custom(mount);
            int flag = custom != null ? custom : mount instanceof AbstractHorse horse && !horse.isTamed()
                    ? tame : mount instanceof LivingEntity ? ride : vehicleRide;
            if (flag != Interactions.NONE && guard.denies(player, mount.getLocation(), flag)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onVehicleDamage(VehicleDamageEvent event) {
        if (deniesVehicleBreak(event.getAttacker(), event.getVehicle())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onVehicleDestroy(VehicleDestroyEvent event) {
        if (deniesVehicleBreak(event.getAttacker(), event.getVehicle())) {
            event.setCancelled(true);
        }
    }

    private boolean deniesVehicleBreak(@Nullable Entity attacker, Vehicle vehicle) {
        UUID culprit = Culprit.resolve(attacker);
        return culprit != null ? guard.denies(culprit, vehicle.getLocation(), vehicleBreak)
                : Culprit.isMob(attacker) && guard.deniesEnvironment(vehicle.getLocation(), mobAttack);
    }

    // ———————————————————————— 物品 ————————————————————————

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player ? guard.denies(player, event.getItem().getLocation(), pickup)
                : event.getEntity() instanceof Mob && guard.deniesEnvironment(event.getItem().getLocation(), mobPickup)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPickupArrow(PlayerPickupArrowEvent event) {
        if (guard.denies(event.getPlayer(), event.getArrow().getLocation(), pickup)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onDrop(PlayerDropItemEvent event) {
        if (guard.denies(event.getPlayer(), event.getPlayer().getLocation(), drop)) {
            event.setCancelled(true);
        }
    }
}
