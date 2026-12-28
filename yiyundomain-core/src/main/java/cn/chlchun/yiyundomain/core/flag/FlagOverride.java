/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.flag;

import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import org.jspecify.annotations.Nullable;

/// 服主在 `flags/` 中对单个 flag 的覆盖。字段为空表示沿用注册时的值。
///
/// @param enabled      `false` 表示在全服禁用：普通行为放行，能力不授予
/// @param defaultValue 覆盖默认值
/// @param visibility   覆盖 UI 可见级别
public record FlagOverride(@Nullable Boolean enabled, @Nullable Boolean defaultValue,
                           @Nullable FlagVisibility visibility, @Nullable Boolean forced, boolean grantOwner) {

    public FlagOverride(@Nullable Boolean enabled, @Nullable Boolean defaultValue, @Nullable FlagVisibility visibility,
                        @Nullable Boolean forced) {
        this(enabled, defaultValue, visibility, forced, false);
    }

    public FlagOverride(@Nullable Boolean enabled, @Nullable Boolean defaultValue, @Nullable FlagVisibility visibility) {
        this(enabled, defaultValue, visibility, null);
    }

    public static FlagOverride disabled() {
        return new FlagOverride(false, null, null);
    }

    public static FlagOverride defaultValue(boolean value) {
        return new FlagOverride(null, value, null);
    }
}
