package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainEconomy.Phase;
import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.UUID;
import org.bukkit.event.HandlerList;

public final class LeasePhaseChangedEvent extends DomainEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID contract;
    private final UUID tenant;
    private final Phase previous;
    private final Phase current;

    public LeasePhaseChangedEvent(DomainView domain, Context context, UUID contract, UUID tenant, Phase previous, Phase current) {
        super(domain, context);
        this.contract = contract;
        this.tenant = tenant;
        this.previous = previous;
        this.current = current;
    }

    public UUID contract() {
        return contract;
    }

    public UUID tenant() {
        return tenant;
    }

    public Phase previous() {
        return previous;
    }

    public Phase current() {
        return current;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
