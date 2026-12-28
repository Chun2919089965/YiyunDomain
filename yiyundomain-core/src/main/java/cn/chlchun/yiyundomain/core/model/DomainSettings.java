/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

/// 子领地设置。对顶层领地没有意义。
///
/// @param inheritMembers 父领地的主人、管理者和成员在本领地同样生效
/// @param inheritRules   本领地没有设置（"继承"）的环境规则和访客规则沿用父领地
public record DomainSettings(boolean inheritMembers, boolean inheritRules) {

    /// 默认：两项继承都开启。
    public static final DomainSettings DEFAULT = new DomainSettings(true, true);

    /// 独立子领地：两项继承都关闭，用于出租、出售的子领地。
    public static final DomainSettings INDEPENDENT = new DomainSettings(false, false);

    public boolean isIndependent() {
        return !inheritMembers && !inheritRules;
    }
}
