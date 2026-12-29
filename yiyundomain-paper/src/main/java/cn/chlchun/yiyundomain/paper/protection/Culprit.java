/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import io.papermc.paper.entity.Leashable;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.ComplexEntityPart;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EvokerFangs;
import org.bukkit.entity.Item;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.WitherSkull;
import org.jspecify.annotations.Nullable;

/// 责任人解析：把实体造成的行为归到具体的玩家。
///
/// 返回 UUID 而不是玩家对象：玩家可能已经离线，或者在 Folia 的另一个区域里。
public final class Culprit {

    private Culprit() {
    }

    public static @Nullable UUID resolve(@Nullable Entity entity) {
        return resolve(entity, 0);
    }

    /// 是谁触发了压力板、绊线这类踩上去就有反应的方块：扔出去的东西也算。
    public static @Nullable UUID trigger(Entity entity) {
        return entity instanceof Item item ? item.getThrower() : resolve(entity);
    }

    private static @Nullable UUID resolve(@Nullable Entity entity, int depth) {
        if (entity == null || depth > 4) {
            return null;
        }
        return switch (entity) {
            case Player player -> player.getUniqueId();
            case Projectile projectile -> {
                var shooter = projectile.getShooter();
                yield shooter instanceof Entity source ? resolve(source, depth + 1)
                        : shooter == null ? projectile.getOwnerUniqueId() : null;
            }
            case TNTPrimed tnt -> resolve(tnt.getSource(), depth + 1);
            case AreaEffectCloud cloud -> cloud.getSource() instanceof Entity source
                    ? resolve(source, depth + 1) : cloud.getOwnerUniqueId();
            case LightningStrike lightning -> resolve(lightning.getCausingEntity(), depth + 1);
            case EvokerFangs fangs -> resolve(fangs.getOwner(), depth + 1);
            case ComplexEntityPart part -> resolve(part.getParent(), depth + 1);
            case Tameable pet when pet.getOwnerUniqueId() != null -> pet.getOwnerUniqueId();
            case Vehicle vehicle -> rider(vehicle);
            default -> null;
        };
    }

    /// 动手的是不是生物。玩家和玩家的宠物要先用 [#resolve] 排除。
    static boolean isMob(@Nullable Entity entity) {
        return isMob(entity, 0);
    }

    private static boolean isMob(@Nullable Entity entity, int depth) {
        if (entity == null || depth > 4) {
            return false;
        }
        return switch (entity) {
            case Mob _ -> true;
            // 凋灵不在附近时，头颅没有主人。
            case Projectile projectile -> projectile.getShooter() instanceof Entity shooter ? isMob(shooter, depth + 1)
                    : projectile instanceof WitherSkull;
            case AreaEffectCloud cloud -> cloud.getSource() instanceof Entity source && isMob(source, depth + 1);
            case EvokerFangs fangs -> isMob(fangs.getOwner(), depth + 1);
            case ComplexEntityPart part -> isMob(part.getParent(), depth + 1);
            default -> false;
        };
    }

    static @Nullable UUID controller(Entity vehicle) {
        if (!Bukkit.isOwnedByCurrentRegion(vehicle)) { return null; }
        if (vehicle instanceof Leashable leash && leash.isLeashed() && leash.getLeashHolder() instanceof Player player) {
            return player.getUniqueId();
        }
        return rider(vehicle);
    }

    private static @Nullable UUID rider(Entity vehicle) {
        var passengers = vehicle.getPassengers();
        return !passengers.isEmpty() && passengers.getFirst() instanceof Player player ? player.getUniqueId() : null;
    }
}
