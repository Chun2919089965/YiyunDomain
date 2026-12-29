/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.CustomItems;
import cn.chlchun.yiyundomain.paper.protection.Guard;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 其余代码使用 CraftEngine 的唯一入口，签名里没有 CraftEngine 的类型。
public interface CraftEngineBridge {

    FlagKey FURNITURE = FlagKey.builtin("interact.furniture");

    /// 只在装了 CraftEngine 时注册，否则权限页里会多出一个没有用处的选项。
    FlagSpec FURNITURE_FLAG = FlagSpec.privilege(FURNITURE).parent(FlagKey.builtin("interact")).defaultValue(false)
            .visibility(FlagVisibility.ADVANCED).build();

    CraftEngineBridge ABSENT = new CraftEngineBridge() {
    };

    static boolean isInstalled() {
        return Bukkit.getPluginManager().isPluginEnabled("CraftEngine");
    }

    static CraftEngineBridge create(YiyunDomainPlatform platform) {
        if (!isInstalled()) {
            return ABSENT;
        }
        try {
            return new CraftEngineHook(platform);
        } catch (LinkageError e) {
            unsupported(platform, e);
            return ABSENT;
        }
    }

    static void unsupported(YiyunDomainPlatform platform, Throwable error) {
        platform.plugin().getSLF4JLogger().error("无法对接这个版本的 CraftEngine（支持 26.12），它的家具、方块和物品没有受到保护！", error);
    }

    /// @param guard 用来保护家具和自定义方块；服主关掉这个保护模块时为空
    default boolean start(@Nullable Guard guard) {
        return false;
    }

    /// 玩家看到的自定义物品。
    default CustomItems items(Player viewer) {
        return CustomItems.NONE;
    }

    /// 真正的自定义物品，玩家自己得到的和它一样；没有这个物品时为空。
    default @Nullable ItemStack create(String id, Player player) {
        return null;
    }

    /// 自定义物品的 ID，例如 `default:topaz`；不是自定义物品时为空。
    default @Nullable String id(ItemStack item) {
        return null;
    }

    /// 自定义方块里的作物，收割和播种按农业权限检查。
    default boolean isCrop(Block block) {
        return false;
    }

    /// 自定义生物的 ID；不是自定义生物时为空。
    default @Nullable String id(Entity entity) {
        return null;
    }
}
