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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.key.Key;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

/// `ui/dialog/<页面>.yml`。
///
/// @param body    页首内容的顺序：`info` 是页面自己的信息，其余是附加的文字和插图
/// @param infoIcon 页首信息左边显示页面的图标
/// @param first   排在列表前面的按钮
/// @param iconsOnly 按钮只显示图标，名称放进悬停提示
/// @param buttons 对单个按钮的改动
record DialogLayout(int columns, int buttonWidth, int bodyWidth, int pageSize, boolean iconsOnly, boolean closeWithEscape,
                    @Nullable String title, List<Body> body, boolean infoIcon, List<String> first, Set<String> hidden,
                    Map<String, ButtonLook> buttons, Map<String, ButtonLook> inputs) {

    sealed interface Body {
        record Info() implements Body {
        }

        record Text(String text) implements Body {
        }

        record Item(Look look) implements Body {
        }
    }

    /// @param icon `命名空间:图集/贴图`，例如 `minecraft:items/item/ender_pearl`，或 CraftEngine 物品 `craftengine:default:topaz`；空字符串表示不显示图标
    record ButtonLook(@Nullable String icon, @Nullable String label, @Nullable Integer width,
                      @Nullable List<UiTemplates.Line> tooltip, Map<String, ButtonLook> states) {
        static final ButtonLook NONE = new ButtonLook(null, null, null, null, Map.of());

        ButtonLook with(String state) {
            return states.getOrDefault(state, NONE).over(this);
        }

        ButtonLook with(String state, boolean blocked) {
            ButtonLook result = with(state);
            ButtonLook disabled = blocked ? states.get("blocked") : null;
            return disabled == null ? result : disabled.over(result);
        }

        /// 用 `base` 补上没有写的项。
        ButtonLook over(ButtonLook base) {
            return new ButtonLook(icon == null ? base.icon : icon, label == null ? base.label : label, width == null ? base.width : width,
                    tooltip == null ? base.tooltip : tooltip, states.isEmpty() ? base.states : states);
        }
    }

    /// @param keys 除了按钮以外的选项
    static KnownKeys withButtons(KnownKeys keys) {
        return keys.with("buttons", KnownKeys.each(KnownKeys.of("icon", "label", "width", "tooltip", "states", "extends")));
    }

    DialogLayout {
        body = List.copyOf(body);
        first = List.copyOf(first);
        buttons = Map.copyOf(buttons);
        inputs = Map.copyOf(inputs);
        hidden = Set.copyOf(hidden);
    }

    static DialogLayout load(String file, ConfigurationNode root) throws ConfigException {
        List<Body> body = new ArrayList<>();
        for (ConfigurationNode node : root.node("body").childrenList()) {
            if ("info".equals(node.getString())) {
                body.add(new Body.Info());
            } else if (!node.node("text").virtual()) {
                body.add(new Body.Text(node.node("text").getString("")));
            } else if (!node.node("item").virtual()) {
                Look look = Look.load(file, node.node("item"));
                if (look.material() == null) {
                    throw new ConfigException(file, ConfigFiles.path(node), "插图必须填写 material");
                }
                body.add(new Body.Item(look));
            } else {
                throw new ConfigException(file, ConfigFiles.path(node), "只能是 info、text 或 item");
            }
        }
        return new DialogLayout(range(file, root.node("columns"), 1, 12), range(file, root.node("button-width"), 20, 400),
                range(file, root.node("body-width"), 50, 600), range(file, root.node("page-size"), 1, 100),
                root.node("icons-only").getBoolean(), root.node("close-with-escape").getBoolean(true), root.node("title").getString(), body,
                root.node("info-icon").getBoolean(true), root.node("first").childrenList().stream().map(node -> node.getString("")).toList(),
                ChestLayout.hidden(root), buttons(file, root), looks(file, root.node("inputs")));
    }

    static Map<String, ButtonLook> buttons(String file, ConfigurationNode root) throws ConfigException {
        return looks(file, root.node("buttons"));
    }

    private static Map<String, ButtonLook> looks(String file, ConfigurationNode section) throws ConfigException {
        Map<String, ButtonLook> buttons = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : section.childrenMap().entrySet()) {
            ConfigurationNode node = entry.getValue();
            String icon = node.node("icon").getString();
            if (icon != null && !icon.isEmpty() && !validIcon(icon)) {
                throw new ConfigException(file, ConfigFiles.path(node.node("icon")), "格式是 命名空间:图集/贴图，或 craftengine:命名空间:物品");
            }
            buttons.put(entry.getKey().toString(), new ButtonLook(icon, node.node("label").getString(),
                    node.node("width").virtual() ? null : range(file, node.node("width"), 20, 400),
                    UiTemplates.lines(file, node.node("tooltip")), Map.copyOf(looks(file, node.node("states")))));
        }
        return buttons;
    }

    private static boolean validIcon(String icon) {
        if (icon.startsWith(ItemSource.CUSTOM)) { return ItemSource.parse(icon) != null; }
        int colon = icon.indexOf(':');
        int slash = icon.indexOf('/');
        return colon > 0 && slash > colon + 1 && slash < icon.length() - 1
                && Key.parseable(icon.substring(0, slash)) && Key.parseable(icon.substring(slash + 1));
    }

    private static int range(String file, ConfigurationNode node, int min, int max) throws ConfigException {
        int value = ConfigFiles.map(file, node, Integer.class);
        if (value < min || value > max) {
            throw new ConfigException(file, ConfigFiles.path(node), "必须在 " + min + " 到 " + max + " 之间");
        }
        return value;
    }
}
