package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.DomainOperations.PaymentDetail;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class DomainPaymentEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Context context;
    private final DomainId domainId;
    private final PaymentDetail payment;

    public DomainPaymentEvent(Context context, DomainId domainId, PaymentDetail payment) {
        super(true);
        this.context = context;
        this.domainId = domainId;
        this.payment = payment;
    }

    public Context context() { return context; }
    public DomainId domainId() { return domainId; }
    public PaymentDetail payment() { return payment; }

    public static HandlerList getHandlerList() { return HANDLERS; }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }
}
