/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.CustomItems;
import cn.chlchun.yiyundomain.paper.config.ItemSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.object.ObjectContents;
import org.jspecify.annotations.Nullable;

/// 渲染时的上下文：主题、玩家的语言。
///
/// @param items CraftEngine 物品
record Paint(Theme theme, Locale locale, CustomItems items, UiTexts texts, Map<String, Component> variables, TagResolver extensions) {
    Paint(Theme theme, Locale locale, CustomItems items, UiTexts texts, Map<String, Component> variables) {
        this(theme, locale, items, texts, variables, TagResolver.empty());
    }

    /// 物品对应的贴图，对话框里用它显示原版图标。
    private static final Map<String, String> SPRITES = vanillaSprites();

    private static Map<String, String> vanillaSprites() {
        Map<String, String> sprites = new HashMap<>();
        try (InputStream input = Objects.requireNonNull(Paint.class.getResourceAsStream("/ui/sprites.txt"))) {
            new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().forEach(line -> {
                int equals = line.indexOf('=');
                sprites.put(line.substring(0, equals), line.substring(equals + 1));
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(sprites);
    }

    Component translate(Component component) {
        return texts.renderer().render(component, locale);
    }

    Paint page(Screen screen, int page, int pages) {
        var values = new HashMap<>(screen.arguments());
        values.putAll(variables);
        values.put("page", Component.text(page + 1));
        values.put("pages", Component.text(pages));
        values.put("has_previous", Component.text(page > 0));
        values.put("has_next", Component.text(page + 1 < pages));
        if (screen.entries() != null) {
            values.put("entry_count", Component.text(screen.entries().size()));
            values.put("empty", Component.text(screen.entries().isEmpty()));
        }
        indexed(values, "info", screen.info().stream().map(Screen.Line::text).toList());
        return new Paint(theme, locale, items, texts, Map.copyOf(values), extensions);
    }

    Paint element(Element element, String state, Form form) {
        var values = new HashMap<>(variables);
        values.put("id", Component.text(element.id()));
        values.put("state", Component.text(state));
        if (!state.isEmpty() && state.matches("[a-z0-9_]+")) { values.put("is_" + state, Component.text(true)); }
        indexed(values, "about", element.about());
        indexed(values, "fact", element.facts());
        if (element instanceof Element.Field field) { values.put("value", form.display(field)); }
        if (element instanceof Element.Button button) {
            indexed(values, "hint", button.hints());
            values.put("blocked", Component.text(button.blocked() != null));
            if (button.blocked() != null) { values.put("reason", button.blocked()); }
        }
        values.putAll(element.arguments());
        return new Paint(theme, locale, items, texts, Map.copyOf(values), extensions);
    }

    private static void indexed(Map<String, Component> values, String key, List<Component> lines) {
        for (int index = 0; index < lines.size(); index++) { values.put(key + "_" + (index + 1), lines.get(index)); }
    }

    List<Component> lines(List<UiTemplates.Line> lines, Screen screen, Component label, List<Component> defaults) {
        List<Component> result = new ArrayList<>();
        for (var line : lines) {
            if (!line.visible(variables)) { continue; }
            if (line.text().equals("<lines>")) { result.addAll(defaults); }
            else { result.add(template(line.text(), screen, label)); }
        }
        return result;
    }

    List<Component> tooltip(@Nullable List<UiTemplates.Line> lines, Screen screen, Element.@Nullable Button button, Component label) {
        if (button == null) { return lines == null ? List.of() : lines(lines, screen, label, List.of()); }
        List<Component> options = new ArrayList<>();
        var choices = button.options();
        if (choices != null) {
            for (int index = choices.start(8); index < choices.end(8); index++) {
                options.add(line(choices.labels().get(index), index == choices.selected() ? "primary" : "muted"));
            }
        }
        var defaults = new ArrayList<>(button.about());
        defaults.addAll(options);
        defaults.addAll(button.facts());
        defaults.addAll(button.hints());
        if (lines == null) { return defaults; }
        List<Component> result = new ArrayList<>();
        for (var row : lines) {
            if (!row.visible(variables)) { continue; }
            switch (row.text()) {
                case "<lines>" -> result.addAll(defaults);
                case "<about>" -> result.addAll(button.about());
                case "<options>" -> result.addAll(options);
                case "<facts>" -> result.addAll(button.facts());
                case "<hints>" -> result.addAll(button.hints());
                default -> result.add(template(row.text(), screen, label));
            }
        }
        return result;
    }

    /// 翻译并去掉物品名称默认的斜体。
    Component line(Component component, String color) {
        return translate(component).colorIfAbsent(theme.color(color)).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /// 图标是哪种物品；写错或者已经没有这种物品时为空。
    @Nullable ItemSource source(Icon icon) {
        return icon.name() != null ? theme.icon(icon.name()) : ItemSource.parse(icon.item() == null ? "minecraft:player_head" : icon.item());
    }

    /// 文字前的图标；没有对应贴图时为空。
    Component sprite(Icon icon) {
        if (icon.dialog() != null) {
            return icon.dialog().isEmpty() ? Component.empty() : sprite(icon.dialog());
        }
        if (icon.head() != null) {
            return Component.object(ObjectContents.playerHead(icon.head())).append(Component.space());
        }
        ItemSource source = source(icon);
        if (source == null) {
            return Component.empty();
        }
        if (source.custom() != null) {
            CustomItems.Sprite custom = items.sprite(source.custom());
            return custom == null ? Component.empty() : sprite(custom.atlas(), custom.texture());
        }
        String sprite = SPRITES.get(source.material().getKey().getKey());
        if (sprite == null) {
            return Component.empty();
        }
        int colon = sprite.indexOf(':');
        return sprite(Key.key("minecraft", sprite.substring(0, colon)), Key.key("minecraft", sprite.substring(colon + 1)));
    }

    /// 服主在布局里指定的图标：CraftEngine 物品，或者 `命名空间:图集/贴图`，和 Dominion 的写法相同。
    /// 贴图也可以带自己的命名空间：`minecraft:items/myserver:item/menu`。
    Component sprite(String path) {
        if (path.startsWith(ItemSource.CUSTOM)) {
            return sprite(Icon.of(path));
        }
        int colon = path.indexOf(':');
        int slash = path.indexOf('/', colon);
        String namespace = path.substring(0, colon);
        String sprite = path.substring(slash + 1);
        return sprite(Key.key(namespace, path.substring(colon + 1, slash)), sprite.indexOf(':') >= 0 ? Key.key(sprite) : Key.key(namespace, sprite));
    }

    private static Component sprite(Key atlas, Key texture) {
        return Component.object(ObjectContents.sprite(atlas, texture)).color(NamedTextColor.WHITE).append(Component.space());
    }

    /// 服主写的模板，`<label>` 和页面的参数可以作为占位符。
    Component template(String source, Screen screen, Component label) {
        return template(source, screen, label, screen.title());
    }

    /// @param title `<title>` 换成什么
    Component template(String source, Screen screen, Component label, Component title) {
        TagResolver.Builder tags = TagResolver.builder();
        variables.forEach((name, value) -> {
            if (source.contains("<" + name + ">")) { tags.tag(name, Tag.selfClosingInserting(translate(value))); }
        });
        if (source.contains("<label>")) { tags.tag("label", Tag.selfClosingInserting(translate(label))); }
        if (source.contains("<title>")) { tags.tag("title", Tag.selfClosingInserting(translate(title))); }
        return MiniMessage.miniMessage().deserialize(source, extensions, tags.build());
    }
}
