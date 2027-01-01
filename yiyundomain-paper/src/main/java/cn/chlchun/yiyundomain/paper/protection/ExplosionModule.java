/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.AbstractWindCharge;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Wither;
import org.bukkit.entity.WitherSkull;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

/// TNT、苦力怕、末影水晶、凋灵、恶魂、床与重生锚、风弹造成的方块破坏和实体伤害。
final class ExplosionModule implements Listener, NewerEvents {

    private final Guard guard;
    private final int anchor;
    private final int firework;
    private final int blocks;
    private final int animals;
    private final int villagers;
    private final int decorations;
    private final int vehicles;
    private final int players;
    private final int windTrigger;
    private final int explosion;
    private final int tnt;
    private final int creeper;
    private final int crystal;
    private final int wither;
    private final int fireball;
    private final int bed;
    private final int windCharge;

    ExplosionModule(Guard guard) {
        this.guard = guard;
        anchor = guard.id("explosion.respawn_anchor");
        firework = guard.id("explosion.firework");
        blocks = guard.id("explosion_damage.block");
        animals = guard.id("explosion_damage.animal");
        villagers = guard.id("explosion_damage.villager");
        decorations = guard.id("explosion_damage.decoration");
        vehicles = guard.id("explosion_damage.vehicle");
        players = guard.id("explosion_damage.player");
        windTrigger = guard.id("trigger.wind_charge");
        explosion = guard.id("explosion.other");
        tnt = guard.id("explosion.tnt");
        creeper = guard.id("explosion.creeper");
        crystal = guard.id("explosion.end_crystal");
        wither = guard.id("explosion.wither");
        fireball = guard.id("explosion.fireball");
        bed = guard.id("explosion.bed");
        windCharge = guard.id("explosion.wind_charge");
    }

    private int flag(@Nullable Entity source) {
        return switch (source) {
            case TNTPrimed _, ExplosiveMinecart _ -> tnt;
            case Entity entity when SulfurCubes.isCube(entity) -> tnt;
            case Creeper _ -> creeper;
            case EnderCrystal _ -> crystal;
            case Wither _, WitherSkull _ -> wither;
            case AbstractWindCharge _ -> windCharge;
            case Firework _ -> firework;
            case Fireball _ -> fireball;
            case null, default -> explosion;
        };
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onEntityExplode(EntityExplodeEvent event) {
        if (event.getEntity() instanceof AbstractWindCharge charge) {
            UUID culprit = Culprit.resolve(charge);
            event.blockList().removeIf(block -> deniesWind(block, culprit));
        }
        guard.retainAllowed(event.blockList(), flag(event.getEntity()), blocks);
    }

    private boolean deniesWind(Block block, @Nullable UUID culprit) {
        int flag = guard.interactions().block(block.getType());
        return flag >= 0 && (guard.deniesEnvironment(block, windTrigger)
                || culprit != null && guard.denies(culprit, block, flag));
    }

    private int blockSource(@Nullable BlockState state) {
        if (state == null) {
            return explosion;
        }
        return state.getType() == Material.RESPAWN_ANCHOR ? anchor : Tag.BEDS.isTagged(state.getType()) ? bed : explosion;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBlockExplode(BlockExplodeEvent event) {
        guard.retainAllowed(event.blockList(), blockSource(event.getExplodedBlockState()), blocks);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onDamage(EntityDamageEvent event) {
        if (!isExplosion(event)) {
            return;
        }
        int source = switch (event) {
            case EntityDamageByEntityEvent byEntity -> flag(directSource(byEntity));
            case EntityDamageByBlockEvent byBlock -> blockSource(byBlock.getDamagerBlockState());
            default -> flag(event.getDamageSource().getDirectEntity());
        };
        Entity victim = event.getEntity();
        int result = switch (victim) {
            case Player _ -> players;
            case Enemy _ -> -1;
            case AbstractVillager _ -> villagers;
            case ArmorStand _, Hanging _, EnderCrystal _ -> decorations;
            case LivingEntity _ -> animals;
            case Vehicle _ -> vehicles;
            default -> -1;
        };
        if (result >= 0 && (result != players && guard.deniesEnvironment(victim.getLocation(), source)
                || guard.deniesEnvironment(victim.getLocation(), result))) {
            event.setCancelled(true);
        }
    }

    static Entity directSource(EntityDamageByEntityEvent event) {
        Entity direct = event.getDamageSource().getDirectEntity();
        return direct == null ? event.getDamager() : direct;
    }

    static boolean isExplosion(EntityDamageEvent event) {
        return event.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || event.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || event instanceof EntityDamageByEntityEvent byEntity && directSource(byEntity) instanceof Firework;
    }

    private boolean deniesDecoration(Entity entity, @Nullable Entity source) {
        return guard.deniesEnvironment(entity.getLocation(), flag(source)) || guard.deniesEnvironment(entity.getLocation(), decorations);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHangingBreak(HangingBreakEvent event) {
        // 由玩家点燃时服务端只告诉我们是哪名玩家，分不清是哪种爆炸，按"其他爆炸"处理。
        if (event.getCause() == HangingBreakEvent.RemoveCause.EXPLOSION && deniesDecoration(event.getEntity(),
                event instanceof HangingBreakByEntityEvent byEntity ? byEntity.getRemover() : null)) {
            event.setCancelled(true);
        }
    }

    @Override
    public void registerNewer(Plugin plugin) {
        SulfurCubes.register(plugin, guard);
        NewerEvents.onEntityBreak(plugin, this, (broken, remover, isExplosion) ->
                isExplosion && deniesDecoration(broken, remover));
    }
}
