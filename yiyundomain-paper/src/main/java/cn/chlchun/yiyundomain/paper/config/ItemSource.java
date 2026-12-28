/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 配置里写的物品：原版材料，或者 CraftEngine 物品 `craftengine:命名空间:名称`。
///
/// @param material 原版材料；自定义物品不存在时也用它显示
/// @param custom   CraftEngine 物品的 ID；原版物品为空
public record ItemSource(Material material, @Nullable String custom) {

    /// 自定义物品的前缀。领地图标等以文本保存的物品也用这个写法。
    public static final String CUSTOM = "craftengine:";

    /// @return 写法不对、没有这种物品或者是空气时为空。自定义物品要等 CraftEngine 加载完才知道有没有，这里只检查写法
    public static @Nullable ItemSource parse(String text) {
        if (text.startsWith(CUSTOM)) {
            String id = text.substring(CUSTOM.length());
            return id.indexOf(':') > 0 && NamespacedKey.fromString(id) != null ? new ItemSource(Material.PAPER, id) : null;
        }
        Material material = Material.matchMaterial(text);
        return material == null || material == Material.AIR || !material.isItem() ? null : new ItemSource(material, null);
    }

    public ItemStack create(CustomItems items) {
        ItemStack icon = custom == null ? null : items.icon(custom);
        return icon == null ? ItemStack.of(material) : icon;
    }
}
