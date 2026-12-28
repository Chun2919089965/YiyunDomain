/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 修改了其他内容，例如规则、成员、外观、附加数据。
public final class DomainModifiedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String action;

    public DomainModifiedEvent(DomainView domain, Context context, String action) {
        super(domain, context);
        this.action = action;
    }

    /// 操作名，和历史记录里的一致。
    public String action() {
        return action;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
