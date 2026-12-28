/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/// 维护费状态。冻结状态统一记在领地上，这里只记账。
///
/// @param nextChargeAt 下次扣费时间；为空表示还没有排期
/// @param arrears      欠款总额
/// @param arrearsSince 从什么时候开始欠费，宽限期从这里算起
/// @param exempt       管理员免除了这块领地的维护费
public record Upkeep(
        DomainId domain,
        @Nullable Instant nextChargeAt,
        Money arrears,
        @Nullable Instant arrearsSince,
        boolean exempt) {

    public Upkeep {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(arrears, "arrears");
        if ((arrearsSince != null) != (arrears.amount().signum() > 0)) {
            throw new IllegalArgumentException("有欠款时才有欠费时间: " + domain);
        }
    }

    public static Upkeep none(DomainId domain) {
        return new Upkeep(domain, null, Money.ZERO, null, false);
    }

    public boolean inArrears() {
        return arrearsSince != null;
    }

    public Upkeep scheduled(Instant next) {
        return new Upkeep(domain, next, arrears, arrearsSince, exempt);
    }

    public Upkeep owing(Money more, Instant now) {
        return new Upkeep(domain, nextChargeAt, arrears.plus(more), arrearsSince == null ? now : arrearsSince, exempt);
    }

    public Upkeep paid() {
        return new Upkeep(domain, nextChargeAt, Money.ZERO, null, exempt);
    }

    public Upkeep exempt(boolean exempt) {
        return new Upkeep(domain, nextChargeAt, arrears, arrearsSince, exempt);
    }
}
