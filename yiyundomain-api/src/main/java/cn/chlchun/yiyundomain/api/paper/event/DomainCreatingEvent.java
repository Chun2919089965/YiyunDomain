/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.math.BigDecimal;
import org.bukkit.event.HandlerList;

/// 即将创建一块领地。[#domain] 是提议的内容，还没有生效。
public final class DomainCreatingEvent extends PricedDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public DomainCreatingEvent(DomainView domain, Context context, BigDecimal price) {
        super(domain, context, price);
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
