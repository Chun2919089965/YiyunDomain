/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.economy;

import cn.chlchun.yiyundomain.core.model.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;

/// 出售与出租的规则。
///
/// @param feeRate          交易手续费率，从卖家所得中扣除
/// @param resaleCooldown   买到领地后多久才能再次出售
/// @param offerLifetime    定向转让的有效期
/// @param checkSize        买家是否要满足单块领地的尺寸上限
/// @param leaseGrace       自动续租扣款失败后的宽限期
/// @param refundOnQuit     租户主动退租时是否退还剩余租金
public record TradePolicy(
        boolean saleEnabled,
        boolean rentEnabled,
        Money minPrice,
        Money maxPrice,
        BigDecimal feeRate,
        Duration resaleCooldown,
        Duration offerLifetime,
        boolean checkSize,
        Duration leaseGrace,
        boolean refundOnQuit,
        Duration listingLifetime,
        Duration moveOut,
        Duration minimumPeriod,
        boolean freeRental,
        boolean depositsEnabled, Money minimumRent, Money maximumRent, Money maximumDeposit, Duration maximumPeriod) {

    public TradePolicy(boolean saleEnabled, boolean rentEnabled, Money minPrice, Money maxPrice, BigDecimal feeRate,
                       Duration resaleCooldown, Duration offerLifetime, boolean checkSize, Duration leaseGrace, boolean refundOnQuit,
                       Duration listingLifetime, Duration moveOut, Duration minimumPeriod, boolean freeRental, boolean depositsEnabled) {
        this(saleEnabled, rentEnabled, minPrice, maxPrice, feeRate, resaleCooldown, offerLifetime, checkSize, leaseGrace,
                refundOnQuit, listingLifetime, moveOut, minimumPeriod, freeRental, depositsEnabled, Money.ZERO, maxPrice, maxPrice, Duration.ofDays(3660));
    }

    public TradePolicy(boolean saleEnabled, boolean rentEnabled, Money minPrice, Money maxPrice, BigDecimal feeRate,
                       Duration resaleCooldown, Duration offerLifetime, boolean checkSize, Duration leaseGrace, boolean refundOnQuit,
                       Duration listingLifetime, Duration moveOut, Duration minimumPeriod, boolean freeRental) {
        this(saleEnabled, rentEnabled, minPrice, maxPrice, feeRate, resaleCooldown, offerLifetime, checkSize,
                leaseGrace, refundOnQuit, listingLifetime, moveOut, minimumPeriod, freeRental, false);
    }

    public TradePolicy(boolean saleEnabled, boolean rentEnabled, Money minPrice, Money maxPrice, BigDecimal feeRate,
                       Duration resaleCooldown, Duration offerLifetime, boolean checkSize, Duration leaseGrace, boolean refundOnQuit) {
        this(saleEnabled, rentEnabled, minPrice, maxPrice, feeRate, resaleCooldown, offerLifetime, checkSize,
                leaseGrace, refundOnQuit, Duration.ofDays(30), Duration.ZERO, Duration.ofMinutes(1), false);
    }

    public static final TradePolicy DEFAULT = new TradePolicy(true, true, Money.ZERO, Money.of("1000000000"),
            BigDecimal.ZERO, Duration.ZERO, Duration.ofDays(7), false, Duration.ofDays(3), false);

    public TradePolicy {
        if (minimumRent.compareTo(maximumRent) > 0 || minimumPeriod.compareTo(maximumPeriod) > 0 || maximumPeriod.compareTo(Duration.ofDays(3660)) > 0) {
            throw new IllegalArgumentException("租金或租期上下限无效，最长 3660 天");
        }
        if (listingLifetime.isNegative() || leaseGrace.isNegative() || moveOut.isNegative() || offerLifetime.isNegative()
                || minimumPeriod.compareTo(Duration.ofMinutes(1)) < 0 || minimumPeriod.compareTo(Duration.ofDays(3660)) > 0
                || leaseGrace.compareTo(Duration.ofDays(3650)) > 0 || moveOut.compareTo(Duration.ofDays(3650)) > 0
                || listingLifetime.compareTo(Duration.ofDays(3650)) > 0 || offerLifetime.compareTo(Duration.ofDays(3650)) > 0) {
            throw new IllegalArgumentException("交易或租赁时长超出范围");
        }
        if (minPrice.compareTo(maxPrice) > 0) {
            throw new IllegalArgumentException("最低价格不能高于最高价格");
        }
        if (feeRate.signum() < 0 || feeRate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("手续费率必须在 0 到 1 之间");
        }
    }

    public Money fee(Money price) {
        return new Money(price.amount().multiply(feeRate).setScale(Money.SCALE, RoundingMode.DOWN));
    }
}
