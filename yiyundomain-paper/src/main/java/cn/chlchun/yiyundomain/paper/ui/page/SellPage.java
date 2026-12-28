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
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 出售或定向转让。
final class SellPage extends DomainPage {

    private @Nullable UUID buyer;

    SellPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "sell";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        SaleListing sale = record.sale();
        TradePolicy policy = view.services().domains().policies().trade();
        if (sale != null) {
            Component trade = Cards.trade(view, record);
            if (trade != null) {
                screen.info(trade);
            }
            screen.info("ui.sell.listed", Texts.relative(sale.listedAt(), view.now()));
            if (sale.expiresAt() != null) {
                screen.info("ui.members.expires", Texts.relative(sale.expiresAt(), view.now()));
            }
            screen.info("ui.sell.keep", text(sale.keepMembers() ? "ui.on" : "ui.off"));
            screen.button("withdraw", Icons.REMOVE).desc().danger().on((v, _) ->
                    v.run(() -> v.services().sales().withdraw(v.actor(), domain, sale.listing().id()), _ -> v.notice(text("ui.sell.withdrawn"))));
            return;
        }
        screen.info(text("ui.sell.info"));
        screen.info("ui.sell.range", text("ui.card.from_to", arg("from", view.money(policy.minPrice())), arg("to", view.money(policy.maxPrice()))));
        if (policy.feeRate().signum() > 0) {
            screen.info("ui.sell.fee", text("format.percent", arg("value", view.services().domains().policies().feeRate(record.domain().owner())
                    .movePointRight(2).stripTrailingZeros().toPlainString())));
        }
        int children = view.snapshot().sameOwnerSubtree(record.domain(), _ -> true).size() - 1;
        if (children > 0) {
            screen.info(text("ui.sell.children", arg("count", children)));
        }
        screen.amount("price", Icons.SALE, new Money(policy.minPrice().amount().max(BigDecimal.valueOf(100))), policy.maxPrice(), 10);
        screen.input("lifetime", Icons.TIME, "", 10).desc();
        screen.toggle("keep_members", Icons.MEMBERS, false).desc();
        screen.button("buyer", buyer == null ? Icons.TRANSFER : Icon.head(buyer)).desc()
                .line("ui.sell.buyer_now", buyer == null ? text("ui.sell.anyone") : Component.text(view.name(buyer)))
                .on((v, _) -> {
                    if (buyer != null) {
                        buyer = null;
                        v.refresh();
                    } else {
                        v.open(new PlayerPicker(text("ui.sell.buyer"), player -> !player.equals(record.domain().owner()), (next, player) -> {
                            buyer = player;
                            next.back();
                        }));
                    }
                });
        screen.button("list", Icons.CONFIRM).label(text(buyer == null ? "ui.sell.list" : "ui.sell.offer")).primary()
                .blocked(denied(view, record, role, Role.OWNER)).on((v, _) -> {
                    Money price = form().money("price");
                    boolean keep = form().on("keep_members");
                    java.time.Duration lifetime;
                    try {
                        lifetime = form().text("lifetime").isEmpty() ? (buyer == null ? policy.listingLifetime() : policy.offerLifetime())
                                : TradeTime.parse(form().text("lifetime"));
                    } catch (IllegalArgumentException invalid) {
                        v.fail(text("failure.trade_duration"));
                        return;
                    }
                    v.run(() -> v.services().sales().list(v.actor(), domain, price, buyer, keep, lifetime),
                            _ -> v.celebrate(text(buyer == null ? "ui.sell.done" : "ui.sell.offered")));
                });
    }
}
