/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import java.util.List;
import java.util.Map;

/// 一份限额档案。
///
/// @param permissions 匹配其中任一权限；默认档案为空列表
/// @param base           没有单独设置的世界使用的限额
/// @param worlds         单独设置的世界，键是世界名
/// @param ancestry 从 default 到当前档案的继承链，经济规则复用这条链，不再匹配权限
public record Tier(
        String name,
        List<String> permissions,
        List<String> ancestry,
        Map<String, String> sources,
        Map<String, String> sourcePaths,
        int priority,
        LimitProfile base,
        Map<String, LimitProfile> worlds,
        cn.chlchun.yiyundomain.core.rules.AccessLimits access,
        TeleportRule teleport) {

    /// 这里只限制传送行为，费用由 economy.yml 决定。
    public record TeleportRule(boolean enabled, int cooldownSeconds, int warmupSeconds) {
    }

    public Tier {
        permissions = List.copyOf(permissions);
        ancestry = List.copyOf(ancestry);
        sources = Map.copyOf(sources);
        sourcePaths = Map.copyOf(sourcePaths);
        worlds = Map.copyOf(worlds);
    }

    public LimitProfile limits(String world) {
        return worlds.getOrDefault(world, base);
    }
}
