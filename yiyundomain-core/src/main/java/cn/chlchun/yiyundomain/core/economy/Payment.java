/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.economy;

import cn.chlchun.yiyundomain.core.model.Money;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一笔收支。和触发它的修改一起生效：先扣款，再写库，写库失败就退回；提交成功之后才付给收款人。
///
/// @param kind     用途，例如 `create`、`rent`，写进历史记录
/// @param from     付款人；为空表示由服务器付出（例如缩小领地的退款）
/// @param to       收款人；为空表示服务器收走
/// @param fee      手续费，从收款人所得中扣除
/// @param optional 付款人余额不足时仍然继续，由服务器垫付。只用于必须完成的退款，例如领地被归档时退还租金
public record Payment(String kind, @Nullable UUID from, @Nullable UUID to, Money amount, Money fee, boolean optional) {

    public Payment {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(fee, "fee");
        if (fee.compareTo(amount) > 0) {
            throw new IllegalArgumentException("手续费不能超过金额");
        }
    }

    public static Payment charge(String kind, UUID from, Money amount) {
        return new Payment(kind, from, null, amount, Money.ZERO, false);
    }

    public static Payment refund(String kind, UUID to, Money amount) {
        return new Payment(kind, null, to, amount, Money.ZERO, false);
    }

    public static Payment transfer(String kind, UUID from, UUID to, Money amount, Money fee) {
        return new Payment(kind, from, to, amount, fee, false);
    }

    /// 收款人实际得到的金额。
    public BigDecimal received() {
        return amount.amount().subtract(fee.amount());
    }
}
