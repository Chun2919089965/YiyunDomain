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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.serialize.SerializationException;

///
/// @param frame   边框的配色，在 `theme.yml` 里定义
/// @param rows    每行 9 个符号
/// @param symbols 符号对应的元素 ID。写了几个时放第一个有的，例如主人看到"成员"，访客在同一格看到"申请加入"
/// @param title   标题模板，`<title>` 是默认标题
/// @param hidden  不显示的元素
record ChestLayout(String frame, List<String> rows, Map<Character, List<String>> symbols, @Nullable String title,
                   Set<String> hidden, Map<String, Look> items) {

    static final int ROWS = 6;
    /// 预留的符号。
    static final char BORDER = '#';
    static final char CORNER = '+';
    static final char EMPTY = '.';
    static final char INFO = 'i';
    static final char AUTO = 'a';
    static final char LIST = 'l';
    static final char BACK = 'b';
    static final char PREVIOUS = '<';
    static final char NEXT = '>';
    static final String RESERVED = "#+.ialb<>";

    static final KnownKeys KEYS = KnownKeys.of("frame", "layout", "rows", "symbols", "hidden", "title", "texts").with("items", KnownKeys.each(Look.KEYS));

    ChestLayout {
        rows = List.copyOf(rows);
        symbols = Map.copyOf(symbols);
        items = Map.copyOf(items);
        hidden = Set.copyOf(hidden);
    }

    static ChestLayout load(String file, ConfigurationNode root, ChestTheme theme) throws ConfigException {
        List<String> rows = strings(file, root.node("layout"));
        if (rows.isEmpty() || rows.size() > ROWS || !root.node("rows").virtual() && root.node("rows").getInt() != rows.size()) {
            throw new ConfigException(file, "layout", "应为 1～6 行，并且与 rows 一致");
        }
        String frame = root.node("frame").getString(ChestTheme.STANDARD);
        if (!theme.frames().containsKey(frame)) {
            throw new ConfigException(file, "frame", "theme.yml 里没有这种边框: " + frame);
        }
        Map<Character, List<String>> symbols = new HashMap<>();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : root.node("symbols").childrenMap().entrySet()) {
            String symbol = entry.getKey().toString();
            if (symbol.length() != 1 || isReserved(symbol.charAt(0)) || theme.decorations().containsKey(symbol.charAt(0))) {
                throw new ConfigException(file, ConfigFiles.path(entry.getValue()),
                        "符号必须是一个字符，并且不能是 " + RESERVED + " 之一，也不能和 theme.yml 里的装饰重复: " + symbol);
            }
            symbols.put(symbol.charAt(0), entry.getValue().isList() ? strings(file, entry.getValue())
                    : List.of(entry.getValue().getString("")));
        }
        Set<Character> seen = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).length() != 9) {
                throw new ConfigException(file, "layout[" + i + "]", "每行必须是 9 格，现在是 " + rows.get(i).length() + " 格");
            }
            for (char symbol : rows.get(i).toCharArray()) {
                if (!isReserved(symbol) && !theme.decorations().containsKey(symbol)) {
                    if (!symbols.containsKey(symbol)) {
                        throw new ConfigException(file, "layout[" + i + "]", "符号没有在 symbols 里定义: " + symbol);
                    }
                    if (!seen.add(symbol)) {
                        throw new ConfigException(file, "layout[" + i + "]", "同一个元素只能放一次: " + symbol);
                    }
                }
            }
        }
        return new ChestLayout(frame, rows, symbols, root.node("title").getString(), hidden(root), ChestTheme.looks(file, root.node("items")));
    }

    static boolean isReserved(char symbol) {
        return RESERVED.indexOf(symbol) >= 0;
    }

    private static List<String> strings(String file, ConfigurationNode node) throws ConfigException {
        try {
            return node.getList(String.class, List.of());
        } catch (SerializationException e) {
            throw new ConfigException(file, ConfigFiles.path(node), String.valueOf(e.rawMessage()));
        }
    }

    static Set<String> hidden(ConfigurationNode root) {
        return root.node("hidden").childrenList().stream().map(node -> node.getString("")).collect(Collectors.toSet());
    }

    int slots(char symbol) {
        return (int) rows.stream().flatMapToInt(String::chars).filter(c -> c == symbol).count();
    }
}
