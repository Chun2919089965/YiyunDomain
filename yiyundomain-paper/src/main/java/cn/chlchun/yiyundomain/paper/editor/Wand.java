/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.config.ItemSource;
import cn.chlchun.yiyundomain.paper.config.Settings;
import cn.chlchun.yiyundomain.paper.craftengine.CraftEngineBridge;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.ui.Lines;
import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 圈地工具：配置里写的那种物品，默认是普通的金锄头。玩家自己准备，不需要领取，也没有特殊标记。
public final class Wand {

    private static final int LORE_WIDTH = 60;

    private final Supplier<Settings> settings;
    private final CraftEngineBridge craftEngine;
    /// 上次解析的配置。每 2 tick 就要为每名玩家检查一次，不重复解析。
    private volatile @Nullable Parsed parsed;

    private record Parsed(String text, ItemSource source) {
    }

    public Wand(Supplier<Settings> settings, CraftEngineBridge craftEngine) {
        this.settings = settings;
        this.craftEngine = craftEngine;
    }

    private ItemSource source() {
        String text = settings.get().main().claim().tool().material();
        Parsed last = parsed;
        if (last == null || !last.text().equals(text)) {
            last = new Parsed(text, Objects.requireNonNull(ItemSource.parse(text)));
            parsed = last;
        }
        return last.source();
    }

    /// 带说明的一把，给管理员用。
    ItemStack create(Messages messages, Player player) {
        ItemSource source = source();
        ItemStack made = source.custom() == null ? null : craftEngine.create(source.custom(), player);
        ItemStack item = made == null ? ItemStack.of(source.material()) : made;
        item.editMeta(meta -> meta.lore(Lines.wrap(messages.render(player, text("wand.lore")), LORE_WIDTH).stream()
                .map(line -> line.decoration(TextDecoration.ITALIC, false)).toList()));
        return item;
    }

    /// 是不是圈地工具。原版物品改过外观的不算，那多半是别的插件的道具。
    public boolean is(ItemStack item) {
        if (item.isEmpty()) {
            return false;
        }
        ItemSource source = source();
        if (source.custom() != null) {
            return source.custom().equals(craftEngine.id(item));
        }
        return item.getType() == source.material() && !item.hasData(DataComponentTypes.CUSTOM_MODEL_DATA)
                && !item.isDataOverridden(DataComponentTypes.ITEM_MODEL) && craftEngine.id(item) == null;
    }

    /// 正拿在手里，并且能用它做点什么。不能圈地的玩家手里的金锄头就是一把锄头。
    public boolean isHeldBy(Player player, PlayerSession session) {
        return is(player.getInventory().getItemInMainHand())
                && (player.hasPermission(Permissions.CREATE) || session.editor().active() != null || session.editor().visibleRegions() != null);
    }

    boolean isCarriedBy(Player player) {
        return Arrays.stream(player.getInventory().getContents()).anyMatch(item -> item != null && is(item));
    }

    /// 它叫什么，用在"拿着……"这样的提示里。
    ///
    /// @param viewer 看到提示的玩家；控制台为空
    public Component name(@Nullable Player viewer) {
        ItemSource source = source();
        if (source.custom() == null) {
            return Component.translatable(source.material().translationKey());
        }
        ItemStack made = viewer == null ? null : craftEngine.create(source.custom(), viewer);
        return made == null ? Component.text(source.custom()) : made.effectiveName();
    }
}
