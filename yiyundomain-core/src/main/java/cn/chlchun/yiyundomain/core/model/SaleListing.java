/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 出售挂牌。
///
public record SaleListing(DomainId domain, Money price, boolean keepMembers, MarketListing listing) {
    public SaleListing {
        Objects.requireNonNull(domain);
        Objects.requireNonNull(price);
        Objects.requireNonNull(listing);
    }

    public SaleListing(DomainId domain, Money price, @Nullable UUID buyer, boolean keepMembers, Instant listedAt,
                       @Nullable Instant expiresAt) {
        this(domain, price, keepMembers, new MarketListing(cn.chlchun.yiyundomain.core.id.UuidV7.next(), listedAt, expiresAt, buyer));
    }

    public @Nullable UUID designatedBuyer() {
        return listing.target();
    }

    public Instant listedAt() {
        return listing.listedAt();
    }

    public @Nullable Instant expiresAt() {
        return listing.deadline();
    }

    public boolean isDirected() {
        return designatedBuyer() != null;
    }
}
