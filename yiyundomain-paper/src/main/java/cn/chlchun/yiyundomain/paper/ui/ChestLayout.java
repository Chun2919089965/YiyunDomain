/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.KnownKeys;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

record ChestLayout(String frame, int size, @Nullable String title, Set<String> hidden, Map<String, Look> items,
                   Map<Integer, List<Placement>> positions, List<Integer> listSlots) {
    enum Type { BUTTON, LIST, INFO, BACK, PREVIOUS, NEXT, DECORATION, CUSTOM, AUTO }
    record Placement(String id, Type type, String source, int priority, UiCondition condition, Map<String, List<String>> actions) {
        List<String> actions(Click click) {
            return actions.getOrDefault(click.name().toLowerCase(Locale.ROOT).replace('_', '-'), actions.getOrDefault("any", List.of()));
        }
    }
    static final KnownKeys KEYS = KnownKeys.of("frame", "layout", "size", "hidden", "title", "texts").with("items", KnownKeys.each(Look.KEYS));

    static ChestLayout load(String file, ConfigurationNode root, ChestTheme theme) throws ConfigException {
        for (String obsolete : List.of("rows", "symbols", "extras")) {
            if (!root.node(obsolete).virtual()) { throw new ConfigException(file, obsolete, "箱子界面请改用 items"); }
        }
        if (!root.node("layout").virtual() && !root.node("layout").isList()
                || !root.node("items").virtual() && !root.node("items").isMap()
                || !root.node("hidden").virtual() && !root.node("hidden").isList()) {
            throw new ConfigException(file, "layout", "layout、hidden 必须为列表，items 必须为映射");
        }
        var rows = root.node("layout").childrenList();
        int size = root.node("size").getInt(rows.size() * 9);
        if (size < 9 || size > 54 || size % 9 != 0 || !rows.isEmpty() && size != rows.size() * 9) {
            throw new ConfigException(file, "size", "箱子必须为 9～54 格、9 的倍数，并与 layout 行数一致");
        }
        String frame = root.node("frame").getString(ChestTheme.STANDARD);
        if (!theme.frames().containsKey(frame)) { throw new ConfigException(file, "frame", "未知边框: " + frame); }
        StringBuilder grid = new StringBuilder();
        for (var row : rows) {
            if (row.getString("").length() != 9) { throw new ConfigException(file, "layout", "每行必须有 9 个字符"); }
            grid.append(row.getString());
        }
        Map<Integer, List<Placement>> positions = new LinkedHashMap<>();
        List<Integer> listSlots = new ArrayList<>();
        Map<String, Look> looks = new HashMap<>();
        var page = file.substring(file.lastIndexOf('/') + 1).replaceFirst("[.]yml$", "");
        for (var entry : root.node("items").childrenMap().entrySet()) {
            String id = entry.getKey().toString();
            var node = entry.getValue();
            String path = ConfigFiles.path(node);
            Type type;
            try { type = Type.valueOf(node.node("type").getString("BUTTON").toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException invalid) { throw new ConfigException(file, path, "未知物品类型"); }
            String source = node.node("source").getString(type == Type.LIST ? page : id);
            var condition = UiCondition.load(file, node);
            if (type == Type.LIST && (!listSlots.isEmpty() || !source.equals(page) && !source.equals("entries"))) {
                throw new ConfigException(file, path, "每页只能有一个 LIST，source 必须是本页 ID 或 entries");
            }
            var placement = new Placement(id, type, source, node.node("priority").getInt(), condition, MenuActions.parse(file, node.node("actions"), false));
            var slots = positions(file, node, grid, size);
            if (type == Type.LIST) { listSlots.addAll(slots); }
            for (int slot : slots) {
                var alternatives = positions.computeIfAbsent(slot, _ -> new ArrayList<>());
                if (alternatives.stream().anyMatch(other -> type != Type.BUTTON || other.type != Type.BUTTON || other.priority == placement.priority)) {
                    throw new ConfigException(file, path, "槽位冲突: " + slot + "，备用按钮须使用不同 priority");
                }
                alternatives.add(placement);
            }
            Look look = Look.load(file, node);
            if (type == Type.DECORATION && node.node("material").virtual()) {
                var style = theme.frame(frame);
                Look fallback = switch (id) {
                    case "border" -> style.border();
                    case "corner" -> style.corner();
                    case "inner" -> style.inner();
                    default -> theme.decorations().get(node.node("symbol").getString(" ").charAt(0));
                };
                if (fallback != null) { look = look.over(fallback); }
            }
            looks.put(id, look);
        }
        for (int slot = 0; slot < grid.length(); slot++) {
            if (grid.charAt(slot) != ' ' && !positions.containsKey(slot)) { throw new ConfigException(file, "layout", "未定义格子: " + slot); }
        }
        positions.replaceAll((slot, values) -> values.stream().sorted(java.util.Comparator.comparingInt(Placement::priority).reversed()).toList());
        return new ChestLayout(frame, size, root.node("title").getString(), hidden(root), Map.copyOf(looks), Map.copyOf(positions), List.copyOf(listSlots));
    }

    private static List<Integer> positions(String file, ConfigurationNode node, StringBuilder grid, int size) throws ConfigException {
        var slots = new ArrayList<Integer>();
        String path = ConfigFiles.path(node);
        int modes = 0;
        if (!node.node("symbol").virtual()) {
            modes++;
            String symbol = node.node("symbol").getString("");
            if (symbol.length() != 1) { throw new ConfigException(file, path, "symbol 必须是单个字符"); }
            for (int index = 0; index < grid.length(); index++) { if (grid.charAt(index) == symbol.charAt(0)) { slots.add(index); } }
        }
        if (!node.node("slots").virtual()) { modes++; }
        if (!node.node("slot").virtual()) { modes++; }
        List<? extends ConfigurationNode> ranges = node.node("slot").virtual() ? node.node("slots").childrenList() : List.of(node.node("slot"));
        for (var range : ranges) {
            String value = range.getString("");
            if (!value.matches("[0-9]{1,2}(-[0-9]{1,2})?")) { throw new ConfigException(file, path, "槽位需要数字或范围，例如 10-16"); }
            String[] parts = value.split("-");
            int start = Integer.parseInt(parts[0]);
            int end = Integer.parseInt(parts[parts.length - 1]);
            if (start > end || end >= size) { throw new ConfigException(file, path, "槽位越界: " + range.getString()); }
            for (int index = start; index <= end; index++) { slots.add(index); }
        }
        if (modes != 1 || slots.isEmpty() || new HashSet<>(slots).size() != slots.size()) {
            throw new ConfigException(file, path, "请选择 slot、slots、symbol 之一，不能重复或为空");
        }
        return slots;
    }

    void validateActions(String file, Set<String> pages) throws ConfigException {
        var controls = positions.values().stream().flatMap(List::stream).distinct().toList();
        var buttons = controls.stream().filter(item -> item.type() == Type.BUTTON).map(Placement::source)
                .filter(source -> !hidden.contains(source)).collect(Collectors.toSet());
        for (Placement item : controls) {
            for (var steps : item.actions().values()) {
                boolean self = item.type() == Type.BUTTON || item.type() == Type.LIST || item.type() == Type.AUTO;
                MenuActions.validate(file, "items." + item.id() + ".actions", steps, pages, buttons, self);
            }
        }
    }

    boolean contains(Type type, String source) {
        return positions.values().stream().map(List::getFirst).anyMatch(item -> item.type == type && item.condition.equals(UiCondition.ALWAYS)
                && (source.isEmpty() || item.source.equals(source) && (item.actions().isEmpty()
                || java.util.Arrays.stream(Click.values()).anyMatch(click -> item.actions(click).contains("action:self")
                || item.actions(click).contains("action:" + source)))));
    }

    static Set<String> hidden(ConfigurationNode root) {
        return root.node("hidden").childrenList().stream().map(node -> node.getString("")).collect(Collectors.toUnmodifiableSet());
    }
}
