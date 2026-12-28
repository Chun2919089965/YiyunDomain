/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

/// 一个文件里可以写哪些选项。写错的名字原来会被悄悄忽略，现在告诉服主是哪一行、可能想写什么。
///
/// @param named  固定的选项
/// @param others 名称由服主自己起的选项（例如 VIP 组、世界名）下面可以写什么；为空时不能自己起名称
public record KnownKeys(Map<String, KnownKeys> named, @Nullable KnownKeys others) {

    /// 下面写什么都可以，由别处检查。
    public static final KnownKeys ANY = new KnownKeys(Map.of(), null);

    public KnownKeys {
        named = Map.copyOf(named);
    }

    /// 默认文件里有的都可以写。默认是空的（例如 `{}`）时，里面写什么都可以。
    public static KnownKeys of(ConfigurationNode defaults) {
        Map<String, KnownKeys> named = new HashMap<>();
        defaults.childrenMap().forEach((key, node) -> named.put(String.valueOf(key), of(node)));
        return named.isEmpty() ? ANY : new KnownKeys(named, null);
    }

    /// 只能写这些，下面不再检查。
    public static KnownKeys of(String... names) {
        Map<String, KnownKeys> named = new HashMap<>();
        for (String name : names) {
            named.put(name, ANY);
        }
        return new KnownKeys(named, null);
    }

    /// 名称由服主自己起，每一个下面可以写 `each`。
    public static KnownKeys each(KnownKeys each) {
        return new KnownKeys(Map.of(), each);
    }

    public KnownKeys with(String name, KnownKeys keys) {
        Map<String, KnownKeys> added = new HashMap<>(named);
        added.put(name, keys);
        return new KnownKeys(added, others);
    }

    public void validateSections(String file, ConfigurationNode node) throws ConfigException {
        if (node.virtual() || equals(ANY)) {
            return;
        }
        if ("y-range".equals(node.key()) && node.rawScalar() instanceof String value && value.equalsIgnoreCase("WORLD")) {
            return;
        }
        Settings.require(node.raw() == null || node.isMap(), file, ConfigFiles.path(node), "请将下级选项缩进、分行填写");
        for (var entry : node.childrenMap().entrySet()) {
            KnownKeys child = named.getOrDefault(entry.getKey().toString(), others);
            if (child != null) {
                child.validateSections(file, entry.getValue());
            }
        }
    }

    KnownKeys without(String... names) {
        Map<String, KnownKeys> left = new HashMap<>(named);
        List.of(names).forEach(left::remove);
        return new KnownKeys(left, others);
    }

    /// @param report 接收不认识的选项和提示
    void check(ConfigurationNode node, BiConsumer<ConfigurationNode, String> report) {
        check(this, node, report);
    }

    private void check(KnownKeys file, ConfigurationNode node, BiConsumer<ConfigurationNode, String> report) {
        if (equals(ANY)) {
            return;
        }
        node.childrenMap().forEach((key, child) -> {
            String name = String.valueOf(key);
            KnownKeys keys = named.getOrDefault(name, others);
            if (keys != null) {
                keys.check(file, child, report);
                return;
            }
            List<String> elsewhere = new ArrayList<>();
            file.find(name, "", elsewhere);
            String near = nearest(name, named.keySet());
            report.accept(child, elsewhere.size() == 1 ? elsewhere.getFirst().isEmpty() ? "它要写在最外层，前面不要有空格"
                    : "它要写在 " + elsewhere.getFirst() + " 下面，请检查缩进" : near != null ? "是不是想写 " + near + "？" : "");
        });
    }

    /// 同名的选项在文件的哪几段里。
    private void find(String name, String path, List<String> found) {
        named.forEach((key, keys) -> {
            if (key.equals(name)) {
                found.add(path);
            }
            keys.find(name, path.isEmpty() ? key : path + "." + key, found);
        });
    }

    /// 最像的一个名称；都不像时为空。
    static @Nullable String nearest(String written, Collection<String> names) {
        List<String> close = new ArrayList<>(names);
        close.removeIf(name -> distance(written, name) > Math.max(1, Math.min(written.length(), name.length()) / 3));
        return close.stream().min(Comparator.<String>comparingInt(name -> distance(written, name)).thenComparing(Comparator.naturalOrder()))
                .orElse(null);
    }

    /// 改几个字母能变成另一个；相邻的两个字母写反了也算一个。
    private static int distance(String a, String b) {
        int[][] cost = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            for (int j = 0; j <= b.length(); j++) {
                if (i == 0 || j == 0) {
                    cost[i][j] = i + j;
                    continue;
                }
                cost[i][j] = Math.min(Math.min(cost[i - 1][j], cost[i][j - 1]) + 1,
                        cost[i - 1][j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    cost[i][j] = Math.min(cost[i][j], cost[i - 2][j - 2] + 1);
                }
            }
        }
        return cost[a.length()][b.length()];
    }
}
