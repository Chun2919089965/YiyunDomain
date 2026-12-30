/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.economy.UpkeepPolicy;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;

/// 领地主页放不下的管理功能：不常用，但主人和管理者都要找得到。先是设置，再是交易，删除在最后。
final class MorePage extends DomainPage {

    MorePage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "more";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Domain current = record.domain();
        DomainSnapshot snapshot = view.snapshot();
        Rental rental = record.rental();
        if (!view.manages(current)) {
            screen.info(text("ui.need.manager"));
            return;
        }
        Component absent = view.isRemote(current) ? text("network.on_site") : null;
        screen.button("appearance", Icons.APPEARANCE).desc().blocked(denied(view, record, cn.chlchun.yiyundomain.api.Management.APPEARANCE))
                .opens(() -> new AppearancePage(domain));
        screen.button("set_teleport", Icons.SPAWN).desc().blocked(denied(view, record, cn.chlchun.yiyundomain.api.Management.TELEPORT)).blocked(absent).on((v, _) -> {
            View.Spot at = v.here();
            v.run(() -> v.services().domains().setTeleport(v.actor(), domain,
                    new Position(at.x() + 0.5, at.y(), at.z() + 0.5, at.yaw(), 0)),
                    changed -> v.notice(text("ui.domain.teleport_set", arg("domain", Texts.domain(changed)))));
        });
        if (view.dialog()) {
            screen.button("subdomains", Icons.SUBDOMAIN).desc()
                    .line("ui.subdomains.count", Bars.of(snapshot.children(domain).size(), view.limits(current).maxSubdomainsPerDomain()))
                    .opens(() -> new SubdomainsPage(domain));
            ManagePage.border(view, current, screen);
            if (role.atLeast(Role.OWNER)) {
                screen.button("regions", Icons.BORDER).desc().opens(() -> new RegionsPage(domain));
                if (rental == null || !rental.isLeased()) { trade(view, record, role, screen); }
            }
            if (view.services().domains().policies().upkeep().enabled() && UpkeepPolicy.isLiable(snapshot, current)) {
                boolean arrears = record.upkeep() != null && record.upkeep().inArrears();
                screen.button("upkeep", Icons.UPKEEP).desc().state(arrears ? "warning" : "").opens(() -> new UpkeepPage(domain));
            }
        }
        screen.button("history", Icons.TIME).desc().blocked(view.can(current, cn.chlchun.yiyundomain.api.Management.HISTORY)
                ? null : text("ui.need.manager")).on((next, _) -> HistoryPage.open(next, domain, false));
        if (record.resident(view.player()) != null && !(rental != null && view.player().equals(rental.tenant()))) {
            ManagePage.leave(view, current, screen);
        }
        if (role.atLeast(Role.OWNER)) {
            screen.button("delete", Icons.DELETE).desc().danger().blocked(rental != null && rental.isLeased()
                    ? text("failure.leased", arg("domain", Texts.domain(current))) : null).on((v, _) -> v.open(delete(v, current)));
        }
    }

    static void trade(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Domain current = record.domain();
        var domain = current.id();
        Rental rental = record.rental();
        Component denied = denied(view, record, role, Role.OWNER);
        Component status = Cards.trade(view, record);
        TradePolicy policy = view.services().domains().policies().trade();
        if (policy.saleEnabled()) {
            Screen.Builder.Item sell = screen.button("sell", Icons.SALE).desc().state(record.sale() != null ? "active" : "").blocked(denied)
                    .blocked(rental != null ? text("ui.more.sell.rented") : null).opens(() -> new SellPage(domain));
            if (record.sale() != null && status != null) {
                sell.line(status);
            }
        }
        if (policy.rentEnabled() && !current.isTopLevel()) {
            Screen.Builder.Item rent = screen.button("rent_out", Icons.RENT).desc().state(rental != null ? "active" : "").blocked(denied)
                    .blocked(view.balance() == null && !policy.freeRental() && rental == null ? text("failure.economy") : null)
                    .blocked(record.sale() != null ? text("ui.more.rent_out.for_sale") : null).opens(() -> new RentOutPage(domain));
            if (rental != null && status != null) {
                rent.line(status);
            }
        }
    }

    private ConfirmPage delete(View view, Domain current) {
        List<Component> lines = new ArrayList<>();
        lines.add(text("ui.more.delete.confirm", arg("domain", Texts.domain(current))));
        int subdomains = view.snapshot().sameOwnerSubtree(current, _ -> true).size() - 1;
        if (subdomains > 0) {
            lines.add(text("ui.more.delete.subdomains", arg("count", subdomains)));
        }
        Money arrears = DomainService.arrears(view.snapshot(), current);
        if (!arrears.isZero()) {
            lines.add(text("ui.more.delete.arrears", arg("money", view.money(arrears))));
        }
        Money refund = view.services().domains().deleteRefund(view.snapshot(), view.actor(), current);
        if (!refund.isZero()) {
            lines.add(text("ui.more.delete.refund", arg("money", view.money(refund))));
        }
        return new ConfirmPage(text("ui.more.delete"), lines, text("ui.more.delete"), v ->
                v.run(() -> v.services().domains().delete(v.actor(), domain), deleted -> {
                    v.close();
                    v.act((platform, player) -> platform.messages().send(player, text("delete.done",
                            arg("domain", Texts.domain(deleted))).append(Texts.refunded(refund.amount(), platform::money))));
                }));
    }
}
