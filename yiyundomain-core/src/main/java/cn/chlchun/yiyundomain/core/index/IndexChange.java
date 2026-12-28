/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.index;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import org.jspecify.annotations.Nullable;

/// 一次索引变更。`oldBounds` 为空表示新增，`newBounds` 为空表示移除，两者都有表示移动或改深度。
///
/// @param slot  领地在快照 `DomainTable` 中的下标
/// @param depth 新的嵌套深度（移除时忽略）
public record IndexChange(int slot, @Nullable Cuboid oldBounds, @Nullable Cuboid newBounds, int depth) {

    public IndexChange {
        if (slot < 0) {
            throw new IllegalArgumentException("slot 不能为负数: " + slot);
        }
        if (oldBounds == null && newBounds == null) {
            throw new IllegalArgumentException("新旧范围不能都为空");
        }
    }

    public static IndexChange add(int slot, Cuboid bounds, int depth) {
        return new IndexChange(slot, null, bounds, depth);
    }

    public static IndexChange remove(int slot, Cuboid bounds) {
        return new IndexChange(slot, bounds, null, 0);
    }

    public static IndexChange move(int slot, Cuboid oldBounds, Cuboid newBounds, int depth) {
        return new IndexChange(slot, oldBounds, newBounds, depth);
    }
}
