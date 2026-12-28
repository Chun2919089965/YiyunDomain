/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.config.ItemSource;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 选择领地图标：常用的直接点，也可以用手里的物品。
final class IconPage extends Page {

    private static final List<String> COMMON = List.of("grass_block", "oak_log", "cherry_leaves", "stone_bricks", "bricks",
            "quartz_pillar", "deepslate_tiles", "prismarine", "sandstone", "nether_bricks", "purpur_block", "copper_block", "iron_block",
            "gold_block", "diamond_block", "emerald_block", "amethyst_block", "crafting_table", "furnace", "anvil", "enchanting_table",
            "bookshelf", "bell", "lantern", "campfire", "hay_block", "wheat", "carrot", "apple", "honeycomb", "cookie", "cake",
            "fishing_rod", "iron_sword", "bow", "trident", "minecart", "oak_boat", "saddle", "redstone", "ender_pearl", "nether_star",
            "sunflower", "poppy", "pumpkin");

    /// 选好以后做什么，包括返回；用默认图标时物品为空。
    private final BiConsumer<View, @Nullable String> chosen;

    IconPage(BiConsumer<View, @Nullable String> chosen) {
        this.chosen = chosen;
    }

    @Override
    public String id() {
        return "icons";
    }

    @Override
    public Screen render(View view) {
        Screen.Builder screen = Screen.of(this, text("ui.icons.title"), Icons.APPEARANCE).list(Component.empty());
        for (String item : COMMON) {
            screen.entry("icon_" + item, Icon.of("minecraft:" + item), Component.translatable("item.minecraft." + item,
                    Component.translatable("block.minecraft." + item))).hint(text("ui.hint.choose")).on((v, _) -> choose(v, "minecraft:" + item));
        }
        screen.button("hand", Icons.EDIT).desc().on((v, _) -> v.act((platform, player) -> {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (held.isEmpty()) {
                v.fail(text("ui.icons.hand.empty"));
            } else {
                String custom = platform.craftEngine().id(held);
                choose(v, custom == null ? held.getType().getKey().asString() : ItemSource.CUSTOM + custom);
            }
        }));
        screen.button("standard", Icons.RESET).on((v, _) -> choose(v, null));
        return screen.build();
    }

    private void choose(View view, @Nullable String item) {
        chosen.accept(view, item);
    }
}
