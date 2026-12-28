/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 范围已经改变。
public final class DomainResizedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final DomainShape previous;

    public DomainResizedEvent(DomainView domain, Context context, DomainShape previous) {
        super(domain, context);
        this.previous = previous;
    }

    /// 原来的范围。
    public Cuboid previous() {
        return previous.envelope();
    }

    public DomainShape previousShape() {
        return previous;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
