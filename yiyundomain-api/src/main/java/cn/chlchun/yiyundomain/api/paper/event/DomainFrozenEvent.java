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

/// 增加了冻结原因。
public final class DomainFrozenEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Set<FreezeReason> added;

    public DomainFrozenEvent(DomainView domain, Context context, Set<FreezeReason> added) {
        super(domain, context);
        this.added = added;
    }

    /// 这次增加的原因；全部原因见 [DomainView#freezeReasons]。
    public Set<FreezeReason> added() {
        return added;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
