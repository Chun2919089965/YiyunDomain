/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.flag;

/// flag 在 UI 中的可见级别。
public enum FlagVisibility {
    /// 分类，或没有细分的权限：显示在权限设置的第一页。
    BASIC,
    /// 分类里的具体权限：点进分类后显示。
    ADVANCED,
    /// 只有管理员能看到和修改。
    ADMIN
}
