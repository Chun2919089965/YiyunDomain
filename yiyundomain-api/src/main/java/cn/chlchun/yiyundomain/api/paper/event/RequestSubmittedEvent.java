package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainMemberships.Request;
import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

public final class RequestSubmittedEvent extends DomainEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Request request;

    public RequestSubmittedEvent(DomainView domain, Context context, Request request) {
        super(domain, context);
        this.request = request;
    }

    public Request request() { return request; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
