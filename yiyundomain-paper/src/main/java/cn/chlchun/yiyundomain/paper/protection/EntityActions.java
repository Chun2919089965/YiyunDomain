package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.paper.config.Interactions;
import io.papermc.paper.entity.Shearable;
import io.papermc.paper.world.WeatheringCopperState;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.AbstractNautilus;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Cat;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.CopperGolem;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Goat;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mob;
import org.bukkit.entity.MushroomCow;
import org.bukkit.entity.Parrot;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

final class EntityActions {
    private final Guard guard;
    private final int maintain;
    private final int ignite;
    private final int animalAttack;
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
    private final int nameTag;
    private final int milk;
    private final int dye;
    private final int spawnEgg;
    private final int chest;
    private final int vehicleRide;

    EntityActions(Guard guard) {
        this.guard = guard;
        maintain = guard.id("entity.maintain");
        ignite = guard.id("build.ignite");
        animalAttack = guard.id("combat.animal");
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
        nameTag = guard.id("entity.name_tag");
        milk = guard.id("entity.milk");
        dye = guard.id("entity.dye");
        spawnEgg = guard.id("entity.spawn_egg");
        chest = guard.id("container.chest");
        vehicleRide = guard.id("vehicle.ride");
    }

    int resolve(Player player, Entity target, ItemStack item) {
        Material type = item.getType();
        if (type == Material.BUCKET && SulfurCubes.isCube(target)) {
            return Interactions.NONE;
        }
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
        if (target instanceof Parrot && Tag.ITEMS_PARROT_POISONOUS_FOOD.isTagged(type)) {
            return animalAttack;
        }
        if (!isForeign(player, target)) {
            return Interactions.NONE;
        }
        int mapped = guard.interactions().entity(target.getType());
        if (mapped != Interactions.NONE) {
            return mapped;
        }
        if (target instanceof CopperGolem golem) {
            var tool = item.isEmpty() ? ActionPolicy.CopperTool.EMPTY : type == Material.HONEYCOMB ? ActionPolicy.CopperTool.WAX
                    : Tag.ITEMS_AXES.isTagged(type) ? ActionPolicy.CopperTool.AXE : ActionPolicy.CopperTool.OTHER;
            var action = ActionPolicy.copper(tool, !golem.getEquipment().getItemInMainHand().isEmpty(),
                    golem.getOxidizing() instanceof CopperGolem.Oxidizing.Waxed,
                    golem.getWeatheringState() != WeatheringCopperState.UNAFFECTED);
            switch (action) {
                case TAKE -> { return chest; }
                case MAINTAIN -> { return maintain; }
                case NONE -> { return Interactions.NONE; }
                case FALLBACK -> { }
            }
        }
        if ((type == Material.FLINT_AND_STEEL || type == Material.FIRE_CHARGE) && SulfurCubes.carriesTnt(target)) {
            return ignite;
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
        if (type == Material.SHEARS && target instanceof Shearable shearable) {
            return shearable.readyToBeSheared() ? shear : Interactions.NONE;
        }
        if (type.name().endsWith("_DYE") && target instanceof Sheep sheep) {
            return sheep.getColor() != null && type.name().equals(sheep.getColor().name() + "_DYE") ? Interactions.NONE : dye;
        }
        if (type.name().endsWith("_DYE") && (target instanceof Wolf || target instanceof Cat)) {
            return dye;
        }
        if (type == Material.BUCKET && (target instanceof Cow || target instanceof Goat)
                || type == Material.BOWL && target instanceof MushroomCow) {
            return ((Animals) target).isAdult() ? milk : Interactions.NONE;
        }
        if (type == Material.IRON_INGOT && target instanceof IronGolem golem) {
            var maximum = golem.getAttribute(Attribute.MAX_HEALTH);
            return maximum == null || golem.getHealth() < maximum.getValue() ? heal : Interactions.NONE;
        }
        if (type == Material.GOLDEN_APPLE && target instanceof ZombieVillager) {
            return heal;
        }
        if (target instanceof Tameable pet && !pet.isTamed() && (pet instanceof Wolf && type == Material.BONE
                || pet instanceof Cat && (type == Material.COD || type == Material.SALMON)
                || pet instanceof Parrot && Tag.ITEMS_PARROT_FOOD.isTagged(type))) {
            return tame;
        }
        if (target instanceof Animals animal && type == Material.GOLDEN_DANDELION && !animal.isAdult()) {
            return feed;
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

    static boolean isForeign(Player player, Entity target) {
        return !(target instanceof Tameable pet && player.getUniqueId().equals(pet.getOwnerUniqueId()));
    }

    int bucketMapping(Entity target) {
        if (!SulfurCubes.isCube(target)) { return Interactions.NONE; }
        Integer custom = custom(target);
        return custom != null ? custom : guard.interactions().entity(target.getType());
    }

    static boolean equipment(Entity target, Material type) {
        return switch (type) {
            case SADDLE -> Tag.ENTITY_TYPES_CAN_EQUIP_SADDLE.isTagged(target.getType()) && emptySlot(target, EquipmentSlot.SADDLE);
            case CHEST -> target instanceof ChestedHorse horse && !horse.isCarryingChest();
            case WOLF_ARMOR -> target instanceof Wolf && emptySlot(target, EquipmentSlot.BODY);
            case SHEARS -> (target instanceof Wolf || Tag.ENTITY_TYPES_CAN_EQUIP_HARNESS.isTagged(target.getType()))
                    && !emptySlot(target, EquipmentSlot.BODY);
            default -> (type.name().endsWith("_HORSE_ARMOR") && Tag.ENTITY_TYPES_CAN_WEAR_HORSE_ARMOR.isTagged(target.getType())
                    || type.name().endsWith("_NAUTILUS_ARMOR") && target instanceof AbstractNautilus
                    || type.name().endsWith("_CARPET") && target instanceof Llama
                    || Tag.ITEMS_HARNESSES.isTagged(type) && Tag.ENTITY_TYPES_CAN_EQUIP_HARNESS.isTagged(target.getType()))
                    && emptySlot(target, EquipmentSlot.BODY);
        };
    }

    private static boolean emptySlot(Entity target, EquipmentSlot slot) {
        return target instanceof Mob mob && mob.getEquipment().getItem(slot).isEmpty();
    }

    @Nullable Integer custom(Entity entity) {
        Interactions interactions = guard.interactions();
        if (!interactions.hasCustomMappings()) {
            return null;
        }
        String id = guard.platform().craftEngine().id(entity);
        return id == null ? null : interactions.custom(id);
    }

}
