/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.util.Map;
import java.util.UUID;

/// 各个世界的圈地方式。
///
/// 只跟着世界走，不分权限组：维护费和退款要在主人不在线时计算，同一块领地的价格也不能因为谁来操作而不同。
///
/// @param standard 没有单独设置的世界
public record ClaimModes(ClaimMode standard, Map<UUID, ClaimMode> worlds) {

    public static final ClaimModes CUBOID = new ClaimModes(ClaimMode.CUBOID, Map.of());
    public static final ClaimModes FLAT = new ClaimModes(ClaimMode.FLAT, Map.of());

    public ClaimModes {
        worlds = Map.copyOf(worlds);
    }

    public ClaimMode of(UUID world) {
        return worlds.getOrDefault(world, standard);
    }
}
