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
import java.util.Arrays;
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

    private Interactions(int[] blocks, int[] items, int[] entities, Map<String, Integer> custom) {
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
        return new Interactions(
                section(file, root.node("interact-block"), flags, Material.values().length,
                        key -> Bukkit.getTag(Tag.REGISTRY_BLOCKS, key, Material.class), Interactions::material),
                section(file, root.node("use-item-on-block"), flags, Material.values().length,
                        key -> Bukkit.getTag(Tag.REGISTRY_ITEMS, key, Material.class), Interactions::material),
                section(file, root.node("interact-entity"), flags, EntityType.values().length,
                        key -> Bukkit.getTag(Tag.REGISTRY_ENTITY_TYPES, key, EntityType.class),
                        Registry.ENTITY_TYPE::get),
                custom(file, root.node("craftengine"), flags));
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
            int size, Function<NamespacedKey, @Nullable Tag<T>> tags, Function<NamespacedKey, @Nullable T> single)
            throws ConfigException {
        int[] result = new int[size];
        Arrays.fill(result, NONE);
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
                targets.forEach(target -> result[target.ordinal()] = flag);
            }
        }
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
            throw new ConfigException(file, path, "没有这项权限: " + text + "。能写哪些见 flags/，不检查时写 none");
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
