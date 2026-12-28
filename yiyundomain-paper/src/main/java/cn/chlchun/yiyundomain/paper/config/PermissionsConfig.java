/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.paper.craftengine.CraftEngineBridge;
import cn.chlchun.yiyundomain.paper.ui.FlagMenus;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

final class PermissionsConfig {
    record Resolved(FlagTable flags, FlagMenus flagMenus) {}

    static Resolved resolve(ConfigFiles files, Function<Map<FlagKey, FlagOverride>, FlagTable> registry) throws ConfigException {
        return new FlagDirectory(files).load(registry.apply(Map.of()));
    }

    static FlagOverride override(String file, ConfigurationNode node) throws ConfigException {
        Boolean admin = bool(file, node.node("admin-only"));
        return new FlagOverride(bool(file, node.node("enabled")), behavior(file, node.node("default"), false),
                admin == null ? null : admin ? FlagVisibility.ADMIN : FlagVisibility.ADVANCED,
                behavior(file, node.node("force"), true), Boolean.TRUE.equals(bool(file, node.node("grant-owner"))));
    }

    private static @Nullable Boolean bool(String file, ConfigurationNode node) throws ConfigException {
        return node.virtual() ? null : ConfigFiles.map(file, node, Boolean.class);
    }

    private static @Nullable Boolean behavior(String file, ConfigurationNode node, boolean optional) throws ConfigException {
        if (node.virtual() || optional && node.getString("").equalsIgnoreCase("none")) {
            return null;
        }
        return switch (node.getString("").toLowerCase(Locale.ROOT)) {
            case "allow" -> true;
            case "deny" -> false;
            default -> throw new ConfigException(file, ConfigFiles.path(node), "只能写 allow、deny" + (optional ? " 或 none" : ""));
        };
    }

    /// 一段"权限: allow 或 deny"。
    static RuleSet rules(String file, ConfigurationNode section) throws ConfigException {
        Settings.require(section.virtual() || section.isMap(), file, ConfigFiles.path(section), "请分行填写权限名和 allow 或 deny");
        RuleSet.Builder rules = RuleSet.builder();
        for (Map.Entry<Object, ? extends ConfigurationNode> entry : section.childrenMap().entrySet()) {
            ConfigurationNode node = entry.getValue();
            TriState value = switch (node.getString("").toLowerCase(Locale.ROOT)) {
                case "allow" -> TriState.ALLOW;
                case "deny" -> TriState.DENY;
                default -> throw new ConfigException(file, ConfigFiles.path(node), "只能写 allow（允许）或 deny（不允许）");
            };
            rules.set(key(file, ConfigFiles.path(node), entry.getKey().toString()), value);
        }
        return rules.build();
    }

    private static FlagKey key(String file, String path, String text) throws ConfigException {
        FlagKey key = Settings.parseFlag(text);
        if (key == null) {
            throw new ConfigException(file, path, "不是权限的名字: " + text);
        }
        return key;
    }

    /// 报告写错名字的权限。
    static void checkNames(ConfigFiles files, String file, String path, Iterable<FlagKey> keys, FlagTable flags) {
        for (FlagKey key : keys) {
            // 列表里有它，但没有装 CraftEngine 时没有作用。
            if (flags.id(key) < 0 && !key.equals(CraftEngineBridge.FURNITURE)) {
                String near = KnownKeys.nearest(name(key), flags.keys().stream().map(PermissionsConfig::name).toList());
                files.warn(file, path + "." + name(key), "没有 " + name(key) + " 这项权限，已经忽略" + (near == null ? "" : "。是不是想写 " + near + "？"));
            }
        }
    }

    private static String name(FlagKey key) {
        return key.namespace().equals(FlagKey.BUILTIN_NAMESPACE) ? key.path() : key.asString();
    }

    /// 某个世界的规则叠加在所有世界的上面。先展开分类再合并，这样世界里写的整类也能盖过单独的一项。
    static RuleSet overlay(FlagTable flags, RuleSet base, RuleSet over) {
        if (base.isEmpty() || over.isEmpty()) {
            return over.isEmpty() ? base : over;
        }
        RuleSet.Builder result = RuleSet.builder();
        flags.expand(base).values().forEach(result::set);
        flags.expand(over).values().forEach(result::set);
        return result.build();
    }
}
