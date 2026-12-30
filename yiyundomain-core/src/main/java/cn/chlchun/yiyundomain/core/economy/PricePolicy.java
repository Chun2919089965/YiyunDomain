/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.economy;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.ClaimModes;
import cn.chlchun.yiyundomain.core.model.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/// 圈地价格：线性、阶梯、递增三种计价可以同时使用。
///
/// @param modes          每个世界按体积还是按面积算
/// @param unitPrice      每格的价格
/// @param worldPrices    单独设置了单价的世界
/// @param tiers          阶梯，按 `upTo` 从小到大；超过一档的部分才按下一档计价，所以跨档时总价不会跳变
/// @param perDomain      每多拥有一块领地，新领地贵多少（0.1 表示第二块贵 10%、第三块贵 20%）
/// @param subdomainRate  子领地的价格系数，0 表示免费
/// @param refunds        删除和缩小时退多少
public record PricePolicy(
        ClaimModes modes,
        BigDecimal unitPrice,
        Map<UUID, BigDecimal> worldPrices,
        List<Tier> tiers,
        BigDecimal perDomain,
        BigDecimal subdomainRate,
        Refunds refunds, BigDecimal flatPrice) {

    public PricePolicy(ClaimModes modes, BigDecimal unitPrice, Map<UUID, BigDecimal> worldPrices, List<Tier> tiers,
                       BigDecimal perDomain, BigDecimal subdomainRate, Refunds refunds) {
        this(modes, unitPrice, worldPrices, tiers, perDomain, subdomainRate, refunds, unitPrice);
    }

    public BigDecimal unit(UUID world, boolean flat) { return worldPrices.getOrDefault(world, flat ? flatPrice : unitPrice); }

    /// 退款占实际花费的多少，0 到 1。按实际花的钱算：免费时圈的地不会因为后来定了价格就能换钱，涨价之后删掉也赚不到。
    ///
    /// @param delete 删除领地时
    /// @param shrink 缩小领地时，只算去掉的那部分
    public record Refunds(BigDecimal delete, BigDecimal shrink) {

        public static final Refunds NONE = new Refunds(BigDecimal.ZERO, BigDecimal.ZERO);

        public Refunds {
            for (BigDecimal rate : List.of(delete, shrink)) {
                if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
                    throw new IllegalArgumentException("退还的比例应当在 0 到 1 之间: " + rate);
                }
            }
        }
    }

    /// 阶梯的一档。
    ///
    /// @param upTo 这一档的上限（含）
    /// @param rate 单价系数
    public record Tier(long upTo, BigDecimal rate) {
    }

    public static final PricePolicy FREE = new PricePolicy(ClaimModes.CUBOID, BigDecimal.ZERO, Map.of(), List.of(),
            BigDecimal.ZERO, BigDecimal.ONE, Refunds.NONE);

    public PricePolicy {
        Objects.requireNonNull(modes, "modes");
        worldPrices = Map.copyOf(worldPrices);
        tiers = List.copyOf(tiers);
        nonNegative(unitPrice);
        nonNegative(flatPrice);
        worldPrices.values().forEach(PricePolicy::nonNegative);
        nonNegative(perDomain);
        nonNegative(subdomainRate);
        Objects.requireNonNull(refunds, "refunds");
        long previous = 0;
        for (Tier tier : tiers) {
            nonNegative(tier.rate());
            if (tier.upTo() <= previous) {
                throw new IllegalArgumentException("阶梯必须从小到大排列");
            }
            previous = tier.upTo();
        }
    }

    private static void nonNegative(BigDecimal value) {
        if (value.signum() < 0) {
            throw new IllegalArgumentException("价格和系数不能为负数: " + value);
        }
    }

    /// 哪里都不收钱。
    public boolean isFree() {
        return flatPrice.signum() == 0 && unitPrice.signum() == 0 && worldPrices.values().stream().allMatch(price -> price.signum() == 0);
    }

    /// 一块领地的基础价格，不含"第 N 块更贵"的部分。
    public Money base(UUID world, Cuboid bounds, boolean subdomain) {
        return base(world, modes.of(world).measure(bounds), subdomain);
    }

    public Money base(UUID world, DomainShape shape, boolean subdomain) {
        return base(world, modes.of(world).measure(shape), subdomain, shape.flat() || modes.of(world) == ClaimMode.FLAT);
    }

    /// 已按世界模式换算的计价格数。按格数试算和实际选区共用阶梯计价及舍入规则。
    public Money base(UUID world, long remaining, boolean subdomain) {
        return base(world, remaining, subdomain, modes.of(world) == ClaimMode.FLAT);
    }

    private Money base(UUID world, long remaining, boolean subdomain, boolean flat) {
        if (remaining < 0) { throw new IllegalArgumentException("计价格数不能为负数"); }
        BigDecimal unit = unit(world, flat);
        if (unit.signum() == 0) {
            return Money.ZERO;
        }
        BigDecimal weighted = BigDecimal.ZERO;
        long previous = 0;
        BigDecimal rate = BigDecimal.ONE;
        for (Tier tier : tiers) {
            rate = tier.rate();
            long inTier = Math.min(remaining, tier.upTo() - previous);
            weighted = weighted.add(rate.multiply(BigDecimal.valueOf(inTier)));
            remaining -= inTier;
            previous = tier.upTo();
            if (remaining == 0) {
                break;
            }
        }
        // 超过最后一档的部分沿用最后一档的系数。
        weighted = weighted.add(rate.multiply(BigDecimal.valueOf(remaining)));
        BigDecimal price = unit.multiply(weighted);
        return Money.rounded(subdomain ? price.multiply(subdomainRate) : price);
    }

    /// 新建领地的价格。
    ///
    /// @param owned 已经拥有的顶层领地数量
    public Money create(UUID world, Cuboid bounds, boolean subdomain, int owned) {
        return create(world, DomainShape.of(bounds), subdomain, owned);
    }

    public Money create(UUID world, DomainShape shape, boolean subdomain, int owned) {
        return create(base(world, shape, subdomain), subdomain, owned);
    }

    public Money create(Money base, boolean subdomain, int owned) {
        return subdomain ? base : Money.rounded(base.amount().multiply(
                BigDecimal.ONE.add(perDomain.multiply(BigDecimal.valueOf(owned)))));
    }

    /// 扩缩的差价：正数是要补的钱，按现在的价格算；负数是退款，按实际花的钱算。
    ///
    /// @param spent 这块领地实际花了多少
    public BigDecimal resize(UUID world, Cuboid from, Cuboid to, boolean subdomain, Money spent) {
        return resize(world, DomainShape.of(from), DomainShape.of(to), subdomain, spent);
    }

    public BigDecimal resize(UUID world, DomainShape from, DomainShape to, boolean subdomain, Money spent) {
        BigDecimal difference = base(world, to, subdomain).amount().subtract(base(world, from, subdomain).amount());
        return difference.signum() > 0 ? difference
                : refund(released(world, from, to, subdomain, spent), refunds.shrink()).amount().negate();
    }

    /// 缩小时，花费里属于去掉那部分的钱。按现在价格的比例分；现在不收钱时按大小分。
    public Money released(UUID world, Cuboid from, Cuboid to, boolean subdomain, Money spent) {
        return released(world, DomainShape.of(from), DomainShape.of(to), subdomain, spent);
    }

    public Money released(UUID world, DomainShape from, DomainShape to, boolean subdomain, Money spent) {
        BigDecimal before = base(world, from, subdomain).amount();
        BigDecimal after = base(world, to, subdomain).amount();
        if (before.signum() == 0) {
            ClaimMode mode = modes.of(world);
            before = BigDecimal.valueOf(mode.measure(from));
            after = BigDecimal.valueOf(mode.measure(to));
        }
        return after.compareTo(before) >= 0 ? Money.ZERO : new Money(spent.amount().multiply(before.subtract(after))
                .divide(before, Money.SCALE, RoundingMode.DOWN));
    }

    /// 删除时的退款，按实际花的钱算。
    public Money delete(Money spent) {
        return refund(spent, refunds.delete());
    }

    private static Money refund(Money spent, BigDecimal rate) {
        return new Money(spent.amount().multiply(rate).setScale(Money.SCALE, RoundingMode.DOWN));
    }
}
