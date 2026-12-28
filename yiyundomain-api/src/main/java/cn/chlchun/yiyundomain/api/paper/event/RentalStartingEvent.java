/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.bukkit.event.HandlerList;

/// 即将出租。
public final class RentalStartingEvent extends CancellableDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID tenant;
    private final BigDecimal price;
    private final Instant expiresAt;

    public RentalStartingEvent(DomainView domain, Context context, UUID tenant, BigDecimal price, Instant expiresAt) {
        super(domain, context);
        this.tenant = tenant;
        this.price = price;
        this.expiresAt = expiresAt;
    }

    public UUID tenant() {
        return tenant;
    }

    /// 租户预付的总额。
    public BigDecimal price() {
        return price;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
