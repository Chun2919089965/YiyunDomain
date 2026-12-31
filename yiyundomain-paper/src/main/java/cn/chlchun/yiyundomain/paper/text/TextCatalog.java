package cn.chlchun.yiyundomain.paper.text;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.spongepowered.configurate.ConfigurationNode;

public final class TextCatalog {
    private static final Pattern ARGUMENT = Pattern.compile("(?<!\\\\)<([a-z][a-z0-9_]*)>");

    private TextCatalog() { }

    public static void checkArguments(ConfigurationNode section, ConfigurationNode defaults, BiConsumer<String, String> warn) {
        section.childrenMap().forEach((key, node) -> {
            if (!(node.rawScalar() instanceof String text) || !(defaults.node(key).rawScalar() instanceof String original)
                    || original.equals(text)) { return; }
            Set<String> unknown = arguments(text);
            unknown.removeAll(arguments(original));
            if (key.equals("format.money")) { unknown.remove("amount"); }
            if (!unknown.isEmpty()) { warn.accept(key.toString(), "原文中没有这些变量，请核对：" + String.join(", ", unknown)); }
        });
    }

    public static Set<String> arguments(String text) {
        Set<String> names = new TreeSet<>();
        var matcher = ARGUMENT.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!MiniMessage.miniMessage().tags().has(name)) { names.add(name); }
        }
        return names;
    }

    public static Map<String, String> page(String file, String page, ConfigurationNode root) throws ConfigException {
        var values = new LinkedHashMap<>(read(file, root.node("texts")));
        controls(page, root).forEach(values::putIfAbsent);
        return Map.copyOf(values);
    }

    public static void restoreLabels(String file, ConfigurationNode root, ConfigurationNode defaults) {
        if (!root.node("texts").virtual() && !root.node("texts").isMap()) { return; }
        String page = file.substring(file.lastIndexOf('/') + 1, file.length() - 4);
        var current = controls(page, root);
        controls(page, defaults).forEach((key, value) -> {
            if (!current.containsKey(key) && root.node("texts", key).virtual()) { root.node("texts", key).raw(value); }
        });
    }

    private static Map<String, String> controls(String page, ConfigurationNode root) {
        var values = new LinkedHashMap<String, String>();
        String prefix = "ui." + page + ".";
        inline(values, prefix + "title", root.node("title"));
        root.node("variants").childrenMap().values().forEach(variant -> {
            if (!variant.node("items").virtual()) { controls(page, variant).forEach(values::putIfAbsent); }
        });
        for (String section : List.of("items", "buttons", "inputs", "navigation")) {
            boolean chest = section.equals("items");
            root.node(section).childrenMap().forEach((id, control) -> {
                if (chest && !"BUTTON".equals(control.node("type").getString())) { return; }
                String source = Objects.requireNonNullElse(control.node("source").getString(), id.toString());
                String key = section.equals("navigation") ? "ui." + id : prefix + source;
                inline(values, key, control.node(chest ? "name" : "label"));
                if (section.equals("inputs")) {
                    inline(values, key + ".desc", control.node("description"));
                } else {
                    var lines = control.node(chest ? "lore" : "tooltip").childrenList();
                    if (!lines.isEmpty()) { inline(values, key + ".desc", lines.getFirst()); }
                }
            });
        }
        return values;
    }

    private static void inline(Map<String, String> values, String key, ConfigurationNode node) {
        if (node.rawScalar() instanceof String text && !text.isBlank() && arguments(text).isEmpty()) {
            values.putIfAbsent(key, text);
        }
    }

    public static Map<String, String> read(String file, ConfigurationNode section) throws ConfigException {
        if (section.virtual()) { return Map.of(); }
        if (!section.isMap()) { throw new ConfigException(file, ConfigFiles.path(section), "必须是文本映射"); }
        Map<String, String> values = new LinkedHashMap<>();
        for (var entry : section.childrenMap().entrySet()) {
            String key = entry.getKey().toString();
            var value = entry.getValue();
            if (!key.matches("[a-z0-9_.-]+") || !(value.rawScalar() instanceof String text)) {
                throw new ConfigException(file, ConfigFiles.path(value), "键必须是小写标识，内容必须是字符串（多行可用 |）");
            }
            try {
                MiniMessage.miniMessage().deserialize(text);
            } catch (IllegalArgumentException invalid) {
                throw new ConfigException(file, ConfigFiles.path(value), invalid.getMessage());
            }
            values.put(key, text);
        }
        return Map.copyOf(values);
    }
}
