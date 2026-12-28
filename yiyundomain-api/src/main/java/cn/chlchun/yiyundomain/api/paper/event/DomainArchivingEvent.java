/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 即将归档：领地会从世界里移除，数据保留。附属可以在这里取消，先清理自己的东西。
public final class DomainArchivingEvent extends CancellableDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public DomainArchivingEvent(DomainView domain, Context context) {
        super(domain, context);
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
