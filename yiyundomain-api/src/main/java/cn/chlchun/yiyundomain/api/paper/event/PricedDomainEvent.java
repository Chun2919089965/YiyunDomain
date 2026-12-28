/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.math.BigDecimal;

/// 可以调整价格的修改。
public abstract class PricedDomainEvent extends CancellableDomainEvent {

    private BigDecimal price;

    protected PricedDomainEvent(DomainView domain, Context context, BigDecimal price) {
        super(domain, context);
        this.price = price;
    }

    /// 要收的钱；不收费时为 0。
    public final BigDecimal price() {
        return price;
    }

    /// 修改价格。由管理员或控制台发起、没有付款人时不起作用。
    public final void price(BigDecimal price) {
        if (price.signum() < 0) {
            throw new IllegalArgumentException("价格不能是负数: " + price);
        }
        this.price = price;
    }
}
