/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.bukkit.entity.Entity;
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
