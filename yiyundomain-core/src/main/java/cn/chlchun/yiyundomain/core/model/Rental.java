/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 子领地的出租条件，以及进行中的租约。出租的子领地必须是独立子领地。
///
/// @param tenantPreset    租户权限模板；为空时使用内置的"租户"
/// @param tenantMemberCap 租户最多能添加几名朋友，0 表示不允许
/// @param autoRelist      租约结束后是否按原条件自动重新挂牌
/// @param lease           进行中的租约；为空表示挂牌中、尚未出租
public record Rental(
        DomainId domain,
        Money price,
        Duration period,
        int maxPeriods,
        boolean autoRenewAllowed,
        @Nullable TemplateId tenantPreset,
        int tenantMemberCap,
        boolean autoRelist,
        MarketListing listing,
        LeasePlan plan,
        @Nullable Lease lease) {

    public Rental {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(listing);
        Objects.requireNonNull(plan);
        if (period.isZero() || period.isNegative() || period.getNano() != 0 || period.compareTo(Duration.ofDays(3660)) > 0) {
            throw new IllegalArgumentException("租期必须为正: " + period);
        }
        if (maxPeriods < plan.minimum() || maxPeriods > 100000) {
            throw new IllegalArgumentException("最长租期至少 1 个周期: " + maxPeriods);
        }
        if (tenantMemberCap < 0) {
            throw new IllegalArgumentException("租户成员上限不能为负数: " + tenantMemberCap);
        }
    }

    /// 新的出租条件，还没有租约。
    public static Rental terms(DomainId domain, Money price, Duration period, int maxPeriods, boolean autoRenewAllowed,
                               @Nullable TemplateId tenantPreset, int tenantMemberCap, boolean autoRelist) {
        return new Rental(domain, price, period, maxPeriods, autoRenewAllowed, tenantPreset, tenantMemberCap, autoRelist,
                MarketListing.open(Instant.EPOCH, Duration.ZERO, null), LeasePlan.DEFAULT, null);
    }

    /// 开始、更新或结束（`null`）租约，条件不变。
    public Rental with(@Nullable Lease lease) {
        return new Rental(domain, price, period, maxPeriods, autoRenewAllowed, tenantPreset, tenantMemberCap, autoRelist, listing, plan, lease);
    }

    public Rental offered(MarketListing listing, LeasePlan plan) {
        if (lease != null) {
            throw new IllegalStateException("生效中的合约不能改价");
        }
        return new Rental(domain, price, period, maxPeriods, autoRenewAllowed && plan.renewable(), tenantPreset,
                tenantMemberCap, autoRelist && listing.target() == null, listing, plan, null);
    }

    public boolean expired(Instant now) {
        return listing.expired(now) || plan.stopAt() != null && now.plus(period.multipliedBy(plan.minimum())).isAfter(plan.stopAt());
    }

    public @Nullable Rental transferredTo(UUID owner) {
        if (lease == null || lease.tenant().equals(owner)) {
            return null;
        }
        Lease retained = lease.guests().contains(owner) ? lease.withoutGuest(owner) : lease;
        return new Rental(domain, price, period, maxPeriods, autoRenewAllowed, null, tenantMemberCap, false,
                listing, plan, retained);
    }

    public @Nullable Rental relisted(Instant now) {
        if (!autoRelist || listing.target() != null) {
            return null;
        }
        Rental next = with(null).offered(MarketListing.open(now, listing.lifetime(), null), plan);
        return next.expired(now) ? null : next;
    }

    public @Nullable UUID tenant() {
        return lease == null ? null : lease.tenant();
    }

    public @Nullable Instant expiresAt() {
        return lease == null ? null : lease.expiresAt();
    }

    /// 是否有进行中的租约。出租期间出租人在这块子领地里按访客处理。
    public boolean isLeased() {
        return lease != null;
    }
}
