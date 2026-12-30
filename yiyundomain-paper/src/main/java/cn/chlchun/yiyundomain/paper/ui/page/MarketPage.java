/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Form;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 出售市场和出租市场。
public final class MarketPage extends Page {

    private enum Sort {
        NEWEST,
        CHEAPEST,
        PER_BLOCK,
        LARGEST,
        NEAREST
    }

    private boolean sale;
    private boolean sameWorld;

    public MarketPage(boolean sale) {
        this.sale = sale;
    }

    @Override
    public String id() {
        return "market";
    }

    @Override
    public Screen render(View view) {
        Screen.Builder screen = Screen.of(this, text(sale ? "ui.market.sale" : "ui.market.rent"), sale ? Icons.SALE : Icons.RENT)
                .list(text("ui.market.empty"));
        screen.button("invoices", Icons.TIME).desc().on((current, _) -> InvoicesPage.open(current, List.of(), false));
        screen.button("lettings", Icons.HOME).desc().opens(() -> new DomainsPage(DomainsPage.Filter.LET));
        screen.button("leases", Icons.RENT).desc().opens(() -> new DomainsPage(DomainsPage.Filter.RENTED));
        screen.search(view, Icons.SEARCH, 48);
        screen.choice("sort", Icons.SORT, Sort.NEWEST, List.of(Sort.values()),
                value -> text("ui.market.sort." + value.name().toLowerCase(Locale.ROOT)));
        screen.toggle("mine", Icons.MEMBERS, false).desc();
        screen.input("max_price", Icons.LIMIT, "", 16).desc();
        screen.input("min_area", Icons.RESIZE, "", 9).desc();
        View.Spot here = view.here();
        BigDecimal maxPrice = number("max_price");
        BigDecimal minArea = number("min_area");
        String query = form().text("query").toLowerCase(Locale.ROOT);
        java.time.Instant now = view.now();
        List<DomainRecord> offers = view.snapshot().listedRecords().stream()
                .filter(record -> sale == (record.sale() != null))
                .filter(record -> form().on("mine") ? record.domain().owner().equals(view.player()) : record.offeredTo(view.player(), now))
                .filter(record -> query.isEmpty() || record.domain().name().toLowerCase(Locale.ROOT).contains(query)
                        || record.domain().server().value().toLowerCase(Locale.ROOT).contains(query)
                        || view.name(record.domain().owner()).toLowerCase(Locale.ROOT).contains(query))
                .filter(record -> !sameWorld || record.domain().world().equals(here.world()))
                .filter(record -> maxPrice == null || comparablePrice(record).compareTo(maxPrice) <= 0)
                .filter(record -> minArea == null || BigDecimal.valueOf(record.domain().shape().footprintArea()).compareTo(minArea) >= 0)
                .sorted(order(here)).toList();
        BigDecimal balance = view.balance();
        screen.info("ui.domains.found", Component.text(offers.size()));
        if (balance != null) {
            screen.info("ui.main.balance", view.money(balance));
        }
        screen.rows(offers, (row, record) -> {
            Domain domain = record.domain();
            Rental rental = record.rental();
            Component label = text("ui.market.entry", arg("domain", Texts.domain(domain)), arg("price", sale || rental == null
                    ? view.money(price(record)) : text("ui.offer.per", arg("price", view.money(price(record))),
                            arg("period", Texts.duration(rental.period())))));
            boolean mine = domain.owner().equals(view.player());
            Screen.Builder.Item entry = row.entry("offer_" + domain.id(), Icons.of(domain), label)
                    .arguments(Cards.variables(view, record)).argument("price", view.money(price(record)));
            if (view.dialog()) {
                entry.line(Cards.whose(view, domain)).line("ui.card.size", Texts.extent(domain.shape()));
            } else {
                if (mine) { entry.line(text("ui.market.mine_badge")); }
                else { entry.line("ui.card.owner", Component.text(view.name(domain.owner()))); }
                entry.line("ui.card.area", Component.text(domain.shape().footprintArea()));
            }
            entry.line("ui.card.place", Cards.place(view, domain));
            if (rental != null) {
                entry.line("ui.market.daily", view.money(comparablePrice(record)));
                if (!view.dialog()) {
                    entry.line("ui.market.deposit", view.money(rental.plan().deposit()));
                    entry.line(text(rental.plan().renewable() ? "ui.market.renewable" : "ui.market.fixed"));
                }
            } else if (!view.dialog()) {
                entry.line("ui.market.unit", view.money(unitPrice(record)));
            }
            var listing = rental == null ? Objects.requireNonNull(record.sale()).listing() : rental.listing();
            if (!view.dialog() && listing.target() != null) { entry.line(text("ui.market.directed")); }
            if (listing.deadline() != null) {
                entry.line("ui.market.deadline", Texts.relative(listing.deadline(), now));
            }
            entry.opens(() -> {
                if (!mine) { return new OfferPage(domain.id()); }
                if (view.dialog()) { return new ManagePage(domain.id()); }
                return rental == null ? new SellPage(domain.id()) : new RentOutPage(domain.id());
            }).shortcut(view, mine ? "listing" : "offer", "details", (next, _) -> next.open(new ManagePage(domain.id())));
        });
        TradePolicy trade = view.services().domains().policies().trade();
        if (trade.saleEnabled() && trade.rentEnabled()) {
            screen.button("kind", sale ? Icons.RENT : Icons.SALE).label(text(sale ? "ui.market.to_rent" : "ui.market.to_sale")).on((v, _) -> {
                sale = !sale;
                firstPage();
                v.refresh();
            });
        }
        screen.button("world", Icons.MAP).state(sameWorld).hint(text("ui.hint.toggle")).on((v, _) -> {
            sameWorld = !sameWorld;
            firstPage();
            v.refresh();
        });
        screen.button("search", Icons.SEARCH).on((v, _) -> changed(v, "max_price"));
        return screen.build();
    }

    @Override
    protected void changed(View view, String field) {
        firstPage();
        view.refresh();
    }

    /// 筛选条件；没有填写或不是数字时不筛选。
    private @Nullable BigDecimal number(String field) {
        try {
            return form().text(field).isEmpty() ? null : Form.parse(form().text(field));
        } catch (NumberFormatException _) {
            return null;
        }
    }

    private BigDecimal comparablePrice(DomainRecord record) {
        Rental rental = record.rental();
        return rental == null ? price(record).amount() : rental.price().amount().multiply(BigDecimal.valueOf(86400))
                .divide(BigDecimal.valueOf(rental.period().toSeconds()), 10, RoundingMode.HALF_UP);
    }

    private BigDecimal unitPrice(DomainRecord record) {
        return comparablePrice(record).divide(BigDecimal.valueOf(record.domain().shape().footprintArea()), 6, RoundingMode.HALF_UP);
    }

    private Money price(DomainRecord record) {
        return sale ? Objects.requireNonNull(record.sale()).price() : Objects.requireNonNull(record.rental()).price();
    }

    private Comparator<DomainRecord> order(View.Spot here) {
        return switch (Sort.valueOf(form().text("sort"))) {
            case NEWEST -> Comparator.comparing((DomainRecord record) -> record.sale() != null ? record.sale().listedAt()
                    : Objects.requireNonNull(record.rental()).listing().listedAt()).reversed();
            case CHEAPEST -> Comparator.comparing(this::comparablePrice);
            case PER_BLOCK -> Comparator.comparing(this::unitPrice);
            case LARGEST -> Comparator.comparing((DomainRecord record) -> record.domain().shape().footprintArea()).reversed();
            case NEAREST -> Comparator.comparingDouble(record -> {
                Cuboid box = record.domain().shape().nearestHorizontal(here.x(), here.z());
                return record.domain().world().equals(here.world()) ? DomainShape
                        .distanceSquared(box, here.x(), box.minY(), here.z()) : Double.MAX_VALUE;
            });
        };
    }
}
