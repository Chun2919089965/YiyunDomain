/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 出售已经撤销或过期。
public final class SaleCancelledEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public SaleCancelledEvent(DomainView domain, Context context) {
        super(domain, context);
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
