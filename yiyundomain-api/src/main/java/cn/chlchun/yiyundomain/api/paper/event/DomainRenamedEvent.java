/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 已经改名。
public final class DomainRenamedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String previousName;

    public DomainRenamedEvent(DomainView domain, Context context, String previousName) {
        super(domain, context);
        this.previousName = previousName;
    }

    public String previousName() {
        return previousName;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
