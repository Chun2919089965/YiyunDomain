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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.key.Key;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

record DialogLayout(int columns, int buttonWidth, int bodyWidth, boolean iconsOnly, boolean closeWithEscape,
                    String title, List<Body> body, Map<String, Control> buttons, Map<String, Field> inputs,
                    @Nullable Listing list, Map<String, ButtonLook> navigation, Map<String, DialogLayout> variants) {
    enum Type { BUTTON, CUSTOM, EXTENSIONS }
    enum Widget { AUTO, TEXT, MULTILINE, NUMBER, SLIDER, AMOUNT, CHOICE, TOGGLE }
    enum Position { BEFORE_LIST, AFTER_LIST }
    record Control(Type type, Position position, UiCondition condition, ButtonLook look, List<String> actions) { }
    record Field(Widget type, @Nullable String label, @Nullable String description, @Nullable Integer width,
                 int rows, int height, boolean readOnly, @Nullable String initial, Map<String, String> options) { }
    record Listing(int pageSize, Control entry, Map<String, ButtonLook> templates, List<UiTemplates.Line> empty) {
        ButtonLook template(String id) {
            if (templates.containsKey(id)) { return templates.get(id); }
            for (var pair : templates.entrySet()) {
                String key = pair.getKey();
                if (key.endsWith("*") && id.startsWith(key.substring(0, key.length() - 1))) { return pair.getValue(); }
            }
            return ButtonLook.NONE;
        }
    }
    sealed interface Body {
        UiCondition condition();
        record Info(UiCondition condition, boolean icon, List<UiTemplates.Line> lines) implements Body { }
        record Text(UiCondition condition, String text) implements Body { }
        record Item(UiCondition condition, Look look, int width, int height, @Nullable String description) implements Body { }
    }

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

    private static final KnownKeys STYLE = KnownKeys.of("icon", "label", "width", "tooltip", "states", "extends");
    private static final KnownKeys CONTROL = STYLE.with("type", KnownKeys.ANY).with("actions", KnownKeys.ANY)
            .with("visible-when", KnownKeys.ANY).with("conditions", KnownKeys.ANY).with("position", KnownKeys.ANY);
    private static final KnownKeys PAGE = KnownKeys.of("title", "body")
            .with("layout", KnownKeys.of("columns", "button-width", "body-width", "icons-only", "close-with-escape"))
            .with("buttons", KnownKeys.each(CONTROL)).with("navigation", KnownKeys.each(STYLE))
            .with("inputs", KnownKeys.each(KnownKeys.of("type", "label", "description", "width", "rows", "height", "read-only", "initial", "options", "extends")))
            .with("list", KnownKeys.of("source", "page-size", "empty").with("entry", CONTROL).with("templates", KnownKeys.each(STYLE)));
    static final KnownKeys KEYS = PAGE.with("type", KnownKeys.ANY).with("texts", KnownKeys.ANY).with("variants", KnownKeys.each(PAGE));

    DialogLayout variant(String name) { return variants.getOrDefault(name, this); }

    boolean initialize(Screen screen, Form form) {
        boolean refresh = false;
        for (var element : screen.elements()) {
            if (!(element instanceof Element.Field field)) { continue; }
            var style = inputs.get(field.id());
            if (style != null && !style.readOnly() && form.initial(field, style.initial())
                    && (field.id().equals("query") || field.id().equals("range"))) { refresh = true; }
        }
        return refresh;
    }

    static DialogLayout load(String file, ConfigurationNode root, ConfigurationNode components) throws ConfigException {
        KEYS.validateSections(file, root);
        for (String key : List.of("first", "hidden", "extras", "columns", "button-width", "body-width", "page-size", "icons-only", "info-icon", "close-with-escape")) {
            if (!root.node(key).virtual()) { throw new ConfigException(file, key, "旧对话框布局不兼容，请重新导出 beta.9 页面"); }
        }
        var variantNodes = root.node("variants").childrenMap();
        Map<String, DialogLayout> variants = new LinkedHashMap<>();
        for (var entry : variantNodes.entrySet()) {
            var node = entry.getValue();
            if (!node.node("variants").virtual()) { throw new ConfigException(file, ConfigFiles.path(node), "页面形态不能嵌套"); }
            var merged = node.copy();
            for (String key : List.of("layout", "title", "body", "inputs", "buttons", "list", "navigation")) {
                if (key.equals("layout") || merged.node(key).virtual()) { ConfigFiles.fill(merged.node(key), root.node(key)); }
            }
            try {
                variants.put(entry.getKey().toString(), parse(file, merged, components, Map.of()));
            } catch (ConfigException error) {
                throw error.under(ConfigFiles.path(node));
            }
        }
        return parse(file, root.copy(), components, Collections.unmodifiableMap(variants));
    }

    private static DialogLayout parse(String file, ConfigurationNode root, ConfigurationNode components,
                                      Map<String, DialogLayout> variants) throws ConfigException {
        List<Body> body = new ArrayList<>();
        if (!root.node("body").virtual() && !root.node("body").isList()) { throw new ConfigException(file, "body", "正文必须是列表"); }
        for (var part : root.node("body").childrenList()) {
            var condition = UiCondition.load(file, part);
            switch (part.node("type").getString("")) {
                case "INFO" -> body.add(new Body.Info(condition, bool(file, part, "icon", true), lines(file, part.node("lines"), "<info>")));
                case "TEXT" -> body.add(new Body.Text(condition, ConfigFiles.map(file, part.node("text"), String.class)));
                case "ITEM" -> {
                    var item = Look.load(file, part);
                    if (item.material() == null) { throw new ConfigException(file, ConfigFiles.path(part), "插图必须填写 material"); }
                    body.add(new Body.Item(condition, item, integer(file, part, "width", 16, 1, 256),
                            integer(file, part, "height", 16, 1, 256), part.node("description").getString()));
                }
                default -> throw new ConfigException(file, ConfigFiles.path(part), "正文类型必须是 INFO、TEXT 或 ITEM");
            }
        }
        UiTemplates.inherit(file, root.node("buttons"), components);
        UiTemplates.inherit(file, root.node("inputs"), components);
        UiTemplates.inherit(file, root.node("navigation"), components);
        Map<String, Control> controls = new LinkedHashMap<>();
        for (var pair : root.node("buttons").childrenMap().entrySet()) {
            String id = pair.getKey().toString();
            if (!id.matches("[a-z0-9_.-]{1,64}")) { throw new ConfigException(file, "buttons." + id, "无效按钮 ID"); }
            controls.put(id, control(file, pair.getValue()));
        }
        Map<String, Field> fields = new LinkedHashMap<>();
        for (var pair : root.node("inputs").childrenMap().entrySet()) {
            var node = pair.getValue();
            Map<String, String> options = new HashMap<>();
            if (!node.node("options").virtual() && !node.node("options").isMap()) { throw new ConfigException(file, ConfigFiles.path(node), "选项必须是映射"); }
            for (var option : node.node("options").childrenMap().entrySet()) {
                options.put(option.getKey().toString(), ConfigFiles.map(file, option.getValue(), String.class));
            }
            fields.put(pair.getKey().toString(), new Field(kind(file, node.node("type"), Widget.AUTO), node.node("label").getString(),
                    node.node("description").getString(), width(file, node), integer(file, node, "rows", 4, 1, 20),
                    integer(file, node, "height", 60, 8, 512), bool(file, node, "read-only", false), node.node("initial").getString(), Map.copyOf(options)));
        }
        var layout = root.node("layout");
        return new DialogLayout(integer(file, layout, "columns", 2, 1, 12), integer(file, layout, "button-width", 150, 20, 400),
                integer(file, layout, "body-width", 310, 50, 600), bool(file, layout, "icons-only", false),
                bool(file, layout, "close-with-escape", true), root.node("title").getString("<title>"), List.copyOf(body),
                Collections.unmodifiableMap(controls), Collections.unmodifiableMap(fields), listing(file, root.node("list"), components),
                looks(file, root.node("navigation")), variants);
    }

    private static @Nullable Listing listing(String file, ConfigurationNode node, ConfigurationNode components) throws ConfigException {
        if (node.virtual()) { return null; }
        if (!node.node("source").getString("entries").equals("entries") || !node.node("entry").isMap()) {
            throw new ConfigException(file, "list", "列表需要 entries 数据源和 entry 模板");
        }
        UiTemplates.component(file, node.node("entry"), components);
        UiTemplates.inherit(file, node.node("templates"), components);
        Control entry = control(file, node.node("entry"));
        if (entry.type() != Type.BUTTON || !entry.condition().equals(UiCondition.ALWAYS)) {
            throw new ConfigException(file, "list.entry", "列表条目必须为业务按钮，请通过业务筛选器过滤数据");
        }
        return new Listing(integer(file, node, "page-size", 16, 1, 100), entry, looks(file, node.node("templates")),
                lines(file, node.node("empty"), "<label>"));
    }

    private static Control control(String file, ConfigurationNode node) throws ConfigException {
        Type type = kind(file, node.node("type"), Type.BUTTON);
        var steps = MenuActions.parse(file, node.node("actions"), true).getOrDefault("click", List.of("action:self"));
        if (type == Type.CUSTOM && node.node("label").getString("").isBlank()) {
            throw new ConfigException(file, ConfigFiles.path(node), "自定义按钮必须提供 label");
        }
        return new Control(type, kind(file, node.node("position"), Position.AFTER_LIST), UiCondition.load(file, node), look(file, node), steps);
    }

    private static <T extends Enum<T>> T kind(String file, ConfigurationNode node, T fallback) throws ConfigException {
        if (node.virtual()) { return fallback; }
        try { return Enum.valueOf(fallback.getDeclaringClass(), node.getString("").toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException invalid) { throw new ConfigException(file, ConfigFiles.path(node), "未知类型: " + node.getString()); }
    }

    private static List<UiTemplates.Line> lines(String file, ConfigurationNode node, String fallback) throws ConfigException {
        var lines = UiTemplates.lines(file, node);
        return lines == null ? List.of(new UiTemplates.Line("", fallback)) : List.copyOf(lines);
    }

    private static int integer(String file, ConfigurationNode node, String key, int fallback, int min, int max) throws ConfigException {
        return node.node(key).virtual() ? fallback : range(file, node.node(key), min, max);
    }

    private static boolean bool(String file, ConfigurationNode node, String key, boolean fallback) throws ConfigException {
        return node.node(key).virtual() ? fallback : ConfigFiles.map(file, node.node(key), Boolean.class);
    }

    private static @Nullable Integer width(String file, ConfigurationNode node) throws ConfigException {
        return node.node("width").virtual() ? null : range(file, node.node("width"), 20, 400);
    }

    static Map<String, ButtonLook> buttons(String file, ConfigurationNode root) throws ConfigException {
        return looks(file, root.node("buttons"));
    }

    private static Map<String, ButtonLook> looks(String file, ConfigurationNode section) throws ConfigException {
        Map<String, ButtonLook> buttons = new LinkedHashMap<>();
        for (var entry : section.childrenMap().entrySet()) { buttons.put(entry.getKey().toString(), look(file, entry.getValue())); }
        return Collections.unmodifiableMap(buttons);
    }

    private static ButtonLook look(String file, ConfigurationNode node) throws ConfigException {
        String icon = node.node("icon").getString();
        if (icon != null && !icon.isEmpty() && !validIcon(icon)) {
            throw new ConfigException(file, ConfigFiles.path(node.node("icon")), "格式是 @主题图标、命名空间:图集/贴图，或 craftengine:命名空间:物品");
        }
        return new ButtonLook(icon, node.node("label").getString(), width(file, node), UiTemplates.lines(file, node.node("tooltip")),
                looks(file, node.node("states")));
    }

    private static boolean validIcon(String icon) {
        if (icon.matches("@[a-z0-9_-]+")) { return true; }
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
