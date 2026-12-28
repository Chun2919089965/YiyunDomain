/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainActor;
import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.Event;

/// 本服的一次领地修改。
public abstract class DomainEvent extends Event {

    private final DomainView domain;
    private final Context context;

    protected DomainEvent(DomainView domain, Context context) {
        super(true);
        this.domain = domain;
        this.context = context;
    }

    /// 有关的领地，不可变。
    public final DomainView domain() {
        return domain;
    }

    /// 谁发起的。
    public final DomainActor actor() {
        return context.actor();
    }

    public final Context context() {
        return context;
    }
}
