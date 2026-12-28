/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.math.BigDecimal;
import org.bukkit.event.HandlerList;

/// 即将改变领地的范围。[#domain] 是修改之前的样子。
///
/// 价格是需要补的差价；缩小时为 0，退款不能修改。
public final class DomainResizingEvent extends PricedDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final DomainShape proposed;

    public DomainResizingEvent(DomainView domain, Context context, BigDecimal price, DomainShape proposed) {
        super(domain, context, price);
        this.proposed = proposed;
    }

    /// 新的范围。
    public Cuboid proposed() {
        return proposed.envelope();
    }

    public DomainShape proposedShape() {
        return proposed;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
