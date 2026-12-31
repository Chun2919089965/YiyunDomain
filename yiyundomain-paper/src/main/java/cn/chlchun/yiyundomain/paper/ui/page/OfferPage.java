/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.RentalService;
import cn.chlchun.yiyundomain.core.service.SaleService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.util.List;
import net.kyori.adventure.text.Component;

/// 购买或租用的确认页，从市场、招牌、收件箱进入。
public final class OfferPage extends DomainPage {

    public OfferPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "offer";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Domain current = record.domain();
        if (current.appearance().description() != null) {
            screen.info(Texts.playerText(current.appearance().description()));
        }
        Cards.head(view, current, screen);
        BigDecimal balance = view.balance();
        SaleListing sale = record.sale();
        Rental rental = record.rental();
        if (!record.offeredTo(view.player(), view.now())) {
            screen.info(text("failure.not_listed"));
            return;
        }
        if (sale != null) {
            buy(view, record, sale, screen);
        } else if (rental != null && !rental.isLeased()) {
            rent(view, record, rental, screen);
        } else {
            screen.info(text("failure.not_listed"));
        }
        if (balance != null) {
            screen.info("ui.main.balance", view.money(balance));
        }
        screen.button("visit", Icons.TELEPORT).desc().blocked(view.has(Permissions.TELEPORT) ? null : text("ui.need.permission"))
                .on((v, _) -> {
                    v.close();
                    v.act((platform, player) -> platform.teleports().start(player, current));
                });
    }

    private void buy(View view, DomainRecord record, SaleListing sale, Screen.Builder screen) {
        screen.info("ui.offer.price", sale.price().isZero() ? text("ui.offer.gift") : view.money(sale.price()));
        var snapshot = view.snapshot();
        var revisions = SaleService.revisions(snapshot, domain);
        int children = revisions.size() - 1;
        List<Rental> leases = revisions.keySet().stream().map(snapshot::record).filter(java.util.Objects::nonNull)
                .filter(DomainRecord::isLeased).map(DomainRecord::rental).toList();
        Money prepaid = leases.stream().map(lease -> RentalService.refund(lease, view.now())).reduce(Money.ZERO, Money::plus);
        Component obligations = text("ui.offer.obligations", arg("count", leases.size()), arg("amount", view.money(prepaid)));
        screen.info(obligations);
        if (!leases.isEmpty()) {
            Money deposits = leases.stream().map(lease -> lease.plan().deposit()).reduce(Money.ZERO, Money::plus);
            Money compensation = leases.stream().map(lease -> lease.plan().compensation()).reduce(Money.ZERO, Money::plus);
            screen.info("ui.offer.held", view.money(deposits));
            screen.info("ui.offer.liability", view.money(compensation));
            screen.info("ui.offer.last", Component.text(leases.stream().map(Rental::expiresAt).max(java.time.Instant::compareTo).orElseThrow().toString()));
        }
        if (sale.expiresAt() != null) {
            screen.info("ui.market.deadline", Texts.relative(sale.expiresAt(), view.now()));
        }
        if (children > 0) {
            screen.info("ui.offer.children", Component.text(children));
        }
        screen.info(text(sale.keepMembers() ? "ui.offer.members_kept" : "ui.offer.members_removed"));
        List<Failure> problems = view.services().sales().checkPurchase(view.snapshot(), view.player(), record, view.limits());
        screen.button("buy", Icons.CONFIRM).label(text(sale.price().isZero() ? "ui.offer.accept" : "ui.offer.buy")).primary()
                .blocked(problems.isEmpty() ? null : view.failures(problems)).on((v, _) -> v.open(new ConfirmPage(
                        text("ui.offer.title", arg("domain", Texts.domain(record.domain()))), List.of(obligations, text("ui.offer.buy.confirm",
                        arg("domain", Texts.domain(record.domain())), arg("price", v.money(sale.price())))), text("ui.confirm"), confirmed ->
                        confirmed.run(() -> confirmed.services().sales().buy(confirmed.actor(), domain, sale, confirmed.limits(), revisions), bought -> {
                            confirmed.back();
                            confirmed.replace(new ManagePage(domain));
                            confirmed.celebrate(text("ui.offer.bought", arg("domain", Texts.domain(bought))));
                        }))));
        if (sale.isDirected()) {
            screen.button("decline", Icons.REMOVE).danger().on((v, _) ->
                    v.run(() -> v.services().sales().withdraw(v.actor(), domain, sale.listing().id()), _ -> v.back()));
        }
    }

    private void rent(View view, DomainRecord record, Rental rental, Screen.Builder screen) {
        screen.info("ui.offer.rent", text("ui.offer.per", arg("price", view.money(rental.price())), arg("period", Texts.duration(rental.period()))));
        screen.info("ui.offer.longest", Texts.duration(rental.period().multipliedBy(rental.maxPeriods())));
        screen.info("ui.offer.guests", Component.text(rental.tenantMemberCap()));
        var plan = rental.plan();
        RuleSet rules = view.services().rentals().tenantRules(rental);
        if (view.player().equals(rental.listing().target())) {
            screen.button("decline", Icons.REMOVE).danger().on((current, _) -> current.run(() ->
                    current.services().rentals().decline(current.actor(), domain, rental.listing().id()), _ -> current.back()));
        }
        screen.info("ui.rent_out.minimum", Component.text(plan.minimum()));
        screen.info("ui.rent_out.renewable", text(plan.renewable() ? "ui.on" : "ui.off"));
        screen.info("ui.rent_out.deposit", view.money(plan.deposit()));
        screen.info("ui.rent_out.reclaim", text(plan.reclaimAllowed() ? "ui.on" : "ui.off"));
        screen.info("ui.rent_out.compensation", view.money(plan.compensation()));
        screen.info("ui.offer.refund", text(plan.refundOnQuit() ? "ui.on" : "ui.off"));
        screen.info("ui.offer.grace", plan.grace().isZero() ? text("ui.off") : Texts.duration(plan.grace()));
        screen.info("ui.offer.move_out", plan.moveOut().isZero() ? text("ui.off") : Texts.duration(plan.moveOut()));
        var end = plan.endsAt(view.now(), rental.period());
        if (end != null) {
            screen.info("ui.rent_out.stop_at", Component.text(end.toString()));
        }
        if (rental.listing().deadline() != null) {
            screen.info("ui.market.deadline", Texts.relative(rental.listing().deadline(), view.now()));
        }
        if (!rules.isEmpty()) {
            screen.info("ui.rent_out.permissions", Component.join(net.kyori.adventure.text.JoinConfiguration.separator(text("ui.separator")),
                    rules.values().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                            .filter(entry -> !FlightEntry.duplicate(entry.getKey(), rules))
                            .map(entry -> FlightEntry.preview(entry.getKey(), rules,
                                    Component.text(entry.getValue() == cn.chlchun.yiyundomain.api.flag.TriState.ALLOW ? "+" : "−")
                                            .append(Texts.flag(entry.getKey())))).toList()));
        }
        screen.number("periods", Icons.TIME, plan.minimum(), plan.minimum(), rental.maxPeriods(), 1).desc(arg("period", Texts.duration(rental.period())));
        if (rental.autoRenewAllowed()) {
            screen.toggle("auto_renew", Icons.REDO, false).desc();
        }
        int periods = (int) form().number("periods");
        List<Failure> problems = view.services().rentals().checkRent(record, view.player(), periods);
        screen.button("rent", Icons.CONFIRM).desc(arg("price", view.money(rental.price().times(periods).plus(plan.deposit())))).primary()
                .blocked(problems.isEmpty() ? null : view.failures(problems)).on((v, _) -> {
                    int count = (int) form().number("periods");
                    boolean renew = rental.autoRenewAllowed() && form().on("auto_renew");
                    v.open(new ConfirmPage(text("ui.offer.title", arg("domain", Texts.domain(record.domain()))), List.of(text("ui.offer.deposit_note", arg("price", v.money(plan.deposit()))), text("ui.offer.auto_state", arg("state", text(renew ? "ui.on" : "ui.off"))),
                            text("ui.offer.rent.confirm",
                            arg("domain", Texts.domain(record.domain())), arg("time", Texts.duration(rental.period().multipliedBy(count))),
                            arg("price", v.money(rental.price().times(count).plus(plan.deposit()))))), text("ui.confirm"), confirmed -> confirmed.run(() ->
                            confirmed.services().rentals().rent(confirmed.actor(), rental, count, renew, record.domain().version(), rules), rented -> {
                        confirmed.back();
                        confirmed.replace(new ManagePage(domain));
                        confirmed.celebrate(text("ui.offer.rented", arg("domain", Texts.domain(rented))));
                    })));
                });
    }
}
