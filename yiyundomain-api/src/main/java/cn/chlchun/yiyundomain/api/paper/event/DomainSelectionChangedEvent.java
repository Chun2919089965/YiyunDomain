package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainPlayers.Selection;
import java.util.Optional;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

public final class DomainSelectionChangedEvent extends org.bukkit.event.player.PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Optional<Selection> previous;
    private final Optional<Selection> current;

    public DomainSelectionChangedEvent(Player player, Optional<Selection> previous, Optional<Selection> current) {
        super(player);
        this.previous = previous;
        this.current = current;
    }

    public Optional<Selection> previous() { return previous; }
    public Optional<Selection> current() { return current; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
