package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.MemberChange;
import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.event.HandlerList;

public final class DomainMemberChangedEvent extends DomainEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final MemberChange change;

    public DomainMemberChangedEvent(DomainView domain, Context context, MemberChange change) {
        super(domain, context);
        this.change = change;
    }

    public MemberChange change() { return change; }
    public boolean leftVoluntarily() {
        return change.removed() && context().action().equals("member.remove") && change.playerId().equals(actor().player());
    }
    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
