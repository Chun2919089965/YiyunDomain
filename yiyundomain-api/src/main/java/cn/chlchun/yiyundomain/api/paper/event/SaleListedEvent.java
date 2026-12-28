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

/// 已经挂牌出售，或者改了价格。
public final class SaleListedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final BigDecimal price;

    public SaleListedEvent(DomainView domain, Context context, BigDecimal price) {
        super(domain, context);
        this.price = price;
    }

    public BigDecimal price() {
        return price;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
