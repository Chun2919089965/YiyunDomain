/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import java.util.Set;
import org.bukkit.event.HandlerList;

/// 解除了冻结原因。还有其他原因时，领地仍然是冻结状态。
public final class DomainUnfrozenEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Set<FreezeReason> lifted;

    public DomainUnfrozenEvent(DomainView domain, Context context, Set<FreezeReason> lifted) {
        super(domain, context);
        this.lifted = lifted;
    }

    /// 这次解除的原因。
    public Set<FreezeReason> lifted() {
        return lifted;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
