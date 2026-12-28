/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.testing;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.lang.reflect.Proxy;
import org.bukkit.Keyed;
import org.bukkit.Registry;
import org.bukkit.block.BlockType;
import org.bukkit.inventory.ItemType;

/// 不启动服务端时，为配置测试提供区分方块和物品的注册表替身。
public final class NoServerRegistries implements RegistryAccess {

    @Override
    @Deprecated
    public <T extends Keyed> Registry<T> getRegistry(Class<T> type) {
        return registry(type);
    }

    @Override
    public <T extends Keyed> Registry<T> getRegistry(RegistryKey<T> key) {
        return registry(key == RegistryKey.BLOCK ? BlockType.class : ItemType.class);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Keyed> Registry<T> registry(Class<?> entry) {
        return (Registry<T>) stub(Registry.class, entry);
    }

    private static Object stub(Class<?> type, Class<?> entry) {
        return Proxy.newProxyInstance(NoServerRegistries.class.getClassLoader(), new Class<?>[] {type}, (_, method, _) ->
                switch (method.getName()) {
                    case "get" -> stub(entry, entry);
                    case "isAir" -> false;
                    case "hashCode" -> 0;
                    case "toString" -> type.getSimpleName();
                    default -> null;
                });
    }
}
