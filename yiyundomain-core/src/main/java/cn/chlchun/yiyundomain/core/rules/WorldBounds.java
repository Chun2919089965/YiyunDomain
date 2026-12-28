/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

/// 世界的高度范围（方块 Y 坐标，闭区间），由平台层从世界读取。
public record WorldBounds(int minY, int maxY) {

    /// 主世界的默认高度范围。
    public static final WorldBounds OVERWORLD = new WorldBounds(-64, 319);

    public WorldBounds {
        if (minY > maxY) {
            throw new IllegalArgumentException("minY 不能大于 maxY");
        }
    }
}
