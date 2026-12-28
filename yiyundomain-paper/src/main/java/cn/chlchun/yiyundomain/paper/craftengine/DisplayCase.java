/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import java.util.Set;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Location;
import org.jspecify.annotations.Nullable;

/// CE 脚本可以替换整个方块行为。通过方块标签声明展示柜的交互和占地，三种摆法共用同一套权限。
enum DisplayCase {
    SINGLE("display_case"),
    ROOT("display_case_root"),
    WING("display_case_wing");

    private final Key tag;

    DisplayCase(String name) {
        tag = Key.of("yiyundomain:" + name);
    }

    static @Nullable DisplayCase of(ImmutableBlockState state) {
        Set<Key> tags = state.settings().tags();
        if (tags.contains(ROOT.tag)) {
            return ROOT;
        }
        if (tags.contains(WING.tag)) {
            return WING;
        }
        return tags.contains(SINGLE.tag) ? SINGLE : null;
    }

    /// 主格的右侧是副格，副格 facing 指向远离主格的方向。只计算坐标，不加载相邻区块。
    @Nullable Location other(ImmutableBlockState state, Location at) {
        if (this == SINGLE) {
            return null;
        }
        Property<?> property = state.getProperty("facing");
        if (property == null || !(state.get(property) instanceof Direction facing)) {
            return null;
        }
        Direction offset = this == ROOT ? facing.clockWise() : facing.opposite();
        return at.clone().add(offset.stepX(), 0, offset.stepZ());
    }
}
