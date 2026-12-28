/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.RenewalLimit;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.LeaseQuote;
import cn.chlchun.yiyundomain.core.service.LeaseRef;
import cn.chlchun.yiyundomain.core.service.RentalService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;

/// 进行中的租约：租户续租、邀请朋友、退租；出租人收回。
final class LeasePage extends DomainPage {

    LeasePage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "lease";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Rental rental = record.rental();
        Lease lease = rental == null ? null : rental.lease();
        if (lease == null) {
            screen.info(text("failure.not_leased"));
            return;
        }
        UUID tenant = lease.tenant();
        boolean mine = tenant.equals(view.player());
        if (!mine && !role.atLeast(Role.OWNER)) {
            screen.info(text("failure.not_tenant"));
            return;
        }
        screen.info("ui.lease.contract", Component.text(lease.contractId().toString()));
        screen.info("ui.rent_out.deposit", view.money(rental.plan().deposit()));
        screen.info("ui.rent_out.reclaim", text(rental.plan().reclaimAllowed() ? "ui.on" : "ui.off"));
        screen.info("ui.rent_out.compensation", view.money(rental.plan().compensation()));
        screen.info("ui.lease.invoice", Component.text(lease.invoiceNumber()));
        screen.info("ui.lease.signed", Component.text(lease.startedAt().toString()));
        var cap = rental.plan().endsAt(lease.startedAt(), rental.period());
        if (cap != null) {
            screen.info("ui.rent_out.stop_at", Component.text(cap.toString()));
        }
        if (lease.moveOutUntil() != null) {
            screen.info(text("ui.lease.move_out", arg("time", Texts.relative(lease.moveOutUntil(), view.now()))));
        }
        screen.info("ui.lease.landlord", Component.text(view.name(record.domain().owner())));
        screen.info("ui.lease.tenant", Component.text(view.name(tenant)));
        screen.info("ui.offer.rent", text("ui.offer.per", arg("price", view.money(rental.price())), arg("period", Texts.duration(rental.period()))));
        screen.info("ui.members.expires", Texts.relative(lease.expiresAt(), view.now()));
        if (lease.graceUntil() != null) {
            screen.info(text("ui.lease.grace", arg("time", Texts.relative(lease.graceUntil(), view.now()))));
        }
        BigDecimal balance = view.balance();
        if (balance != null && mine) {
            screen.info("ui.main.balance", view.money(balance));
        }
        if (mine) {
            tenant(view, record, rental, lease, screen);
        }
        if (role.atLeast(Role.OWNER) && !mine && lease.moveOutUntil() == null) {
            Money refund = RentalService.reclaimAmount(rental, view.now());
            screen.button("reclaim", Icons.REMOVE).blocked(rental.plan().reclaimAllowed() || view.actor().bypassChecks() ? null : text("failure.reclaim_locked")).desc(arg("price", view.money(refund))).danger().on((v, _) -> v.open(new ConfirmPage(
                    text("ui.lease.reclaim"), List.of(text("ui.lease.reclaim.confirm", arg("player", v.name(tenant)),
                    arg("price", v.money(refund)))), text("ui.lease.reclaim"), confirmed ->
                    confirmed.run(() -> confirmed.services().rentals().reclaim(confirmed.actor(), domain, LeaseRef.of(record)), _ -> {
                        confirmed.back();
                        confirmed.back();
                        confirmed.notice(text("ui.lease.reclaimed"));
                    }))));
        }
    }

    private void tenant(View view, DomainRecord record, Rental rental, Lease lease, Screen.Builder screen) {
        LeaseRef expected = LeaseRef.of(record);
        if (lease.moveOutUntil() == null && rental.plan().renewable()) {
            screen.number("periods", Icons.TIME, 1, 1, rental.maxPeriods(), 1).desc();
            screen.button("renew", Icons.TIME).desc(arg("price", view.money(rental.price())), arg("period", Texts.duration(rental.period()))).primary()
                    .on((current, _) -> {
                        int count = (int) form().number("periods");
                        LeaseQuote quote = LeaseQuote.calculate(rental, current.now(), count);
                        if (quote == null) {
                            current.fail(text("failure.rental_max_periods"));
                            return;
                        }
                        current.open(new ConfirmPage(text("ui.lease.renew"), List.of(text("ui.lease.renew_confirm",
                                arg("count", count), arg("price", current.money(quote.amount())), arg("until", quote.until().toString()))),
                                text("ui.confirm"), confirmed -> confirmed.run(() -> confirmed.services().rentals()
                                .renew(confirmed.actor(), domain, count, expected), _ -> {
                                    confirmed.back();
                                    confirmed.celebrate(text("ui.lease.renewed"));
                                })));
                    });
            if (rental.autoRenewAllowed()) {
                Money maximum = Money.fromMinor(Long.MAX_VALUE);
                RenewalLimit limit = lease.limit();
                screen.toggle("auto_renew", Icons.REDO, lease.autoRenew()).desc();
                screen.toggle("limited", Icons.LIMIT, limit.remaining() != null).desc();
                screen.amount("budget", Icons.SALE, limit.remaining() == null ? Money.ZERO : limit.remaining(), maximum, 10).desc();
                screen.amount("reserve", Icons.LIMIT, limit.reserve(), maximum, 10).desc();
                screen.button("save_limit", Icons.SAVE).on((current, _) -> {
                    RenewalLimit selected = new RenewalLimit(form().on("limited") ? form().money("budget") : null, form().money("reserve"));
                    current.run(() -> current.services().rentals().setAutoRenew(current.actor(), domain,
                            form().on("auto_renew"), selected, expected), _ -> {
                        form().clear();
                        current.refresh();
                        current.notice(text("ui.lease.saved"));
                    });
                });
            }
        }
        List<UUID> guests = List.copyOf(lease.guests());
        screen.list(text("ui.lease.no_guests"));
        screen.info("ui.lease.guests", Bars.of(guests.size(), rental.tenantMemberCap()));
        for (UUID guest : guests) {
            screen.entry("guest_" + guest, Icon.head(guest), Component.text(view.name(guest))).hint(text("ui.lease.remove_hint")).on((v, _) ->
                    v.run(() -> v.services().rentals().removeGuest(v.actor(), domain, guest, expected), _ -> v.refresh()));
        }
        screen.button("add_guest", Icons.ADD).desc().blocked(lease.moveOutUntil() != null ? text("failure.offer_expired") : null).blocked(guests.size() >= rental.tenantMemberCap() ? text("failure.tenant_member_cap") : null)
                .on((v, _) -> v.open(new PlayerPicker(text("ui.lease.add_guest"), player -> !lease.houses(player)
                        && !player.equals(record.domain().owner()), (next, player) -> next.run(() -> next.services().rentals()
                        .addGuest(next.actor(), domain, player, next.limits(record.domain()), expected), _ -> next.back()))));
        Money refund = rental.plan().refundOnQuit() ? RentalService.refund(rental, view.now()) : Money.ZERO;
        screen.button("quit", Icons.LEAVE).desc().danger().on((v, _) -> v.open(new ConfirmPage(text("ui.lease.quit"),
                List.of(text("ui.lease.quit.confirm", arg("domain", Texts.domain(record.domain()))),
                        text("ui.lease.refund_preview", arg("price", v.money(refund.plus(rental.plan().deposit()))))), text("ui.lease.quit"), confirmed ->
                confirmed.run(() -> confirmed.services().rentals().quit(confirmed.actor(), domain, expected), _ -> confirmed.close()))));
    }
}
