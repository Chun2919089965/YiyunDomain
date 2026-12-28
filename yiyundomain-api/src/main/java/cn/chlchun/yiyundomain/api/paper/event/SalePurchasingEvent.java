/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.math.BigDecimal;
import java.util.UUID;
import org.bukkit.event.HandlerList;

/// 即将成交。
public final class SalePurchasingEvent extends CancellableDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID buyer;
    private final BigDecimal price;

    public SalePurchasingEvent(DomainView domain, Context context, UUID buyer, BigDecimal price) {
        super(domain, context);
        this.buyer = buyer;
        this.price = price;
    }

    public UUID buyer() {
        return buyer;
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
