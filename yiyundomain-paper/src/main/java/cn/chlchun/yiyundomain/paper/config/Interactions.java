/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.paper.craftengine.CraftEngineBridge;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Tag;
import org.bukkit.entity.EntityType;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

/// `advanced/interactions.yml`：方块、手持物品、实体到权限类 flag 的映射。
///
/// 加载时把标签展开成按枚举序号索引的数组，事件里只做一次数组访问。
public final class Interactions {

    public static final int NONE = -1;

    private final int[] blocks;
    private final int[] items;
    private final int[] entities;
    private final Map<String, Integer> custom;

    private record Mapping(String section, String object, String source, int flag) { }
    private final List<Mapping> mappings;

    private Interactions(int[] blocks, int[] items, int[] entities, Map<String, Integer> custom, List<Mapping> mappings) {
        custom.forEach((id, flag) -> mappings.add(new Mapping("craftengine", id, id, flag)));
        this.mappings = List.copyOf(mappings);
        this.blocks = blocks;
        this.items = items;
        this.entities = entities;
        this.custom = Map.copyOf(custom);
    }

    /// 与这个方块交互需要的 flag 编号；没有映射时为 [#NONE]。
    public int block(Material type) {
        return blocks[type.ordinal()];
    }

    /// 手持这个物品对着方块使用需要的 flag 编号。
    public int itemOnBlock(Material type) {
        return items[type.ordinal()];
    }

    public int entity(EntityType type) {
        return entities[type.ordinal()];
    }

    public boolean hasCustomMappings() {
        return !custom.isEmpty();
    }

    /// 服主按 ID 为 CraftEngine 的方块、家具、物品、生物指定的 flag；没有指定时为空，由点击会做什么决定。
    public @Nullable Integer custom(String id) {
        return custom.get(id);
    }

    public List<String> inspect(String query, FlagTable flags) {
        String id = query.contains(":") ? query : "minecraft:" + query;
        var report = new ArrayList<String>();
        for (Mapping mapping : mappings) {
            String rule = mapping.flag == NONE ? "none" : flags.key(mapping.flag).toString();
            if (mapping.object.equals(id) || mapping.source.equals(query) || rule.equals(query)
                    || mapping.flag != NONE && flags.key(mapping.flag).path().equals(query)) {
                report.add(mapping.section + " · " + mapping.object + " ← " + mapping.source + " → " + rule
                        + (mapping.flag == NONE ? "（跳过此项检查）" : flags.isDisabled(mapping.flag) ? "（已禁用）" : ""));
            }
        }
        if (report.isEmpty()) { report.add("没有匹配的交互映射；其他保护规则仍可能生效。"); }
        return report.stream().sorted().toList();
    }

    private static String objectKey(String written) {
        String name = written.startsWith("#") ? written.substring(1) : written;
        return (written.startsWith("#") ? "#" : "") + (name.contains(":") ? name : "minecraft:" + name);
    }

    private static String identity(String written) {
        return written.endsWith("?") ? written.substring(0, written.length() - 1) : written;
    }

    static void expandBatches(ConfigurationNode root, ConfigurationNode defaults, ConfigText lines) throws ConfigException {
        record Entry(String object, String rule, String path) { }
        for (String name : List.of("interact-block", "use-item-on-block", "interact-entity")) {
            var section = root.node(name);
            if (section.virtual()) { continue; }
            if (!section.isMap()) { throw new ConfigException(ConfigFiles.INTERACTIONS, name, "这里应是映射表"); }
            Map<String, Entry> batches = new LinkedHashMap<>();
            Map<String, Entry> singles = new LinkedHashMap<>();
            for (var entry : section.childrenMap().entrySet()) {
                var node = entry.getValue();
                String path = ConfigFiles.path(node);
                String key = entry.getKey().toString();
                if (!node.isList()) {
                    String object = objectKey(key);
                    if (singles.put(identity(object), new Entry(object, node.getString(""), path)) != null) {
                        throw new ConfigException(ConfigFiles.INTERACTIONS, path, "同一对象不能重复指定：" + object);
                    }
                    continue;
                }
                for (var target : node.childrenList()) {
                    String written = target.getString("").strip();
                    if (written.isEmpty()) { throw new ConfigException(ConfigFiles.INTERACTIONS, path, "请填写方块、物品、实体或标签 ID"); }
                    String object = objectKey(written);
                    var previous = batches.putIfAbsent(identity(object), new Entry(object, key, path));
                    if (previous != null && !previous.rule.equals(key)) {
                        throw new ConfigException(ConfigFiles.INTERACTIONS, path, object + " 也写在 " + previous.rule + " 的列表中，请只保留一项");
                    }
                }
            }
            batches.putAll(singles);
            section.raw(Map.of());
            var bundled = defaults.node(name);
            for (var key : List.copyOf(bundled.childrenMap().keySet())) {
                if (batches.containsKey(identity(key.toString()))) { bundled.removeChild(key); }
            }
            for (var entry : batches.values()) {
                var node = section.node(entry.object);
                node.raw(entry.rule);
                lines.origin(ConfigFiles.path(node), entry.path);
            }
        }
    }

    static void restoreMissingMappings(ConfigFiles files, ConfigurationNode root, FlagTable flags) throws ConfigException {
        ConfigurationNode defaults = null;
        for (var section : root.childrenMap().entrySet()) {
            for (var entry : section.getValue().childrenMap().entrySet()) {
                ConfigurationNode node = entry.getValue();
                FlagKey key = Settings.parseFlag(node.getString(""));
                if (key == null || key.namespace().equals(FlagKey.BUILTIN_NAMESPACE) || flags.id(key) >= 0) { continue; }
                if (defaults == null) { defaults = files.loadBundled(ConfigFiles.INTERACTIONS); }
                files.warn(ConfigFiles.INTERACTIONS, ConfigFiles.path(node), "权限 " + key + " 未注册，暂时恢复默认映射");
                node.raw(defaults.node(section.getKey(), entry.getKey()).raw());
            }
        }
    }

    static Interactions load(String file, ConfigurationNode root, FlagTable flags) throws ConfigException {
        var mappings = new ArrayList<Mapping>();
        return new Interactions(
                section(file, root.node("interact-block"), flags, Material.values().length,
                        key -> Bukkit.getTag(Tag.REGISTRY_BLOCKS, key, Material.class), Interactions::material, mappings),
                section(file, root.node("use-item-on-block"), flags, Material.values().length,
                        key -> Bukkit.getTag(Tag.REGISTRY_ITEMS, key, Material.class), Interactions::material, mappings),
                section(file, root.node("interact-entity"), flags, EntityType.values().length,
                        key -> Bukkit.getTag(Tag.REGISTRY_ENTITY_TYPES, key, EntityType.class),
                        Registry.ENTITY_TYPE::get, mappings),
                custom(file, root.node("craftengine"), flags), mappings);
    }

    private static Map<String, Integer> custom(String file, ConfigurationNode section, FlagTable flags) throws ConfigException {
        Map<String, Integer> result = new HashMap<>();
        // 卸载 CraftEngine 之后，留在文件里的内容不应该让插件无法启动。
        if (flags.id(CraftEngineBridge.FURNITURE) >= 0) {
            for (Map.Entry<Object, ? extends ConfigurationNode> entry : section.childrenMap().entrySet()) {
                result.put(entry.getKey().toString(),
                        flag(file, ConfigFiles.path(entry.getValue()), entry.getValue().getString(""), flags));
            }
        }
        return result;
    }

    private static @Nullable Material material(NamespacedKey key) {
        return NamespacedKey.MINECRAFT.equals(key.getNamespace()) ? Material.matchMaterial(key.asString()) : null;
    }

    private static <T extends Enum<T> & Keyed> int[] section(String file, ConfigurationNode section, FlagTable flags,
            int size, Function<NamespacedKey, @Nullable Tag<T>> tags, Function<NamespacedKey, @Nullable T> single, List<Mapping> mappings)
            throws ConfigException {
        int[] result = new int[size];
        Arrays.fill(result, NONE);
        Map<T, Mapping> matched = new LinkedHashMap<>();
        Map<T, String> conflicts = new HashMap<>();
        // 单个条目覆盖标签，和书写顺序无关。
        for (boolean tagPass : new boolean[] {true, false}) {
            for (Map.Entry<Object, ? extends ConfigurationNode> entry : section.childrenMap().entrySet()) {
                String written = entry.getKey().toString();
                // 新版本才有的方块写成 "minecraft:straw_bed?"，旧版本里跳过。
                boolean optional = written.endsWith("?");
                String name = optional ? written.substring(0, written.length() - 1) : written;
                boolean isTag = name.startsWith("#");
                if (isTag != tagPass) {
                    continue;
                }
                String path = ConfigFiles.path(entry.getValue());
                NamespacedKey key = NamespacedKey.fromString(isTag ? name.substring(1) : name);
                if (key == null) {
                    throw new ConfigException(file, path, "不是合法的 ID");
                }
                int flag = flag(file, path, entry.getValue().getString(""), flags);
                Collection<T> targets;
                if (isTag) {
                    Tag<T> tag = tags.apply(key);
                    if (tag == null && optional) {
                        continue;
                    }
                    if (tag == null) {
                        throw new ConfigException(file, path, "这个版本没有标签 " + name);
                    }
                    targets = tag.getValues();
                } else {
                    T value = single.apply(key);
                    if (value == null && optional) {
                        continue;
                    }
                    if (value == null) {
                        throw new ConfigException(file, path, "这个版本没有 " + name);
                    }
                    targets = List.of(value);
                }
                for (T target : targets) {
                    var mapping = new Mapping(String.valueOf(section.key()), target.getKey().asString(), written, flag);
                    var previous = matched.put(target, mapping);
                    if (!isTag) { conflicts.remove(target); }
                    if (previous != null && previous.flag != flag && isTag) {
                        conflicts.put(target, previous.source + " 与 " + written + " 对 " + mapping.object + " 的映射冲突，请单独指定此对象");
                    }
                    result[target.ordinal()] = flag;
                }
            }
        }
        if (!conflicts.isEmpty()) { throw new ConfigException(file, ConfigFiles.path(section), conflicts.values().iterator().next()); }
        mappings.addAll(matched.values());
        return result;
    }

    /// 值为 `none` 时表示不检查，用来取消默认映射。
    private static int flag(String file, String path, String text, FlagTable flags) throws ConfigException {
        if (text.equals("none")) {
            return NONE;
        }
        FlagKey key = Settings.parseFlag(text);
        int id = key == null ? -1 : flags.id(key);
        if (id < 0) {
            throw new ConfigException(file, path, "没有这项权限: " + text + "。能写哪些见 rules/flags/，不检查时写 none");
        }
        if (flags.isCategory(id)) {
            throw new ConfigException(file, path, text + " 是一整类，请写具体的一项，例如 " + flags.leaves(key).getFirst().path());
        }
        if (flags.kind(id) != FlagKind.PRIVILEGE) {
            throw new ConfigException(file, path, text + " 不是访客的权限，不能用在这里");
        }
        return id;
    }
}
