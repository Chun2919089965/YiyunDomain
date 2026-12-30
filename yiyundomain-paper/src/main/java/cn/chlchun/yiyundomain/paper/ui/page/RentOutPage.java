/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.model.LeasePlan;
import cn.chlchun.yiyundomain.core.model.MarketListing;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 设置出租条件。
final class RentOutPage extends DomainPage {

    private @Nullable UUID target;
    private boolean initialized;

    RentOutPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "rent_out";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Rental now = record.rental();
        TradePolicy policy = view.services().domains().policies().trade();
        if (!initialized) {
            target = now == null ? null : now.listing().target();
            initialized = true;
        }
        Component trade = Cards.trade(view, record);
        if (trade != null) {
            screen.info(trade);
        }
        screen.info(text("ui.rent_out.info"));
        if (!record.domain().settings().isIndependent()) {
            screen.info(text("ui.rent_out.independent"));
        }
        screen.amount("price", Icons.SALE, now != null ? now.price() : new Money(policy.minimumRent().amount().max(BigDecimal.valueOf(100)).min(policy.maximumRent().amount())),
                policy.maximumRent(), 10);
        LeasePlan plan = now == null ? LeasePlan.DEFAULT : now.plan();
        screen.amount("deposit", Icons.SALE, plan.deposit(), policy.maximumDeposit(), 10).desc()
                .line("ui.rent_out.deposit_state", text(policy.depositsEnabled() ? "ui.on" : "ui.off"));
        screen.amount("compensation", Icons.SALE, plan.compensation(), policy.maximumRent(), 10).desc();
        screen.toggle("reclaim", Icons.REMOVE, plan.reclaimAllowed()).desc();
        screen.input("period", Icons.TIME, TradeTime.format(now == null ? Duration.ofDays(7) : now.period()), 10).desc();
        screen.number("minimum", Icons.LIMIT, plan.minimum(), 1, 100000, 1).desc();
        screen.number("max_periods", Icons.LIMIT, now == null ? 4 : now.maxPeriods(), 1, 100000, 1).desc();
        screen.number("contract_cap", Icons.LIMIT, plan.maxContractPeriods(), 0, 100000, 1).desc();
        screen.input("stop_at", Icons.TIME, plan.stopAt() == null ? "" : plan.stopAt().toString(), 36).desc();
        screen.input("lifetime", Icons.TIME, TradeTime.format(now == null ? policy.listingLifetime() : now.listing().lifetime()), 10).desc();
        screen.toggle("renewable", Icons.REDO, plan.renewable()).desc();
        screen.button("target", target == null ? Icons.TRANSFER : Icon.head(target)).desc()
                .line("ui.sell.buyer_now", target == null ? text("ui.sell.anyone") : Component.text(view.name(target)))
                .on((current, _) -> {
                    if (target != null) {
                        target = null;
                        current.refresh();
                    } else {
                        current.open(new PlayerPicker(text("ui.rent_out.target"), player -> !player.equals(record.domain().owner()), (next, player) -> {
                            target = player;
                            next.back();
                        }));
                    }
                });
        List<Input.Option> presets = new ArrayList<>();
        presets.add(new Input.Option("tenant", text("preset.tenant")));
        view.mailbox().templates(view.player()).forEach(template ->
                presets.add(new Input.Option(template.id().toString(), Component.text(template.name()))));
        String chosen = now == null || now.tenantPreset() == null ? "tenant" : now.tenantPreset().toString();
        if (presets.stream().noneMatch(option -> option.value().equals(chosen))) {
            presets.add(new Input.Option(chosen, text("failure.no_template")));
        }
        screen.choice("permissions", Icons.PRESET, chosen, presets).desc();
        screen.number("guests", Icons.MEMBERS, now == null ? 2 : now.tenantMemberCap(), 0, 50, 1).desc();
        screen.toggle("auto_renew", Icons.REDO, now == null || now.autoRenewAllowed()).desc();
        screen.toggle("relist", Icons.RESET, now == null || now.autoRelist()).desc();
        screen.button("list", Icons.CONFIRM).label(text(now == null ? "ui.rent_out.list" : "ui.rent_out.update")).primary()
                .blocked(denied(view, record, role, Role.OWNER)).on((v, _) -> {
                    TemplateId template = v.mailbox().templates(v.player()).stream().map(Template::id)
                            .filter(id -> id.toString().equals(form().text("permissions"))).findFirst().orElse(null);
                    if (template == null && !form().text("permissions").equals("tenant")) {
                        v.fail(text("failure.no_template"));
                        return;
                    }
                    Rental terms;
                    try {
                        Instant stop = form().text("stop_at").isEmpty() ? null : OffsetDateTime.parse(form().text("stop_at")).toInstant();
                        LeasePlan selected = new LeasePlan((int) form().number("minimum"), (int) form().number("contract_cap"),
                                stop, form().on("renewable"), policy.leaseGrace(), policy.moveOut(), policy.refundOnQuit(),
                                form().money("deposit"), form().money("compensation"), form().on("reclaim"));
                        terms = Rental.terms(domain, form().money("price"), TradeTime.parse(form().text("period")),
                                (int) form().number("max_periods"), form().on("auto_renew"), template, (int) form().number("guests"),
                                target == null && form().on("relist")).offered(MarketListing.open(v.now(),
                                TradeTime.parse(form().text("lifetime")), target), selected);
                    } catch (IllegalArgumentException | DateTimeException | ArithmeticException invalid) {
                        v.fail(text("failure.trade_duration"));
                        return;
                    }
                    v.run(() -> v.services().rentals().list(v.actor(), terms), _ -> v.celebrate(text("ui.rent_out.done")));
                });
        if (now != null) {
            screen.button("withdraw", Icons.REMOVE).danger().on((v, _) ->
                    v.run(() -> v.services().rentals().withdraw(v.actor(), domain, now.listing().id()), _ -> {
                        v.back();
                        v.notice(text("ui.rent_out.withdrawn"));
                    }));
        }
    }
}
