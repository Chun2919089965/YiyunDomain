/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import net.kyori.adventure.key.Key;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 其他插件提供的物品外观。
public interface CustomItems {

    /// 没有物品插件时使用。
    CustomItems NONE = new CustomItems() {
        @Override
        public @Nullable ItemStack icon(String id) {
            return null;
        }

        @Override
        public @Nullable Sprite sprite(String id) {
            return null;
        }
    };

    /// 只有外观的物品，不带原物品的名称、说明和功能；没有这个物品时为空。
    @Nullable ItemStack icon(String id);

    /// 能放进文字里的平面贴图；立体模型没有，为空。
    @Nullable Sprite sprite(String id);

    /// @param atlas   图集，例如 `minecraft:items`
    /// @param texture 贴图，例如 `default:item/topaz`
    record Sprite(Key atlas, Key texture) {
    }
}
