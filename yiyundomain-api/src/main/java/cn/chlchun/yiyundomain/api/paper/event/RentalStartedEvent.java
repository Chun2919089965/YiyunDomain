/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.time.Instant;
import java.util.UUID;
import org.bukkit.event.HandlerList;

/// 已经租出。
public final class RentalStartedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID tenant;
    private final Instant expiresAt;

    public RentalStartedEvent(DomainView domain, Context context, UUID tenant, Instant expiresAt) {
        super(domain, context);
        this.tenant = tenant;
        this.expiresAt = expiresAt;
    }

    public UUID tenant() {
        return tenant;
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
