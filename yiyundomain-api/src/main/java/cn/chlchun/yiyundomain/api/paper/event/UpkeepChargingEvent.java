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

/// 即将扣维护费。
///
/// 要免除这一次，把价格改成 0；取消事件时这一期仍然没有结清，下一分钟会再试。
public final class UpkeepChargingEvent extends PricedDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID payer;

    public UpkeepChargingEvent(DomainView domain, Context context, BigDecimal price, UUID payer) {
        super(domain, context, price);
        this.payer = payer;
    }

    public UUID payer() {
        return payer;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
