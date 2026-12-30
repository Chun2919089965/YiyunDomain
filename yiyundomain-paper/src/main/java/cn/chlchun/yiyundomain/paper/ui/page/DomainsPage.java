/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.query.DomainSearch;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 领地列表。
public final class DomainsPage extends Page {

    public enum Filter {
        OWNED,
        MANAGED,
        MEMBER,
        RENTED,
        LET,
        /// 仅管理员。
        ALL,
        FROZEN,
        ARCHIVED;

        private boolean isAdmin() {
            return this == ALL || this == FROZEN || this == ARCHIVED;
        }
    }

    private Filter filter;
    /// 只看这台服务器或这个世界，仅用于管理员的列表。
    private @Nullable ServerId server;
    private @Nullable UUID world;

    public DomainsPage(Filter filter) {
        this.filter = filter;
    }

    /// 打开时只显示一台服务器的领地。
    DomainsPage on(ServerId only) {
        server = only;
        return this;
    }

    @Override
    public String id() {
        return "domains";
    }

    @Override
    public Screen render(View view) {
        List<Filter> filters = Arrays.stream(Filter.values()).filter(option -> !option.isAdmin() || view.isAdmin()).toList();
        Filter initial = filters.contains(filter) ? filter : Filter.OWNED;
        filter = filters.stream().filter(option -> option.name().equals(form().text("filter"))).findFirst().orElse(initial);
        Screen.Builder screen = Screen.of(this, text("ui.domains.title." + filter.name().toLowerCase(Locale.ROOT)), Icons.HOME)
                .list(text("ui.domains.empty"));
        screen.choice("filter", Icons.FILTER, filter, filters, option -> text("ui.domains.title." + option.name().toLowerCase(Locale.ROOT)));
        screen.choice("sort", Icons.SORT, DomainSearch.Order.NAME, List.of(DomainSearch.Order.values()),
                option -> text("ui.domains.sort." + option.name().toLowerCase(Locale.ROOT)));
        DomainSearch.Order order = DomainSearch.Order.valueOf(form().text("sort"));
        boolean admin = filter.isAdmin();
        if (!admin) {
            screen.button("groups", Icons.MAP).desc().line(RosterSummary.usage("groups",
                    view.snapshot().roles(view.player()).authority().groups().size(), view.accessLimits().groups())).opens(GroupsPage::new);
        }
        DomainSearch.Directory directory = view.directory();
        List<DomainRecord> scope = filter == Filter.LET ? view.snapshot().activeOwnedRecords(view.player()).stream()
                .filter(record -> record.rental() != null).toList()
                : filter == Filter.RENTED ? view.snapshot().rentedBy(view.player())
                : filter == Filter.OWNED ? view.snapshot().activeOwnedRecords(view.player())
                : view.snapshot().records().stream().filter(record -> matches(view, record)).toList();
        if (filter == Filter.LET || filter == Filter.RENTED) {
            long occupied = scope.stream().filter(DomainRecord::isLeased).count();
            long ending = scope.stream().filter(DomainRecord::isLeased)
                    .filter(record -> !record.rental().expiresAt().isAfter(view.now().plus(java.time.Duration.ofDays(7)))).count();
            screen.info(text("ui.domains.occupancy", arg("leased", occupied), arg("vacant", scope.size() - occupied), arg("ending", ending)));
        }
        if (admin) {
            if (view.servers().size() > 1) {
                List<ServerId> servers = view.servers().stream().map(Peer::id).distinct().toList();
                ServerId next = select(screen, "server", Icons.SERVER, servers, server, ServerId::value, view::server);
                if (!Objects.equals(server, next)) {
                    server = next;
                    world = null;
                    form().set("world", "*");
                }
            }
            List<UUID> worlds = scope.stream().map(DomainRecord::domain).filter(domain -> server == null || domain.server().equals(server))
                    .map(Domain::world).distinct().sorted().toList();
            world = select(screen, "world", Icons.MAP, worlds, world, UUID::toString,
                    id -> Objects.requireNonNullElse(view.world(id), id.toString()));
        }
        List<DomainRecord> found;
        try {
            DomainSearch search = DomainSearch.parse(form().text("query"), directory, view.now());
            found = scope.stream().filter(record -> search.matches(record.domain()))
                    .filter(record -> !admin || server == null || record.domain().server().equals(server))
                    .filter(record -> !admin || world == null || record.domain().world().equals(world))
                    .sorted(Comparator.comparing(DomainRecord::domain, DomainSearch.comparator(order, directory))).toList();
        } catch (DomainSearch.InvalidTermException e) {
            screen.info(text("search.invalid", arg("term", e.term())));
            found = List.of();
        }
        screen.info("ui.domains.found", Component.text(found.size()));
        screen.rows(found, (row, record) -> {
            Domain domain = record.domain();
            boolean canTravel = view.has(Permissions.TELEPORT) && (domain.state() == DomainState.ACTIVE
                    || domain.state() == DomainState.FROZEN && view.role(domain).atLeast(Role.OWNER));
            Cards.domain(view, row, record).opens(() -> new ManagePage(domain.id()))
                    .shortcut(view, view.manages(domain) ? "manage" : "details", canTravel ? "travel" : null,
                            (next, _) -> travel(next, domain));
        });
        screen.search(view, Icons.SEARCH, 64);
        screen.button("search", Icons.SEARCH).on((v, _) -> changed(v, "query"));
        return screen.build();
    }

    private static void travel(View view, Domain domain) {
        view.act((platform, player) -> {
            var cost = platform.teleports().cost(player, domain);
            if (cost.isZero() && !view.isRemote(domain)) {
                view.close();
                platform.teleports().start(player, domain);
                return;
            }
            view.open(new ConfirmPage(text("ui.domains.travel"), List.of(Texts.domain(domain), Cards.place(view, domain),
                    text("ui.domains.cost", arg("cost", view.money(cost)))), text("ui.domains.travel"), confirmed -> {
                if (!platform.teleports().cost(player, domain).equals(cost)) { confirmed.back(); return; }
                confirmed.close();
                platform.teleports().start(player, domain);
            }));
        });
    }

    private <T> @Nullable T select(Screen.Builder screen, String id, Icon icon, List<T> options,
                                    @Nullable T chosen, Function<T, String> key, Function<T, String> name) {
        List<Input.Option> entries = new ArrayList<>();
        entries.add(new Input.Option("*", text("ui.domains.any")));
        options.forEach(value -> entries.add(new Input.Option(key.apply(value), Component.text(name.apply(value)))));
        screen.choice(id, icon, chosen == null ? "*" : key.apply(chosen), entries);
        String selected = form().text(id);
        return options.stream().filter(option -> key.apply(option).equals(selected)).findFirst().orElse(null);
    }

    @Override
    protected void changed(View view, String field) {
        firstPage();
        view.refresh();
    }

    private boolean matches(View view, DomainRecord record) {
        Domain domain = record.domain();
        UUID player = view.player();
        boolean active = domain.state().isInWorld();
        return switch (filter) {
            case OWNED -> domain.owner().equals(player) && active;
            case MANAGED -> active && !view.role(domain).atLeast(Role.OWNER) && view.manages(domain);
            case MEMBER -> active && record.resident(player) != null;
            case LET -> active && record.rental() != null && domain.owner().equals(player);
            case RENTED -> record.rental() != null && player.equals(record.rental().tenant());
            case ALL -> true;
            case FROZEN -> domain.state() == DomainState.FROZEN;
            case ARCHIVED -> domain.state() == DomainState.ARCHIVED;
        };
    }
}
