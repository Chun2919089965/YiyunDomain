package cn.chlchun.yiyundomain.paper.text;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import java.util.LinkedHashMap;
import java.util.Map;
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

    private static Set<String> arguments(String text) {
        Set<String> names = new TreeSet<>();
        var matcher = ARGUMENT.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!MiniMessage.miniMessage().tags().has(name)) { names.add(name); }
        }
        return names;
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
