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

/// 已经扣了维护费或补缴了欠费。
public final class UpkeepChargedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID payer;
    private final BigDecimal amount;

    public UpkeepChargedEvent(DomainView domain, Context context, UUID payer, BigDecimal amount) {
        super(domain, context);
        this.payer = payer;
        this.amount = amount;
    }

    public UUID payer() {
        return payer;
    }

    public BigDecimal amount() {
        return amount;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
