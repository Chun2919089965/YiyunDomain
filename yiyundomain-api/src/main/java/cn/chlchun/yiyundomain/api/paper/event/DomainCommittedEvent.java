package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Operation;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class DomainCommittedEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Operation operation;

    public DomainCommittedEvent(Operation operation) {
        super(true);
        this.operation = operation;
    }

    public Operation operation() { return operation; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
