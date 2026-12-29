/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.Collection;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Golem;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.raid.RaidTriggerEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;
import org.jspecify.annotations.Nullable;

/// PVP，攻击动物、怪物、村民、盔甲架，投射物与药水，生物攻击动物和玩家，触发袭击。
final class CombatModule implements Listener {

    private final Guard guard;
    private final int pvp;
    private final int animal;
    private final int villager;
    private final int golem;
    private final int armorStand;
    private final int raid;
    private final int mobAttack;
    private final int mobAttackPlayer;
    private final int monster;
    private final int breaking;
    private final int decoration;
    private final int itemFrame;
    private final int pull;
    private final int pickup;

    CombatModule(Guard guard) {
        this.guard = guard;
        pvp = guard.id("combat.pvp");
        animal = guard.id("combat.animal");
        villager = guard.id("combat.villager");
        golem = guard.id("combat.golem");
        armorStand = guard.id("combat.armor_stand");
        raid = guard.id("combat.raid");
        mobAttack = guard.id("mob.attack");
        mobAttackPlayer = guard.id("mob.attack_player");
        monster = guard.id("combat.monster");
        breaking = guard.id("build.break");
        decoration = guard.id("build.decoration");
        itemFrame = guard.id("container.item_frame");
        pull = guard.id("entity.pull");
        pickup = guard.id("item.pickup");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onDamage(EntityDamageByEntityEvent event) {
        Entity source = ExplosionModule.directSource(event);
        UUID culprit = Culprit.resolve(source);
        if (culprit == null && source != event.getDamager()) {
            culprit = Culprit.resolve(event.getDamager());
        }
        if (culprit != null ? denies(culprit, event.getEntity(), source)
                : Culprit.isMob(source) && deniesMob(event.getEntity(), ExplosionModule.isExplosion(event))) {
            event.setCancelled(true);
        }
    }

    /// CraftEngine 的自定义生物在这个事件里就执行被打时的动作，比伤害事件早。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onAttackCustom(PrePlayerAttackEntityEvent event) {
        if (guard.platform().craftEngine().id(event.getAttacked()) != null
                && denies(event.getPlayer().getUniqueId(), event.getAttacked(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    private boolean deniesAny(@Nullable Entity attacker, Entity victim, boolean isExplosion) {
        UUID culprit = Culprit.resolve(attacker);
        return culprit != null ? denies(culprit, victim, attacker) : Culprit.isMob(attacker) && deniesMob(victim, isExplosion);
    }

    /// 生物动手，和它站在哪里没有关系：领地外的凋灵也打不到里面的动物。怪物之间互相攻击不管。
    ///
    /// 爆炸伤到动物和摆设由爆炸模块按爆炸的种类处理，伤到玩家的在这里处理。
    private boolean deniesMob(Entity victim, boolean isExplosion) {
        int flag = switch (victim) {
            case Player _ -> mobAttackPlayer;
            case Enemy _ -> -1;
            case LivingEntity _, Hanging _, EnderCrystal _ -> isExplosion ? -1 : mobAttack;
            default -> -1;
        };
        return flag >= 0 && guard.deniesEnvironment(victim.getLocation(), flag);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onCombust(EntityCombustByEntityEvent event) {
        if (deniesAny(event.getCombuster(), event.getEntity(), false)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPush(EntityPushedByEntityAttackEvent event) {
        // 风弹等只击退不造成伤害。击退自己（风弹跳跃）不受限制。
        if (denies(Culprit.resolve(event.getPushedBy()), event.getEntity(), event.getPushedBy())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHook(ProjectileHitEvent event) {
        if (event.getEntity() instanceof FishHook hook && event.getHitEntity() != null) {
            UUID player = Culprit.resolve(hook);
            if (player != null && deniesPull(player, event.getHitEntity(), hook, "HOOK_HIT")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFish(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && event.getCaught() != null
                && deniesPull(event.getPlayer().getUniqueId(), event.getCaught(), event.getHook(), "HOOK_REEL")) {
            event.setCancelled(true);
        }
    }

    private boolean deniesPull(UUID player, Entity target, FishHook hook, String phase) {
        if (player.equals(target.getUniqueId()) || target instanceof Tameable pet && player.equals(pet.getOwnerUniqueId())) {
            return false;
        }
        if (target instanceof Item && guard.deniesAction(player, target, pickup, phase)) { return true; }
        return guard.deniesAction(player, target, pull, phase) || denies(player, target, hook);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSplash(PotionSplashEvent event) {
        var effects = event.getPotion().getEffects();
        for (LivingEntity victim : event.getAffectedEntities()) {
            if (event.getIntensity(victim) > 0 && isHarmful(effects, victim) && deniesAny(event.getEntity(), victim, false)) {
                event.setIntensity(victim, 0);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onCloud(AreaEffectCloudApplyEvent event) {
        AreaEffectCloud cloud = event.getEntity();
        var custom = cloud.getCustomEffects();
        var base = cloud.getBasePotionType();
        event.getAffectedEntities().removeIf(victim -> (isHarmful(custom, victim)
                || base != null && isHarmful(base.getPotionEffects(), victim)) && deniesAny(cloud, victim, false));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onRaid(RaidTriggerEvent event) {
        // 站在边界外也能引到里面的村庄，所以袭击的中心也要看。
        Player player = event.getPlayer();
        if (guard.denies(player, player.getLocation(), raid) || guard.denies(player, event.getRaid().getLocation(), raid)) {
            event.setCancelled(true);
        }
    }

    private static boolean isHarmful(Collection<PotionEffect> effects, LivingEntity victim) {
        for (PotionEffect effect : effects) {
            PotionEffectType type = effect.getType();
            var kind = type.equals(PotionEffectType.INSTANT_HEALTH) ? ActionPolicy.Effect.HEAL
                    : type.equals(PotionEffectType.INSTANT_DAMAGE) ? ActionPolicy.Effect.HARM
                    : type.equals(PotionEffectType.POISON) ? ActionPolicy.Effect.POISON
                    : type.getCategory() == PotionEffectTypeCategory.HARMFUL ? ActionPolicy.Effect.NEGATIVE : ActionPolicy.Effect.OTHER;
            if (ActionPolicy.harmful(kind, Tag.ENTITY_TYPES_INVERTED_HEALING_AND_HARM.isTagged(victim.getType()),
                    Tag.ENTITY_TYPES_IGNORES_POISON_AND_REGEN.isTagged(victim.getType()))) { return true; }
        }
        return false;
    }

    private boolean denies(@Nullable UUID attacker, Entity victim, @Nullable Entity source) {
        if (attacker == null || attacker.equals(victim.getUniqueId())) {
            return false;
        }
        int flag = switch (victim) {
            case Player _ -> pvp;
            case ArmorStand _ -> armorStand;
            case AbstractVillager _ -> villager;
            case Enemy _ -> monster;
            case Golem _ -> golem;
            case ItemFrame frame -> frame.getItem().isEmpty() ? decoration : itemFrame;
            case Hanging _ -> decoration;
            case EnderCrystal _ -> breaking;
            case Tameable pet when attacker.equals(pet.getOwnerUniqueId()) -> -1;
            case Vehicle vehicle when !(vehicle instanceof LivingEntity) -> -1;
            case LivingEntity _ -> animal;
            default -> -1;
        };
        if (victim instanceof Player player) {
            Location origin = switch (source) {
                case null -> null;
                case Projectile _, TNTPrimed _, AreaEffectCloud _ -> source.getOrigin();
                default -> Bukkit.isOwnedByCurrentRegion(source) ? source.getLocation() : null;
            };
            if (origin == null) {
                Player online = Bukkit.getPlayer(attacker);
                if (online != null && Bukkit.isOwnedByCurrentRegion(online)) {
                    origin = online.getLocation();
                }
            }
            return guard.deniesCombat(attacker, player.getUniqueId(), origin, player.getLocation(), flag);
        }
        return flag >= 0 && guard.denies(attacker, victim.getLocation(), flag);
    }
}
