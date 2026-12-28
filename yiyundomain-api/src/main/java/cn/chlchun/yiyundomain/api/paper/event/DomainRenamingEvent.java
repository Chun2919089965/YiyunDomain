/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 即将改名。
public final class DomainRenamingEvent extends CancellableDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String newName;

    public DomainRenamingEvent(DomainView domain, Context context, String newName) {
        super(domain, context);
        this.newName = newName;
    }

    public String newName() {
        return newName;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
