/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.util.Locale;

/// 领地名称的比较规则：全网唯一、**不区分大小写**（MySQL 默认排序规则不区分大小写，
/// PostgreSQL 区分，统一按小写比较才能在各种数据库上行为一致）。
public final class DomainNames {

    private DomainNames() {
    }

    /// 用于唯一性比较的规范形式。
    public static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
