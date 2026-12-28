/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.UUID;
import org.bukkit.event.HandlerList;

/// 租约已经结束：到期、退租、收回，或者领地被归档。
public final class RentalEndedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID tenant;

    public RentalEndedEvent(DomainView domain, Context context, UUID tenant) {
        super(domain, context);
        this.tenant = tenant;
    }

    /// 原来的租户。
    public UUID tenant() {
        return tenant;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
