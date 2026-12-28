package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.DomainOperations.RoleChange;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class DomainRoleChangedEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Context context;
    private final RoleChange change;

    public DomainRoleChangedEvent(Context context, RoleChange change) {
        super(true);
        this.context = context;
        this.change = change;
    }

    public Context context() { return context; }
    public RoleChange change() { return change; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
