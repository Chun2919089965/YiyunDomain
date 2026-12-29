/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.network;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.ServerId;
import java.time.Instant;
import java.util.UUID;

/// 跨服传送票据。
///
/// @param action 到达之后做什么
/// @param bypass 发起时使用管理员资格，到达时仍需在目标服复核
/// @param cost   已经收取的费用，传送没有成功时退还
public record Ticket(UUID id, UUID player, DomainId domain, ServerId origin, ServerId target, Action action,
                     boolean bypass, Money cost, Instant expiresAt) {

    /// 到达之后做什么。
    public enum Action {
        NONE,
        /// 开始调整领地范围。
        RESIZE,
        /// 显示领地边界。
        BORDER
    }
}
