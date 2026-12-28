package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.Optional;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

public final class PlayerDomainChangedEvent extends org.bukkit.event.player.PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Optional<DomainView> previous;
    private final Optional<DomainView> current;

    public PlayerDomainChangedEvent(Player player, Optional<DomainView> previous, Optional<DomainView> current) {
        super(player);
        this.previous = previous;
        this.current = current;
    }

    public Optional<DomainView> previous() { return previous; }
    public Optional<DomainView> current() { return current; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
