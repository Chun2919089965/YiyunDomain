/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.math.BigDecimal;
import java.util.Objects;

/// 金额，不能为负数。
public record Money(BigDecimal amount) implements Comparable<Money> {

    public static final Money ZERO = new Money(BigDecimal.ZERO);

    public Money {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("金额不能为负数: " + amount);
        }
    }

    /// 保留的小数位数。
    public static final int SCALE = 2;

    /// 四舍五入到最小货币单位。
    public static Money rounded(BigDecimal amount) {
        return new Money(amount.setScale(SCALE, java.math.RoundingMode.HALF_UP));
    }

    public long minorUnits() {
        return amount.movePointRight(SCALE).longValueExact();
    }

    public static Money fromMinor(long units) {
        return units == 0 ? ZERO : new Money(BigDecimal.valueOf(units, SCALE));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Money money && compareTo(money) == 0;
    }

    @Override
    public int hashCode() {
        return amount.stripTrailingZeros().hashCode();
    }

    public Money plus(Money other) {
        return new Money(amount.add(other.amount));
    }

    /// 减去 `other`，不够减时为 0。
    public Money minus(Money other) {
        return new Money(amount.subtract(other.amount).max(BigDecimal.ZERO));
    }

    public Money times(long count) {
        return new Money(amount.multiply(BigDecimal.valueOf(count)));
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public static Money of(String amount) {
        return new Money(new BigDecimal(amount));
    }

    @Override
    public int compareTo(Money other) {
        return amount.compareTo(other.amount);
    }
}
