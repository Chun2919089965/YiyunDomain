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

/// 即将过户，包括直接转让和管理员指定；出售见 [SalePurchasingEvent]。
public final class DomainTransferringEvent extends CancellableDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID newOwner;

    public DomainTransferringEvent(DomainView domain, Context context, UUID newOwner) {
        super(domain, context);
        this.newOwner = newOwner;
    }

    public UUID newOwner() {
        return newOwner;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
