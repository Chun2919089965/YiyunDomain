/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import net.kyori.adventure.text.Component;

/// 主菜单，`/yd` 打开。
public final class MainPage extends Page {
    private boolean expanded;

    @Override
    public String id() {
        return "main";
    }

    @Override
    public Screen render(View view) {
        DomainSnapshot snapshot = view.snapshot();
        View.Spot spot = view.here();
        LimitProfile limits = view.limits();
        DomainRules.Usage usage = DomainRules.usage(snapshot, view.player(), spot.world(), limits);
        DomainRules.Slots slots = usage.slots(limits);
        Component count = Bars.of(slots.used(), slots.max());
        Screen.Builder screen = Screen.of(this, text("ui.main.title"), Icon.head(view.player()));
        screen.info("ui.main.count", count);
        screen.info("ui.main.area", Bars.of(usage.area(), limits.areaBudget()));
        BigDecimal balance = view.balance();
        if (balance != null) {
            screen.info("ui.main.balance", view.money(balance));
        }
        Domain here = snapshot.at(spot.world(), spot.x(), spot.y(), spot.z());
        screen.info("ui.main.now", here == null ? text("ui.main.now.wilderness") : Texts.domain(here));
        var domains = screen.button("domains", Icons.HOME).desc().line("ui.main.count", count).amount(usage.active());
        if (!view.dialog()) { domains.line("ui.main.joined", Component.text(snapshot.joinedCount(view.player()))); }
        domains.opens(() -> new DomainsPage(DomainsPage.Filter.OWNED))
                .shortcut(view, "owned", "joined", (next, _) -> next.open(new DomainsPage(DomainsPage.Filter.MEMBER)));
        screen.button("create", view.wandIcon()).desc().primary()
                .blocked(view.has(Permissions.CREATE) ? null : text("ui.need.permission")).opens(CreatePage::new);
        Screen.Builder.Item nearby = screen.button("nearby", Icons.MAP).desc();
        if (here != null) {
            nearby.line(text("ui.main.nearby.inside", arg("domain", Texts.domain(here)))).line(Cards.whose(view, here));
        } else {
            nearby.line(NearbyPage.nearest(view));
        }
        nearby.opens(NearbyPage::new).shortcut(view, "nearby", here == null ? null : "here", (next, _) -> {
            var position = next.here();
            var current = next.snapshot().at(position.world(), position.x(), position.y(), position.z());
            if (current == null) { next.refresh(); } else { next.open(new ManagePage(current.id())); }
        });
        boolean first = !view.isAdmin() && snapshot.ownedIds(view.player()).isEmpty() && snapshot.joinedCount(view.player()) == 0
                && snapshot.book(view.player()) == null && view.hasButton(id(), "expand") && view.hasText(id(), "ui.main.start");
        if (first && !expanded) {
            screen.info(text("ui.main.start", arg("wand", view.wand())));
            screen.button("expand", Icons.MORE).on((next, _) -> { expanded = true; next.refresh(); });
        } else {
            RosterSummary.shortcuts(view, screen);
            screen.button("access", Icons.ROLES).desc().opens(AccessPage::new)
                    .shortcut(view, "access", "grant", (next, _) -> next.open(new GrantPage()));
        }
        TradePolicy trade = view.services().domains().policies().trade();
        screen.button("market", Icons.SALE).desc()
                .blocked(trade.saleEnabled() || trade.rentEnabled() ? null : text("failure.trade_disabled"))
                .opens(() -> new MarketPage(trade.saleEnabled()))
                .shortcut(view, trade.saleEnabled() ? "sales" : "rentals", trade.saleEnabled() && trade.rentEnabled() ? "rent" : null,
                        (next, _) -> next.open(new MarketPage(false)));
        int pending = view.mailbox().attention(view.player()).size();
        screen.argument("domain_count", Component.text(usage.active())).argument("slots_used", Component.text(slots.used()))
                .argument("slots_limit", Component.text(slots.max())).argument("area", Component.text(usage.area()))
                .argument("balance", balance == null ? Component.empty() : view.money(balance))
                .argument("has_balance", Component.text(balance != null)).argument("is_admin", Component.text(view.isAdmin()))
                .argument("domain", here == null ? text("ui.main.now.wilderness") : Texts.domain(here))
                .argument("in_domain", Component.text(here != null)).argument("pending", Component.text(pending))
                .argument("has_pending", Component.text(pending > 0));
        screen.button("inbox", Icons.INBOX).line(pending == 0 ? text("ui.main.inbox.empty") : text("ui.main.inbox.pending", arg("count", pending)))
                .amount(pending).state(pending > 0 ? "unread" : "").opens(InboxPage::new)
                .shortcut(view, "inbox", pending > 0 ? "pending" : null, (next, _) -> next.open(new InboxPage(true)));
        screen.button("preferences", Icons.PREFERENCES).desc().opens(PreferencesPage::new);
        if (view.isAdmin()) {
            screen.button("admin", Icons.ADMIN).desc().opens(AdminPage::new);
        }
        view.extend(id(), null, screen);
        return screen.build();
    }
}
