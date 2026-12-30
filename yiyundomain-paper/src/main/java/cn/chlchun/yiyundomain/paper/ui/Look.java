/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.ItemSource;
import cn.chlchun.yiyundomain.paper.config.KnownKeys;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.key.Key;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.serialize.SerializationException;

/// 布局文件里对一个元素外观的改动，没有写的项使用默认外观。
///
/// @param states 不同状态的外观，例如 `allow`、`deny`、`inherit`
record Look(
        @Nullable ItemSource material,
        @Nullable Key itemModel,
        List<Float> modelNumbers,
        List<String> modelStrings,
        List<Boolean> modelFlags,
        @Nullable Key tooltipStyle,
        @Nullable Boolean hideTooltip,
        @Nullable Boolean glint,
        @Nullable Integer amount,
        @Nullable String head,
        @Nullable String name,
        @Nullable List<UiTemplates.Line> lore,
        @Nullable Key sound,
        Map<String, Look> states) {

    /// 一个物品可以写哪些选项。
    static final KnownKeys KEYS = KnownKeys.of("material", "item-model", "custom-model-data", "tooltip-style", "hide-tooltip", "glint",
            "amount", "head", "name", "lore", "sound", "states", "extends", "type", "slot", "slots", "symbol", "priority", "source", "actions", "visible-when", "conditions");

    static final Look NONE = new Look(null, null, List.of(), List.of(), List.of(), null, null, null, null, null, null,
            null, null, Map.of());

    Look {
        modelNumbers = List.copyOf(modelNumbers);
        modelStrings = List.copyOf(modelStrings);
        modelFlags = List.copyOf(modelFlags);
        lore = lore == null ? null : List.copyOf(lore);
        states = Map.copyOf(states);
    }

    static Look load(String file, ConfigurationNode node) throws ConfigException {
        if (node.virtual()) {
            return NONE;
        }
        Map<String, Look> states = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> state : node.node("states").childrenMap().entrySet()) {
            states.put(state.getKey().toString(), load(file, state.getValue()));
        }
        ConfigurationNode model = node.node("custom-model-data");
        ItemSource item = item(file, node.node("material"));
        try {
            // 只写一个数字也可以。
            List<Float> numbers = model.rawScalar() instanceof Number number ? List.of(number.floatValue())
                    : model.node("floats").getList(Float.class, List.of());
            return new Look(item, key(file, node.node("item-model")), numbers,
                    model.node("strings").getList(String.class, List.of()), model.node("flags").getList(Boolean.class, List.of()),
                    key(file, node.node("tooltip-style")), node.node("hide-tooltip").get(Boolean.class),
                    node.node("glint").get(Boolean.class), node.node("amount").get(Integer.class),
                    node.node("head").getString(), node.node("name").getString(),
                    UiTemplates.lines(file, node.node("lore")),
                    key(file, node.node("sound")), states);
        } catch (SerializationException e) {
            throw new ConfigException(file, ConfigFiles.path(node), String.valueOf(e.rawMessage()));
        }
    }

    /// 只写了物品名。
    static Look of(String file, ConfigurationNode node) throws ConfigException {
        return new Look(item(file, node), null, List.of(), List.of(), List.of(), null, null, null, null, null, null, null, null, Map.of());
    }

    static @Nullable ItemSource item(String file, ConfigurationNode node) throws ConfigException {
        String material = node.getString();
        if ("@icon".equals(material)) { return null; }
        ItemSource item = material == null ? null : ItemSource.parse(material);
        if (material != null && item == null) {
            throw new ConfigException(file, ConfigFiles.path(node), "没有这种物品: " + material);
        }
        return item;
    }

    static @Nullable Key key(String file, ConfigurationNode node) throws ConfigException {
        String text = node.getString();
        if (text == null) {
            return null;
        }
        if (!Key.parseable(text)) {
            throw new ConfigException(file, ConfigFiles.path(node), "不是合法的资源 ID: " + text);
        }
        return Key.key(text);
    }

    /// 叠加某个状态的外观。
    Look with(String state) {
        Look over = states.get(state);
        return over == null ? this : over.over(this);
    }

    Look with(String state, boolean blocked) {
        Look result = with(state);
        Look disabled = blocked ? states.get("blocked") : null;
        return disabled == null ? result : disabled.over(result);
    }

    /// 用 `base` 补上没有写的项。
    Look over(Look base) {
        return new Look(material == null ? base.material : material, itemModel == null ? base.itemModel : itemModel,
                modelNumbers.isEmpty() ? base.modelNumbers : modelNumbers,
                modelStrings.isEmpty() ? base.modelStrings : modelStrings,
                modelFlags.isEmpty() ? base.modelFlags : modelFlags,
                tooltipStyle == null ? base.tooltipStyle : tooltipStyle,
                hideTooltip == null ? base.hideTooltip : hideTooltip, glint == null ? base.glint : glint,
                amount == null ? base.amount : amount, head == null ? base.head : head, name == null ? base.name : name,
                lore == null ? base.lore : lore, sound == null ? base.sound : sound, states.isEmpty() ? base.states : states);
    }
}
