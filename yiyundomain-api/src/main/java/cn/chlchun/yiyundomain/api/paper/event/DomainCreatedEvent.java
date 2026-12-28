/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 领地已经创建或导入。
public final class DomainCreatedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public DomainCreatedEvent(DomainView domain, Context context) {
        super(domain, context);
    }

    public boolean isNormalCreation() { return context().isNormalCreation(); }

    public boolean isCreatedByOwner() { return domain().owner().equals(actor().player()); }

    public boolean isPersonalCreation() { return context().isPersonalCreation(domain().owner()); }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
