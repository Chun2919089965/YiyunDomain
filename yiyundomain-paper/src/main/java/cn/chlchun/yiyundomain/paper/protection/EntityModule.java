/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.paper.config.Interactions;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.AbstractNautilus;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Cat;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Goat;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Parrot;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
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
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 和实体交互：骑乘、拴绳、剪毛、喂食、繁殖、命名、盔甲架、载具，以及物品拾取与丢弃。
final class EntityModule implements Listener {

    private final Guard guard;
    private final int heal;
    private final int equip;
    private final int tame;
    private final int storage;
    private final int other;
    private final int rotate;
    private final int frame;
    private final int ride;
    private final int leash;
    private final int shear;
    private final int feed;
    private final int breed;
    private final int nameTag;
    private final int milk;
    private final int bucket;
    private final int dye;
    private final int spawnEgg;
    private final int armorStand;
    private final int chest;
    private final int vehicleRide;
    private final int vehicleBreak;
    private final int mobAttack;
    private final int pickup;
    private final int drop;

    EntityModule(Guard guard) {
        this.guard = guard;
        heal = guard.id("entity.heal");
        equip = guard.id("entity.equip");
        tame = guard.id("entity.tame");
        storage = guard.id("entity.storage");
        other = guard.id("entity.other");
        rotate = guard.id("interact.item_frame");
        frame = guard.id("container.item_frame");
        ride = guard.id("entity.ride");
        leash = guard.id("entity.leash");
        shear = guard.id("entity.shear");
        feed = guard.id("entity.feed");
        breed = guard.id("entity.breed");
        nameTag = guard.id("entity.name_tag");
        milk = guard.id("entity.milk");
        bucket = guard.id("entity.bucket");
        dye = guard.id("entity.dye");
        spawnEgg = guard.id("entity.spawn_egg");
        armorStand = guard.id("container.armor_stand");
        chest = guard.id("container.chest");
        vehicleRide = guard.id("vehicle.ride");
        vehicleBreak = guard.id("vehicle.break");
        mobAttack = guard.id("mob.attack");
        pickup = guard.id("item.pickup");
        drop = guard.id("item.drop");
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
        int flag = flag(player, target, player.getInventory().getItem(event.getHand()));
        if (flag != Interactions.NONE && guard.denies(player, target.getLocation(), flag)) {
            event.setCancelled(true);
        }
    }

    private int flag(Player player, Entity target, ItemStack item) {
        Material type = item.getType();
        Integer custom = custom(target);
        if (custom != null) {
            return custom;
        }
        if (target instanceof ItemFrame display) {
            int mapped = guard.interactions().entity(target.getType());
            return mapped == frame && !display.getItem().isEmpty() ? rotate : mapped;
        }
        if (target instanceof LivingEntity && !(target instanceof Player)) {
            if (type == Material.NAME_TAG && item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
                return nameTag;
            }
            if (type == Material.LEAD) {
                return leash;
            }
            if (type.name().endsWith("_SPAWN_EGG")) {
                return spawnEgg;
            }
        }
        if (!isForeign(player, target)) {
            return Interactions.NONE;
        }
        int mapped = guard.interactions().entity(target.getType());
        if (mapped != Interactions.NONE) {
            return mapped;
        }
        if (target instanceof ChestBoat && player.isSneaking()) {
            return chest;
        }
        if (target instanceof Vehicle && !(target instanceof LivingEntity)) {
            return vehicleRide;
        }
        if (!(target instanceof LivingEntity) || target instanceof Player) {
            return Interactions.NONE;
        }
        if (equipment(target, type)) {
            return equip;
        }
        if (type == Material.SHEARS && target instanceof io.papermc.paper.entity.Shearable) {
            return shear;
        }
        if (type.name().endsWith("_DYE") && (target instanceof Sheep || target instanceof Wolf || target instanceof Cat)) {
            return dye;
        }
        if ((type == Material.BUCKET || type == Material.BOWL) && (target instanceof Cow || target instanceof Goat)) {
            return milk;
        }
        if (type == Material.IRON_INGOT && target instanceof IronGolem
                || type == Material.GOLDEN_APPLE && target instanceof ZombieVillager) {
            return heal;
        }
        if (target instanceof Tameable pet && !pet.isTamed() && (pet instanceof Wolf && type == Material.BONE
                || pet instanceof Cat && (type == Material.COD || type == Material.SALMON)
                || pet instanceof Parrot && type.name().endsWith("_SEEDS"))) {
            return tame;
        }
        if (target instanceof Animals animal && !item.isEmpty() && animal.isBreedItem(item)) {
            var maximum = animal.getAttribute(Attribute.MAX_HEALTH);
            return animal instanceof Tameable && maximum != null && animal.getHealth() < maximum.getValue() ? heal : feed;
        }
        if (target instanceof AbstractHorse || target instanceof AbstractNautilus) {
            return !((Tameable) target).isTamed() ? tame : player.isSneaking() ? storage : ride;
        }
        if (target instanceof Vehicle) {
            return ride;
        }
        return item.isEmpty() || type == Material.WATER_BUCKET ? Interactions.NONE : other;
    }

    static boolean equipment(Entity target, Material type) {
        return switch (type) {
            case SADDLE -> Tag.ENTITY_TYPES_CAN_EQUIP_SADDLE.isTagged(target.getType());
            case CHEST -> target instanceof ChestedHorse horse && !horse.isCarryingChest();
            case WOLF_ARMOR -> target instanceof Wolf;
            case SHEARS -> target instanceof Wolf || Tag.ENTITY_TYPES_CAN_EQUIP_HARNESS.isTagged(target.getType());
            default -> type.name().endsWith("_HORSE_ARMOR") && Tag.ENTITY_TYPES_CAN_WEAR_HORSE_ARMOR.isTagged(target.getType())
                    || type.name().endsWith("_NAUTILUS_ARMOR") && target instanceof AbstractNautilus
                    || type.name().endsWith("_CARPET") && target instanceof Llama
                    || type.name().endsWith("_HARNESS") && Tag.ENTITY_TYPES_CAN_EQUIP_HARNESS.isTagged(target.getType());
        };
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTame(EntityTameEvent event) {
        if (event.getOwner() instanceof Player player && guard.denies(player, event.getEntity().getLocation(), tame)) {
            event.setCancelled(true);
        }
    }

    /// 服主按 ID 为 CraftEngine 的自定义生物指定的 flag。它们的类型和原版生物相同，只能靠 ID 区分。
    private @Nullable Integer custom(Entity entity) {
        Interactions interactions = guard.interactions();
        if (!interactions.hasCustomMappings()) {
            return null;
        }
        String id = guard.platform().craftEngine().id(entity);
        return id == null ? null : interactions.custom(id);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (guard.denies(event.getPlayer(), event.getRightClicked().getLocation(), armorStand)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onShear(PlayerShearEntityEvent event) {
        int flag = equipment(event.getEntity(), Material.SHEARS) ? equip : shear;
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
        if (guard.denies(event.getPlayer(), event.getEntity().getLocation(), bucket)) {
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
        if (event.getEntity() instanceof Player player && event.getMount() instanceof Vehicle mount && isForeign(player, mount)) {
            Integer custom = custom(mount);
            int flag = custom != null ? custom : mount instanceof AbstractHorse horse && !horse.isTamed()
                    ? tame : mount instanceof LivingEntity ? ride : vehicleRide;
            if (flag != Interactions.NONE && guard.denies(player, mount.getLocation(), flag)) {
                event.setCancelled(true);
            }
        }
    }

    private static boolean isForeign(Player player, Entity mount) {
        return !(mount instanceof Tameable pet && player.getUniqueId().equals(pet.getOwnerUniqueId()));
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
        if (event.getEntity() instanceof Player player
                && guard.denies(player, event.getItem().getLocation(), pickup)) {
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
