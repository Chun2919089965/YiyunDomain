package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

public final class DomainTeleportingEvent extends PlayerDomainEvent implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID operationId;
    private boolean cancelled;

    public DomainTeleportingEvent(Player player, DomainView domain, UUID operationId) {
        super(player, domain);
        this.operationId = operationId;
    }

    public UUID operationId() { return operationId; }

    @Override
    public boolean isCancelled() { return cancelled; }

    @Override
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
