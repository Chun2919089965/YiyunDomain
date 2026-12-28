package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.FlagChange;
import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

public final class DomainFlagChangedEvent extends DomainEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final FlagChange change;

    public DomainFlagChangedEvent(DomainView domain, Context context, FlagChange change) {
        super(domain, context);
        this.change = change;
    }

    public FlagChange change() { return change; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
