/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.ItemSource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.spongepowered.configurate.ConfigurationNode;

/// 一套界面的配色、音效、状态标记和图标。箱子和对话框各有一份，互不影响：`ui/chest/theme.yml` 和 `ui/dialog/theme.yml`。
record Theme(Map<String, TextColor> colors, Map<String, Key> sounds, float volume, Map<String, String> marks, Map<String, ItemSource> icons) {

    private static final List<String> COLORS = List.of("title", "label", "text", "muted", "accent", "primary", "danger",
            "good", "bad", "blocked");

    /// @param extra 只有这套界面才有的颜色
    static Theme load(String file, ConfigurationNode root, String... extra) throws ConfigException {
        Map<String, TextColor> colors = new HashMap<>();
        for (String name : Stream.concat(COLORS.stream(), Stream.of(extra)).toList()) {
            ConfigurationNode node = root.node("colors", name);
            String text = node.getString("");
            TextColor color = text.startsWith("#") ? TextColor.fromHexString(text) : NamedTextColor.NAMES.value(text);
            if (color == null) {
                throw new ConfigException(file, ConfigFiles.path(node), "不是合法的颜色: " + text);
            }
            colors.put(name, color);
        }
        Map<String, Key> sounds = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : root.node("sounds").childrenMap().entrySet()) {
            if (!entry.getValue().getString("").isBlank()) {
                sounds.put(entry.getKey().toString(), Objects.requireNonNull(Look.key(file, entry.getValue())));
            }
        }
        Map<String, String> marks = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : root.node("marks").childrenMap().entrySet()) {
            marks.put(entry.getKey().toString(), entry.getValue().getString(""));
        }
        Map<String, ItemSource> icons = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : root.node("icons").childrenMap().entrySet()) {
            ItemSource item = Look.item(file, entry.getValue());
            if (item == null) {
                throw new ConfigException(file, ConfigFiles.path(entry.getValue()), "必须是一种物品");
            }
            icons.put(entry.getKey().toString(), item);
        }
        return new Theme(Map.copyOf(colors), Map.copyOf(sounds), (float) root.node("volume").getDouble(0.5), Map.copyOf(marks), Map.copyOf(icons));
    }

    ItemSource icon(String name) {
        return Objects.requireNonNull(icons.get(name), name);
    }

    TextColor color(String name) {
        return Objects.requireNonNull(colors.get(name), name);
    }

    /// 状态的文字标记，例如 `✔`：不只靠颜色区分。
    Component mark(String state) {
        String mark = marks.getOrDefault(state, "");
        if (mark.isEmpty()) {
            return Component.empty();
        }
        String color = switch (state) {
            case "allow", "allowed", "on" -> "good";
            case "deny", "denied", "warning" -> "bad";
            case "selected", "unread", "pending", "active", "partial", "north", "south", "west", "east", "northeast", "southeast", "southwest",
                 "northwest" -> "accent";
            default -> "muted";
        };
        return Component.text(mark + " ", color(color));
    }
}
