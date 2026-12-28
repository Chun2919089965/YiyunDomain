package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Teleport;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class DomainTeleportedEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Teleport teleport;

    public DomainTeleportedEvent(Teleport teleport) {
        super(!Bukkit.isPrimaryThread());
        this.teleport = teleport;
    }

    public Teleport teleport() { return teleport; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
