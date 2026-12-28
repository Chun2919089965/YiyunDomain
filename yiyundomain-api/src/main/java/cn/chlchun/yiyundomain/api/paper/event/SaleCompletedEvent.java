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

/// 已经成交。[#domain] 的主人是买家。
public final class SaleCompletedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID seller;
    private final BigDecimal price;

    public SaleCompletedEvent(DomainView domain, Context context, UUID seller, BigDecimal price) {
        super(domain, context);
        this.seller = seller;
        this.price = price;
    }

    public UUID seller() {
        return seller;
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
