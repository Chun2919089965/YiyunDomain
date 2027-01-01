/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityEvent;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

/// 用到了编译时的接口里还没有的事件的模块，启动时按名字查找再注册；旧版本里没有就跳过。
public interface NewerEvents {

    void registerNewer(Plugin plugin);

    static void onEntityIgnite(Plugin plugin, Listener listener, Predicate<Entity> denies) {
        try {
            var type = Class.forName("io.papermc.paper.event.entity.EntityIgniteEvent").asSubclass(EntityEvent.class);
            plugin.getServer().getPluginManager().registerEvent(type, listener, EventPriority.LOW, (_, event) -> {
                if (denies.test(((EntityEvent) event).getEntity())) { ((Cancellable) event).setCancelled(true); }
            }, plugin, true);
        } catch (ClassNotFoundException _) {
            plugin.getSLF4JLogger().warn("当前服务端没有实体点燃事件，硫方怪仅在爆炸前检查 TNT 规则");
        }
    }

    static void onCollision(Plugin plugin, Listener listener, BiPredicate<Player, Entity> denies) {
        try {
            var type = Class.forName("io.papermc.paper.event.entity.EntityCollideWithEntityEvent").asSubclass(Event.class);
            MethodHandle entities = MethodHandles.publicLookup().unreflect(type.getMethod("getEntities"));
            plugin.getServer().getPluginManager().registerEvent(type, listener, EventPriority.LOW, (_, event) -> {
                try {
                    var pair = (List<?>) entities.invoke(event);
                    if (pair.size() != 2 || !(pair.get(0) instanceof Entity first) || !(pair.get(1) instanceof Entity second)
                            || (first instanceof Player) == (second instanceof Player)) { return; }
                    boolean blocked = first instanceof Player player ? denies.test(player, second) : denies.test((Player) second, first);
                    if (blocked) { ((Cancellable) event).setCancelled(true); }
                } catch (Throwable failure) {
                    throw new EventException(failure);
                }
            }, plugin, true);
        } catch (ClassNotFoundException _) {
            return;
        } catch (ReflectiveOperationException failure) {
            plugin.getSLF4JLogger().warn("无法注册实体碰撞保护", failure);
        }
    }

    /// 坐垫这类贴着方块、又不是画和展示框的实体（26.1 还没有）被拆掉时触发。
    static void onEntityBreak(Plugin plugin, Listener listener, BreakCheck check) {
        try {
            Class<? extends Event> type = Class.forName("io.papermc.paper.event.entity.EntityBreakEvent").asSubclass(Event.class);
            Class<?> byEntity = Class.forName("io.papermc.paper.event.entity.EntityBreakByEntityEvent");
            MethodHandle remover = MethodHandles.publicLookup()
                    .findVirtual(byEntity, "getRemover", MethodType.methodType(Entity.class));
            MethodHandle cause = MethodHandles.publicLookup().unreflect(type.getMethod("getCause"));
            plugin.getServer().getPluginManager().registerEvent(type, listener, EventPriority.LOW, (_, event) -> {
                try {
                    if (check.denies(((EntityEvent) event).getEntity(),
                            byEntity.isInstance(event) ? (Entity) remover.invoke(event) : null,
                            cause.invoke(event).toString().equals("EXPLOSION"))) {
                        ((Cancellable) event).setCancelled(true);
                    }
                } catch (Throwable e) {
                    throw new EventException(e);
                }
            }, plugin, true);
        } catch (ClassNotFoundException _) {
            // 这个版本没有坐垫。
        } catch (ReflectiveOperationException e) {
            plugin.getSLF4JLogger().warn("这个版本的坐垫不受保护", e);
        }
    }

    @FunctionalInterface
    interface BreakCheck {

        boolean denies(Entity broken, @Nullable Entity remover, boolean isExplosion);
    }
}
