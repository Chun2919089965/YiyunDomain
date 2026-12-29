/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Animals;
import org.bukkit.entity.CopperGolem;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.Silverfish;
import org.bukkit.entity.Wither;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreakDoorEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.potion.PotionEffectType;

/// 生物自然生成、刷怪笼，以及生物破坏方块。
final class SpawningModule implements Listener {

    private final Guard guard;
    private final int villager;
    private final int trial;
    private final int buildWither;
    private final int golem;
    private final int breed;
    private final int dragon;
    private final int animalGrief;
    private final int villagerGrief;
    private final int trample;
    private final int monster;
    private final int animal;
    private final int spawner;
    private final int griefing;
    private final int enderman;
    private final int ravager;
    private final int silverfish;
    private final int door;
    private final int wither;
    private final int statue;
    private final int weaving;
    private final int effectSpawn;

    SpawningModule(Guard guard) {
        this.guard = guard;
        villager = guard.id("mob.spawn_villager");
        trial = guard.id("mob.trial_spawner");
        buildWither = guard.id("mob.spawn_wither");
        golem = guard.id("mob.spawn_golem");
        breed = guard.id("mob.breed");
        dragon = guard.id("mob_griefing.ender_dragon");
        animalGrief = guard.id("mob_griefing.animal");
        villagerGrief = guard.id("mob_griefing.villager");
        trample = guard.id("mob_griefing.trample");
        monster = guard.id("mob.spawn_monster");
        animal = guard.id("mob.spawn_animal");
        spawner = guard.id("mob.spawner");
        griefing = guard.id("mob_griefing.other");
        enderman = guard.id("mob_griefing.enderman");
        ravager = guard.id("mob_griefing.ravager");
        silverfish = guard.id("mob_griefing.silverfish");
        door = guard.id("mob_griefing.zombie_door");
        wither = guard.id("mob_griefing.wither");
        statue = guard.id("block.copper_statue");
        weaving = guard.id("mob_griefing.weaving");
        effectSpawn = guard.id("mob.effect_spawn");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSpawn(CreatureSpawnEvent event) {
        int flag = switch (event.getSpawnReason()) {
            case SPAWNER -> spawner;
            case TRIAL_SPAWNER -> trial;
            case BUILD_WITHER -> buildWither;
            case BUILD_IRONGOLEM, BUILD_SNOWMAN, BUILD_COPPERGOLEM, VILLAGE_DEFENSE -> golem;
            case BREEDING -> breed;
            case POTION_EFFECT -> effectSpawn;
            case NATURAL, JOCKEY, PATROL, RAID, REINFORCEMENTS, VILLAGE_INVASION, NETHER_PORTAL, TRAP ->
                    event.getEntity() instanceof AbstractVillager ? villager : event.getEntity() instanceof Enemy ? monster : animal;
            default -> -1;
        };
        if (flag >= 0 && guard.deniesEnvironment(event.getLocation(), flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onChangeBlock(EntityChangeBlockEvent event) {
        Entity entity = event.getEntity();
        int flag = entity instanceof CopperGolem && Tag.COPPER_GOLEM_STATUES.isTagged(event.getTo()) ? statue
                : event.getTo() == Material.COBWEB && entity instanceof LivingEntity living
                && (living.isDead() || living.hasPotionEffect(PotionEffectType.WEAVING)) ? weaving : flag(entity);
        if (flag >= 0 && !(event instanceof EntityBreakDoorEvent) && guard.deniesEnvironment(event.getBlock(), flag)) {
            event.setCancelled(true);
        }
    }

    private int flag(Entity entity) {
        return switch (entity) {
            case Enderman _ -> enderman;
            case Ravager _ -> ravager;
            case Silverfish _ -> silverfish;
            case Wither _ -> wither;
            case EnderDragon _ -> dragon;
            case Animals _ -> animalGrief;
            case AbstractVillager _ -> villagerGrief;
            default -> entity instanceof Enemy ? griefing : -1;
        };
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBreakDoor(EntityBreakDoorEvent event) {
        if (guard.deniesEnvironment(event.getBlock(), door)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTrample(EntityInteractEvent event) {
        Material type = event.getBlock().getType();
        if ((type == Material.FARMLAND || type == Material.TURTLE_EGG) && Culprit.resolve(event.getEntity()) == null
                && guard.deniesEnvironment(event.getBlock(), trample)) {
            event.setCancelled(true);
        }
    }
}
