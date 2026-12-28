package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainFlight.Policy;
import cn.chlchun.yiyundomain.api.paper.PaperFlight;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

public final class PlayerFlightChangeEvent extends PlayerEvent {
    public enum Action { POLICY_CHANGED, GRANTED, REVOKED, DENIED, PROTECTED }

    private static final HandlerList HANDLERS = new HandlerList();
    private final Action action;
    private final Policy previous;
    private final PaperFlight.State current;

    public PlayerFlightChangeEvent(Player player, Action action, Policy previous, PaperFlight.State current) {
        super(player);
        this.action = action;
        this.previous = previous;
        this.current = current;
    }

    public Action action() { return action; }
    public Policy previous() { return previous; }
    public PaperFlight.State current() { return current; }
    public static HandlerList getHandlerList() { return HANDLERS; }
    @Override public HandlerList getHandlers() { return HANDLERS; }
}
