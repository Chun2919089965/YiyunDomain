/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.economy;

import java.time.Duration;

/// 不活跃处理。
///
/// @param after 主人多久没有上线就冻结
/// @param grace 冻结之后多久归档
public record InactivityPolicy(boolean enabled, Duration after, Duration grace) {

    public static final InactivityPolicy DISABLED = new InactivityPolicy(false, Duration.ofDays(60), Duration.ofDays(30));
}
