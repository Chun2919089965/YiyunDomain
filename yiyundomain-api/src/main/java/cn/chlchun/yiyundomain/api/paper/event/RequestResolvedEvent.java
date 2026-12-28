/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainMemberships.Request;
import cn.chlchun.yiyundomain.api.DomainMemberships.RequestStatus;
import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.UUID;
import org.bukkit.event.HandlerList;

/// 申请或邀请有了结果。
public final class RequestResolvedEvent extends DomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Request request;

    public RequestResolvedEvent(DomainView domain, Context context, Request request) {
        super(domain, context);
        this.request = request;
    }

    public Request request() {
        return request;
    }

    public RequestType type() {
        return RequestType.valueOf(request.kind().name());
    }

    public UUID requester() {
        return request.requester();
    }

    /// 是否同意；拒绝、撤回和过期都为 `false`。
    public boolean approved() {
        return request.status() == RequestStatus.APPROVED;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
