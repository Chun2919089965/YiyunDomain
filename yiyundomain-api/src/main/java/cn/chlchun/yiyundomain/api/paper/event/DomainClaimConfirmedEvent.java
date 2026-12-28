package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

public final class DomainClaimConfirmedEvent extends org.bukkit.event.player.PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID world;
    private final DomainShape shape;
    private final String name;

    public DomainClaimConfirmedEvent(Player player, UUID world, Cuboid bounds, String name) {
        this(player, world, DomainShape.of(bounds), name);
    }

    public DomainClaimConfirmedEvent(Player player, UUID world, DomainShape shape, String name) {
        super(player);
        this.world = world;
        this.shape = shape;
        this.name = name;
    }

    public UUID world() { return world; }
    public Cuboid bounds() { return shape.envelope(); }
    public DomainShape shape() { return shape; }
    public String name() { return name; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
