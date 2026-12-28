/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import io.papermc.paper.entity.Leashable;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.CopperGolem;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;

/// 生物和载具能不能跨过领地的边界。
///
/// 只在跨过边界的那一下检查：已经在里面的生物照常活动。同一块领地和它的子领地之间不算跨过边界。
final class Passage {

    static final boolean FOLIA = Bukkit.getServer().getName().equalsIgnoreCase("Folia");

    private final Guard guard;
    private final int monsterEnter;
    private final int animalEnter;
    private final int animalLeave;
    private final int vehicle;
    private final int carrying;
    private final int leash;
    private final int ride;
    private final NamespacedKey home;

    Passage(Guard guard) {
        this.guard = guard;
        monsterEnter = guard.id("mob.monster_enter");
        animalEnter = guard.id("mob.animal_enter");
        animalLeave = guard.id("mob.animal_leave");
        vehicle = guard.id("cross.vehicle");
        carrying = guard.id("cross.hopper");
        leash = guard.id("entity.leash");
        ride = guard.id("entity.ride");
        home = new NamespacedKey(guard.platform().plugin(), "home");
    }

    /// 这只生物，或者骑在它身上的生物，不能从 `from` 到 `to`。
    boolean deniesMob(Entity entity, Location from, Location to) {
        Domain source = outermost(from);
        Domain target = outermost(to);
        if (isSame(source, target)) {
            return false;
        }
        if (deniesMob(entity, entity, source, target, from, to)) {
            return true;
        }
        if (!entity.isEmpty()) {
            for (Entity passenger : entity.getPassengers()) {
                if (deniesMob(passenger, entity, source, target, from, to)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// @param root 最下面的坐骑或载具，骑着它的玩家也算带着上面的生物
    private boolean deniesMob(Entity entity, Entity root, @Nullable Domain source, @Nullable Domain target, Location from, Location to) {
        // 宠物总要跟着主人；盔甲架不是生物。
        if (!(entity instanceof Mob mob) || mob instanceof Tameable pet && pet.getOwnerUniqueId() != null) {
            return false;
        }
        boolean isMonster = mob instanceof Enemy;
        if (target != null && !isLed(mob, root, to) && guard.deniesEnvironment(to, isMonster ? monsterEnter : animalEnter)) {
            return true;
        }
        if (source != null && !isMonster && !isLed(mob, root, from) && guard.deniesEnvironment(from, animalLeave)) {
            return true;
        }
        // 拿着东西的铜傀儡走不过边界，否则它可以走进来拿了再走出去。
        return mob instanceof CopperGolem golem && !golem.getEquipment().getItemInMainHand().isEmpty()
                && !isLed(mob, root, target == null ? from : to) && guard.deniesEnvironment(target == null ? from : to, carrying);
    }

    /// 铜傀儡能不能动 `chest` 这个箱子。
    ///
    /// 只有这块领地自己的铜傀儡能动里面的箱子，也不能搬到外面去：只看它现在站在哪里不够，外面的会自己溜达进来。
    boolean deniesTransport(Entity golem, Location chest) {
        Location at = golem.getLocation();
        Domain here = outermost(at);
        Domain target = outermost(chest);
        return target != null && !isResident(golem, target) && guard.deniesEnvironment(chest, carrying)
                || here != null && !isSame(here, target) && guard.deniesEnvironment(at, carrying);
    }

    /// 在这块领地里造出来的，或者有权限的玩家带进来的。
    private boolean isResident(Entity golem, Domain domain) {
        Location origin = golem.getOrigin();
        return origin == null || origin.getWorld() == golem.getWorld() && isSame(outermost(origin), domain)
                || domain.id().toString().equals(golem.getPersistentDataContainer().get(home, PersistentDataType.STRING));
    }

    /// 生物走过边界之后：记下铜傀儡被带到了哪块领地。
    void crossed(Entity root, Location from, Location to) {
        if (root instanceof CopperGolem golem) {
            settle(golem, root, from, to);
        }
        if (!root.isEmpty()) {
            for (Entity passenger : root.getPassengers()) {
                if (passenger instanceof CopperGolem golem) {
                    settle(golem, root, from, to);
                }
            }
        }
    }

    private void settle(CopperGolem golem, Entity root, Location from, Location to) {
        Domain target = outermost(to);
        if (target != null && !isSame(outermost(from), target) && isLed(golem, root, to)) {
            golem.getPersistentDataContainer().set(home, PersistentDataType.STRING, target.id().toString());
        }
    }

    /// 有权限的玩家牵着或骑着它。
    private boolean isLed(Mob mob, Entity root, Location at) {
        if (((Leashable) mob).isLeashed() && ((Leashable) mob).getLeashHolder() instanceof Player holder && allows(holder, at, leash)) {
            return true;
        }
        if (!root.isEmpty()) {
            for (Entity passenger : root.getPassengers()) {
                if (passenger instanceof Player rider && allows(rider, at, root.equals(mob) ? ride : leash)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean allows(Player player, Location at, int flag) {
        UUID id = player.getUniqueId();
        return guard.allows(id, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag);
    }

    /// 没有玩家坐着的船和矿车、装着生物的船和矿车、漏斗矿车。
    boolean deniesVehicle(Vehicle moved, Location from, Location to) {
        Domain target = outermost(to);
        if (isSame(outermost(from), target)) {
            return false;
        }
        if (target != null) {
            // 漏斗矿车停到箱子下面就能吸走里面的东西，所以和跨边界的漏斗一样处理。
            if (moved instanceof HopperMinecart && guard.deniesEnvironment(to, carrying)) {
                return true;
            }
            if (moved.getPassengers().stream().noneMatch(Player.class::isInstance) && guard.deniesEnvironment(to, vehicle)) {
                return true;
            }
        }
        return deniesMob(moved, from, to);
    }

    private static boolean isSame(@Nullable Domain a, @Nullable Domain b) {
        return a == null ? b == null : b != null && a.id().equals(b.id());
    }

    private @Nullable Domain outermost(Location at) {
        DomainSnapshot snapshot = guard.platform().snapshot();
        Domain domain = snapshot.at(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
        return snapshot.protectionRoot(domain);
    }

    /// 把坐骑或载具连同坐在上面的一起放回边界外。
    static void turnBack(Entity entity, Location to) {
        entity.setVelocity(new Vector());
        if (FOLIA) {
            entity.teleportAsync(to);
        } else {
            entity.teleport(to);
        }
    }
}
