/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.core.economy.UpkeepPolicy;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.network.Ticket;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;

/// 一块领地的主页。按身份显示不同的操作：访客看到申请和交易，成员看到退出，主人和管理者看到最常用的管理功能，
/// 其余的在 [MorePage]。
public final class ManagePage extends DomainPage {

    public ManagePage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "domain";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Domain current = record.domain();
        DomainSnapshot snapshot = view.snapshot();
        info(view, record, screen);
        boolean active = current.state() == DomainState.ACTIVE;
        boolean manager = view.manages(current);
        Rental rental = record.rental();
        boolean tenant = rental != null && view.player().equals(rental.tenant());
        screen.argument("managing", Component.text(manager || role == Role.OWNER));

        screen.button("teleport", Icons.TELEPORT).desc().line("ui.card.place", Cards.place(view, current)).blocked(view.has(Permissions.TELEPORT) ? null : text("ui.need.permission"))
                .on((v, _) -> {
                    v.close();
                    v.act((platform, player) -> platform.teleports().start(player, current));
                });
        // 显示边界和调整范围都要在现场进行：领地在其他服时先传送过去。
        boolean remote = view.isRemote(current);
        if (current.owner().equals(view.player())) {
            var groups = snapshot.roles(view.player()).authority().groupsOf(Authority.Plot.of(current));
            screen.button("groups", Icons.MAP).desc().line(text("ui.domain.group_count", arg("count", groups.size())))
                    .blocked(uneditable(view, record)).opens(() -> new GroupMembershipPage(domain));
        }
        if (manager) {
            screen.button("members", Icons.MEMBERS).desc()
                    .line("ui.members.count", Bars.of(record.members().size(), view.limits(current).maxMembersPerDomain()))
                    .line("ui.roles.newcomer", Roles.name(view.services().domains().newcomer(snapshot, current.owner())))
                    .opens(() -> new MembersPage(domain))
                    .shortcut(view, "members", MembersPage.addDenied(view, record) == null ? "add" : null,
                            (next, _) -> MembersPage.add(next, domain));
            Component guests = text("ui.domain.guest_count", arg("count", Cards.customCount(view, current.guestRules())));
            Component environment = text("ui.domain.environment_count", arg("count", Cards.customCount(view, current.envRules())));
            if (view.dialog()) {
                screen.button("permissions", Icons.RULES).label(text("ui.rules.to_guest")).about(text("ui.rules.guest"))
                        .line(guests).opens(() -> new RulesPage(domain, new RuleSubject.Guest()));
                screen.button("environment", Icons.ENVIRONMENT).label(text("ui.rules.to_environment")).about(text("ui.rules.environment"))
                        .line(environment).opens(() -> new RulesPage(domain, new RuleSubject.Environment()));
            } else {
                screen.button("permissions", Icons.RULES).desc().line(guests).line(environment)
                        .hint(text("ui.hint.guest")).hint(text("ui.hint.environment"))
                        .on((currentView, click) -> currentView.open(new RulesPage(domain,
                                click.isRight() ? new RuleSubject.Environment() : new RuleSubject.Guest())));
            }
        } else if (role == Role.OWNER) {
            border(view, current, screen);
        } else {
            border(view, current, screen);
            screen.button("mine", Icons.HELP).desc().opens(() -> new MyPermissionsPage(domain));
            DomainRequest pending = view.mailbox().requests().stream().filter(DomainRequest::isPending)
                    .filter(request -> request.kind() == DomainRequest.Kind.JOIN && request.domain().equals(domain)
                            && request.requester().equals(view.player())).findFirst().orElse(null);
            // 租期内由租户决定谁能进来，见租约页。
            if (role == Role.GUEST && active && (rental == null || !rental.isLeased())) {
                screen.button("join", Icons.ADD).desc().blocked(pending != null
                        ? text("ui.domain.join.pending") : null).opens(() -> new JoinPage(domain));
            }
            if (active) {
                screen.button("ask", Icons.RULES).desc().opens(() -> new AskPage(domain));
            }
            if (record.resident(view.player()) != null && !tenant) {
                leave(view, current, screen);
            }
        }
        if (role.atLeast(Role.OWNER) || !current.isTopLevel() && view.can(current, cn.chlchun.yiyundomain.api.Management.CHILD_EDIT)) {
            Screen.Builder.Item resize = screen.button("resize", Icons.RESIZE).desc()
                    .line("ui.card.size", Texts.size(current.shape())).blocked(uneditable(view, record));
            if (remote) {
                resize.line(text("network.travel"));
            }
            resize.on((v, _) ->
                    v.act((platform, player) -> {
                        if (remote) {
                            v.close();
                            platform.teleports().start(player, current, Ticket.Action.RESIZE);
                        } else if (current.shape().regions().size() > 1 || v.regions() != null && domain.equals(v.regions().domain())) {
                            v.open(new RegionsPage(domain));
                        } else if (platform.editor().begin(player, current)) {
                            v.open(new EditPage());
                        } else {
                            v.close();
                        }
                    })).shortcut(view, "resize", role.atLeast(Role.OWNER) ? "regions" : null,
                            (next, _) -> next.open(new RegionsPage(domain)));
        }
        trade(view, record, role, tenant, screen);
        if (manager) {
            if (!view.dialog()) {
                border(view, current, screen);
                screen.button("subdomains", Icons.SUBDOMAIN)
                        .line("ui.subdomains.count", Bars.of(snapshot.children(domain).size(), view.limits(current).maxSubdomainsPerDomain()))
                        .opens(() -> new SubdomainsPage(domain))
                        .shortcut(view, "children", ChildPage.blocked(view, record, role) == null ? "child" : null,
                                (next, _) -> next.open(new ChildPage(domain)));
                if (role.atLeast(Role.OWNER)) {
                    screen.button("regions", Icons.MAP).line("ui.domain.region_count", Component.text(current.shape().regions().size()))
                            .opens(() -> new RegionsPage(domain));
                    if (rental == null || !rental.isLeased()) { MorePage.trade(view, record, role, screen); }
                }
            }
            boolean arrears = record.upkeep() != null && record.upkeep().inArrears();
            if (view.services().domains().policies().upkeep().enabled()
                    && (arrears || !view.dialog() && UpkeepPolicy.isLiable(snapshot, current))) {
                var upkeep = screen.button("upkeep", Icons.UPKEEP).desc().state(arrears ? "warning" : "");
                if (arrears && !view.dialog()) { upkeep.line(text("ui.domain.overdue")); }
                upkeep.opens(() -> new UpkeepPage(domain));
            }
            screen.button("more", Icons.MORE).desc().opens(() -> new MorePage(domain))
                    .shortcut(view, "more", view.can(current, cn.chlchun.yiyundomain.api.Management.HISTORY) ? "history" : null,
                            (next, _) -> HistoryPage.open(next, domain, false));
        }
        if (view.administers(current)) {
            screen.button("admin", Icons.ADMIN).desc().opens(() -> new AdminDomainPage(domain));
        }
    }

    private static void info(View view, DomainRecord record, Screen.Builder screen) {
        Domain current = record.domain();
        boolean active = current.state() == DomainState.ACTIVE;
        if (current.appearance().description() != null) {
            screen.info(Texts.playerText(current.appearance().description()));
        }
        Cards.head(view, current, screen);
        if (current.parentId() != null) {
            screen.info("ui.card.parent", Texts.domain(view.snapshot(), current.parentId()));
        }
        if (!active) {
            screen.info("ui.card.state", Cards.state(current));
        }
        Component trade = Cards.trade(view, record);
        if (trade != null) {
            screen.fact(trade);
        }
    }

    /// 租约和报价：只在有的时候出现。
    private void trade(View view, DomainRecord record, Role role, boolean tenant, Screen.Builder screen) {
        Domain current = record.domain();
        Rental rental = record.rental();
        boolean owner = role.atLeast(Role.OWNER);
        if (rental != null && rental.isLeased() && (tenant || owner)) {
            screen.button("lease", Icons.RENT).desc().opens(() -> new LeasePage(domain))
                    .shortcut(view, "lease", "invoices", (next, _) -> InvoicesPage.open(next, List.of(), false));
            return;
        }
        boolean offered = record.offeredTo(view.player(), view.now());
        if (offered && !current.owner().equals(view.player())) {
            screen.button("offer", record.sale() != null ? Icons.SALE : Icons.RENT).desc().primary().opens(() -> new OfferPage(domain));
        }
    }

    /// 在现场显示边界；领地在其他服时先传送过去。
    static void border(View view, Domain current, Screen.Builder screen) {
        boolean remote = view.isRemote(current);
        Screen.Builder.Item border = screen.button("border", Icons.BORDER).desc();
        if (remote) {
            border.line(text("network.travel")).blocked(view.has(Permissions.TELEPORT) ? null : text("ui.need.permission"));
        }
        border.on((next, _) -> showBorder(next, current));
    }

    static void showBorder(View view, Domain current) {
        view.act((platform, player) -> {
            view.close();
            if (view.isRemote(current)) {
                platform.teleports().start(player, current, Ticket.Action.BORDER);
            } else {
                platform.editor().inspect(player, current);
            }
        });
    }

    /// 退出领地。
    static void leave(View view, Domain current, Screen.Builder screen) {
        screen.button("leave", Icons.LEAVE).desc().danger().on((v, _) -> v.open(new ConfirmPage(text("ui.domain.leave"),
                List.of(text("ui.domain.leave.confirm", arg("domain", Texts.domain(current)))), text("ui.domain.leave"),
                confirmed -> confirmed.run(() -> confirmed.services().domains().removeMember(confirmed.actor(), current.id(),
                        confirmed.player()), _ -> confirmed.close()))));
    }
}
