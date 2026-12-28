/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 外部保护区：出生点保护区、WorldGuard 区域等，由平台层实现。
///
/// 在写线程上调用，实现必须只读取预先缓存的数据，不能访问世界。
@FunctionalInterface
public interface ProtectedAreas {

    ProtectedAreas NONE = (world, bounds) -> null;

    /// 与范围冲突的保护区来源（例如 `spawn`、`worldguard:region_id`）；没有冲突时返回 `null`。
    @Nullable String conflict(UUID world, Cuboid bounds);
}
