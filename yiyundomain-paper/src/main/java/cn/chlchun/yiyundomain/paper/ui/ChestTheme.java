/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.KnownKeys;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

/// `ui/chest/theme.yml`：箱子界面的外观。
///
/// @param item        所有按钮共同的外观
/// @param frames      边框的配色，页面用 `frame` 选择一种
/// @param decorations 服主自己加的装饰格，布局里直接写它的符号
/// @param states      不同状态的外观
/// @param items       在所有页面都生效的元素外观，例如返回和翻页
record ChestTheme(Theme base, Look item, Map<String, Frame> frames, Map<Character, Look> decorations, Map<String, Look> states,
                  Map<String, Look> items, Lore lore) {

    static final String STANDARD = "default";

    static KnownKeys keys(ConfigurationNode defaults) {
        return KnownKeys.of(defaults).with("components", KnownKeys.each(Look.KEYS)).with("item", Look.KEYS).with("items", KnownKeys.each(Look.KEYS)).with("states", KnownKeys.each(Look.KEYS))
                .with("decorations", KnownKeys.each(Look.KEYS)).with("frames", KnownKeys.each(KnownKeys.of("border", "corner", "inner", "title")));
    }

    /// 一种边框。
    ///
    /// @param border 布局里的 `#`；为空时什么都不放，下面两项也一样
    /// @param corner 布局里的 `+`
    /// @param inner  内容区没有放东西的格子
    /// @param title  标题模板，用来放背景图；为空时直接显示页面的标题
    record Frame(@Nullable Look border, @Nullable Look corner, @Nullable Look inner, @Nullable String title) {
    }

    /// 物品描述的样式。每一项是写在行首的符号，折行后的下一行自动对齐。
    ///
    /// @param name     名称前的符号；有状态标记（✔、✘ 等）时用状态标记代替
    /// @param about    说明
    /// @param fact     数据，例如"大小  32 × 32"
    /// @param option   选项
    /// @param chosen   选中的选项
    /// @param hint     操作提示
    /// @param blocked  不能操作的原因
    /// @param sections 各段之间空一行
    /// @param width    每行最多多少个字符宽，一个汉字算两个
    record Lore(Component name, Component about, Component fact, Component option, Component chosen, Component hint, Component blocked,
                boolean sections, int width, int maxVisible) {

        private static Lore load(String file, ConfigurationNode node) throws ConfigException {
            int width = node.node("width").getInt(38);
            if (width < 16 || width > 100) {
                throw new ConfigException(file, ConfigFiles.path(node.node("width")), "必须在 16 到 100 之间");
            }
            int maxVisible = ConfigFiles.map(file, node.node("max-visible"), Integer.class);
            if (maxVisible < 3 || maxVisible > 20) {
                throw new ConfigException(file, ConfigFiles.path(node.node("max-visible")), "必须在 3 到 20 之间");
            }
            return new Lore(sign(node, "name"), sign(node, "about"), sign(node, "fact"), sign(node, "option"), sign(node, "chosen"),
                    sign(node, "hint"), sign(node, "blocked"), node.node("sections").getBoolean(true), width, maxVisible);
        }

        private static Component sign(ConfigurationNode node, String name) {
            return MiniMessage.miniMessage().deserialize(node.node(name).getString(""));
        }
    }

    ChestTheme {
        frames = Map.copyOf(frames);
        decorations = Map.copyOf(decorations);
        states = Map.copyOf(states);
        items = Map.copyOf(items);
    }

    static ChestTheme load(String file, ConfigurationNode root) throws ConfigException {
        Map<String, Frame> frames = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : root.node("frames").childrenMap().entrySet()) {
            ConfigurationNode node = entry.getValue();
            frames.put(entry.getKey().toString(), new Frame(border(file, node.node("border")), border(file, node.node("corner")),
                    node.node("inner").virtual() ? null : border(file, node.node("inner")), node.node("title").getString()));
        }
        if (!frames.containsKey(STANDARD)) {
            throw new ConfigException(file, "frames", "必须有一种叫 " + STANDARD + " 的边框");
        }
        Map<Character, Look> decorations = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : root.node("decorations").childrenMap().entrySet()) {
            String symbol = entry.getKey().toString();
            if (symbol.length() != 1 || ChestLayout.isReserved(symbol.charAt(0))) {
                throw new ConfigException(file, ConfigFiles.path(entry.getValue()),
                        "符号必须是一个字符，并且不能是 " + ChestLayout.RESERVED + " 之一: " + symbol);
            }
            decorations.put(symbol.charAt(0), pane(file, entry.getValue()));
        }
        return new ChestTheme(Theme.load(file, root, "window"), Look.load(file, root.node("item")), frames, decorations,
                looks(file, root.node("states")), looks(file, root.node("items")), Lore.load(file, root.node("lore")));
    }

    static Map<String, Look> looks(String file, ConfigurationNode node) throws ConfigException {
        Map<String, Look> looks = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : node.childrenMap().entrySet()) {
            looks.put(entry.getKey().toString(), Look.load(file, entry.getValue()));
        }
        return looks;
    }

    /// 写成空字符串时不放东西，例如已经有背景图。
    private static @Nullable Look border(String file, ConfigurationNode node) throws ConfigException {
        return "".equals(node.getString()) ? null : pane(file, node);
    }

    /// 装饰格可以只写物品名，例如 `CYAN_STAINED_GLASS_PANE`。
    private static Look pane(String file, ConfigurationNode node) throws ConfigException {
        Look look = node.isMap() ? Look.load(file, node) : Look.of(file, node);
        if (look.material() == null) {
            throw new ConfigException(file, ConfigFiles.path(node), "必须填写 material");
        }
        return look;
    }

    Frame frame(String name) {
        return Objects.requireNonNull(frames.get(name), name);
    }

    /// 没有这种状态时返回 [Look#NONE]。
    Look state(String state) {
        return states.getOrDefault(state, Look.NONE);
    }
}
