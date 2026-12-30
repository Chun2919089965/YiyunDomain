/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.economy;

import cn.chlchun.yiyundomain.core.mail.MailPolicy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import java.util.function.Function;

/// 全部可以热重载的经营规则。
///
/// @param discounts 主人的维护费折扣系数，1 表示不打折；主人可能不在线，由平台层按上次在线时的限额档案给出
public record Policies(
        PricePolicy price,
        TradePolicy trade,
        UpkeepPolicy upkeep,
        InactivityPolicy inactivity,
        MailPolicy mail,
        Function<UUID, BigDecimal> discounts,
        Function<UUID, BigDecimal> claims,
        Function<UUID, BigDecimal> fees,
        Promotion promotion, boolean denyUnpaid, @Nullable Campaigns campaigns) {

    @FunctionalInterface
    public interface Campaigns {
        Promotion select(UUID player, UUID world, int owned, Instant now);
    }

    public Policies(PricePolicy price, TradePolicy trade, UpkeepPolicy upkeep, InactivityPolicy inactivity, MailPolicy mail,
                    Function<UUID, BigDecimal> discounts, Function<UUID, BigDecimal> claims, Function<UUID, BigDecimal> fees, Promotion promotion) {
        this(price, trade, upkeep, inactivity, mail, discounts, claims, fees, promotion, false, null);
    }

    public Policies(PricePolicy price, TradePolicy trade, UpkeepPolicy upkeep, InactivityPolicy inactivity,
                    MailPolicy mail, Function<UUID, BigDecimal> discounts) {
        this(price, trade, upkeep, inactivity, mail, discounts, _ -> BigDecimal.ONE, _ -> BigDecimal.ONE, Promotion.NONE);
    }

    public record Promotion(boolean enabled, String name, BigDecimal rate, boolean stack,
                            @Nullable Instant start, @Nullable Instant end) {
        public static final Promotion NONE = new Promotion(false, "", BigDecimal.ONE, false, null, null);

        public boolean active(Instant now) {
            return enabled && (start == null || !now.isBefore(start)) && (end == null || now.isBefore(end));
        }

        public BigDecimal apply(BigDecimal profile, Instant now) {
            if (!active(now)) {
                return profile;
            }
            return stack ? profile.multiply(rate) : profile.min(rate);
        }
    }

    public BigDecimal feeRate(UUID seller) {
        return trade.feeRate().multiply(fees.apply(seller));
    }

    public static final Policies DEFAULT = new Policies(PricePolicy.FREE, TradePolicy.DEFAULT, UpkeepPolicy.DISABLED,
            InactivityPolicy.DISABLED, MailPolicy.DEFAULT, _ -> BigDecimal.ONE);
}
