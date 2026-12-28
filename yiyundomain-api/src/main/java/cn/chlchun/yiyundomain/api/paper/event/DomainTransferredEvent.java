/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.UUID;
import org.bukkit.event.HandlerList;

/// 已经过户，包括成交的出售。
public final class DomainTransferredEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID previousOwner;

    public DomainTransferredEvent(DomainView domain, Context context, UUID previousOwner) {
        super(domain, context);
        this.previousOwner = previousOwner;
    }

    public UUID previousOwner() {
        return previousOwner;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
