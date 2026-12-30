/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/// 一份 YAML 文件的原文，知道每一项写在第几行。用来在报错时指出行号，以及把新选项连同注释加进服主的文件。
final class ConfigText {

    /// 一项和它下面的内容。行号从 0 开始。
    ///
    /// @param indent   前面有几个空格
    /// @param end      最后一行的下一行，包括跟在后面、缩进更深的注释
    /// @param children 下面的各项；不是映射时为空
    /// @param open     下面能不能另起一行再写：已经是分行写的，或者还什么都没写。写在 `{ }` 里的不能
    private record Entry(String key, int line, int indent, int end, @Nullable Map<String, Entry> children, boolean open) {
    }

    private record Insertion(int line, List<String> text) {
    }

    private final List<String> lines;
    private final Map<String, Entry> entries;
    private final List<String> duplicates = new ArrayList<>();
    private final Map<String, String> origins = new LinkedHashMap<>();

    private ConfigText(String text) {
        this.lines = text.lines().toList();
        Yaml yaml = new Yaml(new LoaderOptions());
        if (text.indexOf('*') >= 0) {
            for (var event : yaml.parse(new StringReader(text))) {
                if (event instanceof org.yaml.snakeyaml.events.AliasEvent) {
                    throw new YAMLException("不支持 YAML 别名，请直接写出配置值");
                }
            }
        }
        Node root = yaml.compose(new StringReader(text));
        this.entries = root instanceof MappingNode mapping ? entries(mapping, "") : Map.of();
    }

    /// @throws ConfigException 语法有错误
    static ConfigText parse(String file, String text) throws ConfigException {
        try {
            return new ConfigText(text);
        } catch (MarkedYAMLException e) {
            Mark at = e.getProblemMark();
            if (file.equals(ConfigFiles.STORAGE)) {
                throw new ConfigException(file, at == null ? 0 : at.getLine() + 1, "", "存储配置格式不对，请检查缩进、引号和冒号");
            }
            throw new ConfigException(file, at == null ? 0 : at.getLine() + 1, "",
                    "格式不对。常见的原因是缩进没有对齐、用了 Tab、冒号后面少了空格，或者引号没有成对（" + e.getProblem() + "）");
        } catch (YAMLException e) {
            throw new ConfigException(file, "", file.equals(ConfigFiles.STORAGE) ? "存储配置格式不对" : "格式不对（" + e.getMessage() + "）");
        }
    }

    /// 只用来查行号，内容已经检查过；有错误时查不到。
    static ConfigText parseQuietly(String text) {
        try {
            return new ConfigText(text);
        } catch (YAMLException _) {
            return new ConfigText("");
        }
    }

    private Map<String, Entry> entries(MappingNode node, String parent) {
        Map<String, Entry> result = new LinkedHashMap<>();
        for (NodeTuple tuple : node.getValue()) {
            if (!(tuple.getKeyNode() instanceof ScalarNode key)) {
                continue;
            }
            String path = parent.isEmpty() ? key.getValue() : parent + "." + key.getValue();
            Mark start = key.getStartMark();
            Node value = tuple.getValueNode();
            boolean open = switch (value) {
                case MappingNode map -> map.getFlowStyle() == DumperOptions.FlowStyle.BLOCK;
                case ScalarNode scalar -> scalar.isPlain() && scalar.getValue().isEmpty();
                default -> false;
            };
            Entry entry = new Entry(key.getValue(), start.getLine(), start.getColumn(),
                    withComments(Math.max(start.getLine(), last(value)) + 1, start.getColumn()),
                    value instanceof MappingNode map ? entries(map, path) : null, open);
            if (result.putIfAbsent(key.getValue(), entry) != null) {
                duplicates.add(path);
                result.put(key.getValue(), entry);
            }
        }
        return result;
    }

    /// 内容所在的最后一行。
    private static int last(Node node) {
        return switch (node) {
            case MappingNode map when map.getFlowStyle() == DumperOptions.FlowStyle.BLOCK && !map.getValue().isEmpty() ->
                    last(map.getValue().getLast().getValueNode());
            case SequenceNode list when list.getFlowStyle() == DumperOptions.FlowStyle.BLOCK && !list.getValue().isEmpty() ->
                    last(list.getValue().getLast());
            // 多行文本结束在下一行的开头。
            default -> node.getEndMark().getColumn() == 0 && node.getEndMark().getLine() > node.getStartMark().getLine()
                    ? node.getEndMark().getLine() - 1 : node.getEndMark().getLine();
        };
    }

    private int withComments(int end, int indent) {
        int result = end;
        for (int line = end; line < lines.size(); line++) {
            String text = lines.get(line);
            if (text.isBlank()) {
                continue;
            }
            if (text.strip().charAt(0) != '#' || indent(text) <= indent) {
                break;
            }
            result = line + 1;
        }
        return result;
    }

    private static int indent(String line) {
        return line.length() - line.stripLeading().length();
    }

    /// 写了两次的选项。
    List<String> duplicates() {
        return duplicates;
    }

    /// 一项写在第几行，从 1 开始；没有写时是最接近的上一级，都没有时是 0。
    ///
    /// @param path 用点连接的名称。名称本身也可以带点，例如权限
    void origin(String path, String written) { origins.put(path, written); }

    int exactLine(String path) {
        return line(entries, origins.getOrDefault(path, path), 0, true);
    }

    int line(String path) {
        return line(entries, origins.getOrDefault(path, path), 0, false);
    }

    private static int line(Map<String, Entry> entries, String path, int parent, boolean exact) {
        for (Entry entry : entries.values()) {
            String key = entry.key();
            boolean whole = path.equals(key);
            if (whole || path.startsWith(key) && (path.charAt(key.length()) == '.' || path.charAt(key.length()) == '[')) {
                if (whole) { return entry.line() + 1; }
                if (entry.children() == null) { return exact ? 0 : entry.line() + 1; }
                return line(entry.children(), path.substring(key.length() + 1), entry.line() + 1, exact);
            }
        }
        return exact ? 0 : parent;
    }

    // ———————————————————————— 加进新选项 ————————————————————————

    /// 加了新选项之后的文件。
    ///
    /// @param added 加了哪些
    record Update(String text, List<String> added) {
    }

    /// 把 `defaults` 里有、`own` 里没有的选项连同注释加进去，服主写的内容、注释和顺序都不动。
    ///
    /// @return 没有要加的，或者加完之后核对不上时为空
    static @Nullable Update addMissing(String own, String defaults) {
        try {
            ConfigText mine = new ConfigText(own);
            Merger merger = new Merger(own.lines().toList(), defaults.lines().toList());
            merger.compare(new ConfigText(defaults).entries, mine.entries, "", 0, mine.lines.size(), 0);
            // 用 Windows 记事本编辑过的文件，换行保持原样。
            String text = own.contains("\r\n") ? merger.text().replace("\n", "\r\n") : merger.text();
            return merger.added.isEmpty() || !isMerge(load(text), load(own), load(defaults)) ? null : new Update(text, merger.added);
        } catch (YAMLException _) {
            return null;
        }
    }

    record FlagTemplate(String header, Map<String, String> entries) {}

    /// 迁移单独的经济节时只删对应行。行内映射无法逐行编辑，仅在核对语义一致后才接受重排的结果。
    static String withoutEconomy(String file, String original, ConfigurationNode remaining) throws ConfigException {
        ConfigText parsed = parse(file, original);
        List<String> lines = new ArrayList<>(parsed.lines);
        for (Entry entry : new ArrayList<>(parsed.entries.values()).reversed()) {
            if (entry.indent() != 0) { continue; }
            if (entry.key().equals("economy") || entry.key().equals("teleport") && remaining.node("teleport").virtual()) {
                lines.subList(entry.line(), entry.end()).clear();
            } else if (entry.key().equals("teleport") && entry.open() && entry.children() != null) {
                Entry cost = entry.children().get("cost");
                if (cost != null) {
                    int start = cost.line();
                    if (start > 0 && lines.get(start - 1).strip().equals("# 每次花费，0 免费。")) { start--; }
                    lines.subList(start, cost.end()).clear();
                }
            }
        }
        String text = String.join("\n", lines) + "\n";
        if (!Objects.equals(ConfigFiles.parse(file, text).raw(), remaining.raw())) { text = dumper().dump(remaining.raw()); }
        return verified(file, original, text, remaining);
    }

    /// 将迁移结果填入带有最新说明的模板。原文由 ConfigUpgrade 统一备份。
    static String economyTemplate(String original, String template, ConfigurationNode values) throws ConfigException {
        ConfigText parsed = parse(ConfigFiles.ECONOMY, template);
        List<String> lines = new ArrayList<>(parsed.lines);
        ConfigurationNode defaults = ConfigFiles.parse(ConfigFiles.ECONOMY, template);
        fillTemplate(lines, parsed.entries, defaults, values, 0, lines.size(), dumper());
        return verified(ConfigFiles.ECONOMY, original, String.join("\n", lines) + "\n", values);
    }

    private static void fillTemplate(List<String> lines, Map<String, Entry> entries, ConfigurationNode defaults,
                                     ConfigurationNode values, int indent, int end, Yaml yaml) {
        Map<Object, Object> extra = new LinkedHashMap<>();
        values.childrenMap().forEach((key, value) -> {
            if (!entries.containsKey(key)) { extra.put(key, value.raw()); }
        });
        if (!extra.isEmpty()) { lines.addAll(end, yaml.dump(extra).lines().map(line -> shift(line, indent)).toList()); }
        for (Entry entry : new ArrayList<>(entries.values()).reversed()) {
            ConfigurationNode value = values.node(entry.key());
            ConfigurationNode standard = defaults.node(entry.key());
            if (Objects.equals(value.raw(), standard.raw())) { continue; }
            if (entry.open() && entry.children() != null && value.isMap()) {
                fillTemplate(lines, entry.children(), standard, value, entry.indent() + 2, entry.end(), yaml);
            } else {
                lines.subList(entry.line(), entry.end()).clear();
                lines.addAll(entry.line(), yaml.dump(Map.of(entry.key(), value.raw())).lines().map(line -> shift(line, entry.indent())).toList());
            }
        }
    }

    private static Yaml dumper() {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setSplitLines(false);
        return new Yaml(options);
    }

    private static String verified(String file, String original, String text, ConfigurationNode expected) throws ConfigException {
        if (!Objects.equals(ConfigFiles.parse(file, text).raw(), expected.raw())) {
            throw new ConfigException(file, "", "迁移后核对失败，已保留原文件，请手动整理经济配置");
        }
        return original.contains("\r\n") ? text.replace("\n", "\r\n") : text;
    }

    static FlagTemplate flagTemplate(String file, String text) throws ConfigException {
        ConfigText parsed = parse(file, text);
        Entry flags = parsed.entries.get("flags");
        if (flags == null || !flags.open() || flags.children() == null || !parsed.duplicates.isEmpty()) {
            throw new ConfigException(file, "flags", "内置分类需要分行书写且不能重复");
        }
        int start = flags.line() + 1;
        String header = String.join("\n", parsed.lines.subList(0, start)) + "\n";
        Map<String, String> parts = new LinkedHashMap<>();
        for (Entry entry : flags.children().values()) {
            parts.put(entry.key(), String.join("\n", parsed.lines.subList(start, entry.end())) + "\n");
            start = entry.end();
        }
        return new FlagTemplate(header, parts);
    }

    static @Nullable String appendFlags(String own, String additions) {
        try {
            ConfigText parsed = new ConfigText(own);
            Entry flags = parsed.entries.get("flags");
            if (flags != null && !flags.open()) { return null; }
            List<String> lines = new ArrayList<>(parsed.lines);
            int offset = flags == null ? lines.size() : flags.end();
            if (flags == null) { lines.add(offset++, "flags:"); }
            int indent = flags == null || flags.children() == null ? 2 : flags.children().values().iterator().next().indent();
            lines.addAll(offset, additions.lines().map(line -> shift(line, indent - 2)).toList());
            String newline = own.contains("\r\n") ? "\r\n" : "\n";
            String merged = String.join(newline, lines) + newline;
            return isMerge(load(merged), load(own), load("flags:\n" + additions)) ? merged : null;
        } catch (YAMLException _) {
            return null;
        }
    }

    static String withoutFlags(String file, String text, java.util.Set<String> removed) throws ConfigException {
        ConfigText parsed = parse(file, text);
        Entry flags = parsed.entries.get("flags");
        if (flags == null || !flags.open() || flags.children() == null || !parsed.duplicates.isEmpty()) {
            throw new ConfigException(file, "flags", "无法安全移除行内或重复的权限");
        }
        List<String> lines = new ArrayList<>(parsed.lines);
        for (Entry entry : new ArrayList<>(flags.children().values()).reversed()) {
            if (removed.contains(entry.key())) { lines.subList(entry.line(), entry.end()).clear(); }
        }
        String newline = text.contains("\r\n") ? "\r\n" : "\n";
        return String.join(newline, lines) + newline;
    }

    private static final class Merger {

        private final List<String> own;
        private final List<String> defaults;
        private final List<Insertion> insertions = new ArrayList<>();
        private final List<String> added = new ArrayList<>();

        Merger(List<String> own, List<String> defaults) {
            this.own = own;
            this.defaults = defaults;
        }

        /// @param before 默认文件里这一层从哪一行开始
        /// @param first  前面没有别的选项时，加在服主文件的哪一行
        /// @param indent 服主文件里这一层前面有几个空格
        void compare(Map<String, Entry> from, Map<String, Entry> into, String parent, int before, int first, int indent) {
            int at = first;
            int previous = before;
            for (Entry entry : from.values()) {
                Entry present = into.get(entry.key());
                String path = parent + entry.key();
                if (present != null) {
                    at = present.end();
                    if (entry.children() != null && present.open()) {
                        Map<String, Entry> below = Objects.requireNonNullElse(present.children(), Map.of());
                        compare(entry.children(), below, path + ".", entry.line() + 1, present.line() + 1,
                                below.isEmpty() ? present.indent() + 2 : below.values().iterator().next().indent());
                    }
                } else if (!path.equals("schema-version")) {
                    insert(defaults.subList(previous, entry.line()), defaults.subList(entry.line(), entry.end()), at,
                            indent - entry.indent());
                    added.add(path);
                }
                previous = entry.end();
            }
        }

        private void insert(List<String> comments, List<String> content, int at, int shift) {
            // 服主只删掉了选项、留着注释时，放回注释下面。
            boolean kept = at + comments.size() <= own.size();
            for (int i = 0; kept && i < comments.size(); i++) {
                kept = own.get(at + i).strip().equals(comments.get(i).strip());
            }
            List<String> text = new ArrayList<>(kept ? List.of() : comments);
            text.addAll(content);
            insertions.add(new Insertion(kept ? at + comments.size() : at, text.stream().map(line -> shift(line, shift)).toList()));
        }

        String text() {
            List<String> lines = new ArrayList<>(own);
            // 从后往前加，前面的行号不变；同一行按原来的顺序。
            for (Insertion insertion : insertions.reversed().stream().sorted(Comparator.comparingInt(Insertion::line).reversed()).toList()) {
                lines.addAll(insertion.line(), insertion.text());
            }
            return String.join("\n", lines) + "\n";
        }
    }

    private static String shift(String line, int spaces) {
        if (line.isBlank() || spaces == 0) {
            return line;
        }
        return spaces > 0 ? " ".repeat(spaces) + line : line.substring(Math.min(-spaces, indent(line)));
    }

    private static @Nullable Object load(String text) {
        return new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
    }

    /// 服主写的每一项都和原来一样，多出来的都是默认值。
    private static boolean isMerge(@Nullable Object merged, @Nullable Object own, @Nullable Object defaults) {
        if (merged instanceof Map<?, ?> all && (own == null || own instanceof Map) && defaults instanceof Map<?, ?> standard) {
            Map<?, ?> written = own instanceof Map<?, ?> map ? map : Map.of();
            return all.keySet().containsAll(written.keySet()) && all.entrySet().stream()
                    .allMatch(entry -> isMerge(entry.getValue(), written.get(entry.getKey()), standard.get(entry.getKey())));
        }
        return Objects.equals(merged, own) || own == null && Objects.equals(merged, defaults);
    }
}
