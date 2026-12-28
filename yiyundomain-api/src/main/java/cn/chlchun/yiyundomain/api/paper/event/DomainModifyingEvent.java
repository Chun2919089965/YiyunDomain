/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

/// 即将修改其他内容，例如规则、成员、外观。
public final class DomainModifyingEvent extends CancellableDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String action;

    public DomainModifyingEvent(DomainView domain, Context context, String action) {
        super(domain, context);
        this.action = action;
    }

    /// 操作名，例如 `rule`、`member.add`，和历史记录里的一致。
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
