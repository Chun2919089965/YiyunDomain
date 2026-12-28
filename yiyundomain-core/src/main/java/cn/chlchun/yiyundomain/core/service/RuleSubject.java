/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import java.util.UUID;

/// 规则作用的对象。
public sealed interface RuleSubject {

    /// 环境规则。
    record Environment() implements RuleSubject {}

    /// 访客规则。
    record Guest() implements RuleSubject {}

    /// 成员的单独设置，优先于他的身份。
    record OfMember(UUID player) implements RuleSubject {}
}
