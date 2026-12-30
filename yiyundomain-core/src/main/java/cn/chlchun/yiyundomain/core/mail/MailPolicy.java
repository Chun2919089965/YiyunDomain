/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.mail;

import cn.chlchun.yiyundomain.core.model.RoleId;
import java.time.Duration;

/// 收件箱的规则。
///
/// @param requestLifetime 申请多久没有处理就作废
/// @param deniedCooldown  被拒绝后多久才能再次申请
/// @param retention       已读条目保留多久
/// @param newcomer        主人没有另外选择时，新成员的身份
public record MailPolicy(Duration requestLifetime, Duration deniedCooldown, Duration retention, Duration unreadRetention, RoleId newcomer) {

    public MailPolicy(Duration requestLifetime, Duration deniedCooldown, Duration retention, RoleId newcomer) {
        this(requestLifetime, deniedCooldown, retention, Duration.ZERO, newcomer);
    }

    public static final MailPolicy DEFAULT = new MailPolicy(Duration.ofDays(7), Duration.ofHours(12), Duration.ofDays(30),
            RoleId.VISITOR);
}
