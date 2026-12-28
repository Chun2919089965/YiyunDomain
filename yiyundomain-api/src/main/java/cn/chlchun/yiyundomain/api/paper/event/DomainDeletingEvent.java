/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 即将删除或永久清除。子领地一起删除时，每块触发一次。
public final class DomainDeletingEvent extends CancellableDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public DomainDeletingEvent(DomainView domain, Context context) {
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
