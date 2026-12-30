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
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.permission.ManagementAccess;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;

/// 添加成员：选好身份和期限，一步完成。
final class AddMemberPage extends DomainPage {

    private static final Map<String, Duration> TERMS = new LinkedHashMap<>();

    static {
        TERMS.put("forever", Duration.ZERO);
        TERMS.put("hour", Duration.ofHours(1));
        TERMS.put("day", Duration.ofDays(1));
        TERMS.put("week", Duration.ofDays(7));
        TERMS.put("month", Duration.ofDays(30));
    }

    private final UUID player;

    AddMemberPage(DomainId domain, UUID player) {
        super(domain);
        this.player = player;
    }

    @Override
    public String id() {
        return "add_member";
    }

    @Override
    protected Screen.Builder start(View view, DomainRecord record) {
        return Screen.of(this, text("ui.add_member.title", arg("player", view.name(player))), Icon.head(player));
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        RoleBook book = view.snapshot().roles(record.domain().owner());
        MemberRole newcomer = view.services().domains().newcomer(view.snapshot(), book.owner());
        List<Input.Option> roles = options(book);
        boolean owner = book.owner().equals(view.player()) || view.actor().bypassChecks();
        if (!owner) { roles.removeIf(option -> !ManagementAccess.delegable(book, new RoleId(option.value()))); }
        if (role.atLeast(Role.OWNER)) {
            roles.add(new Input.Option(Roles.MANAGER, text("role.manager")));
        }
        boolean inviteAllowed = owner || newcomer == null || ManagementAccess.delegable(book, newcomer.id());
        screen.choice("role", Icons.ROLES, !inviteAllowed || newcomer == null ? Roles.VISITOR : newcomer.id().value(), roles).desc();
        screen.choice("term", Icons.TIME, "forever", TERMS.keySet().stream()
                .filter(term -> term.equals("forever") || view.can(record.domain(), cn.chlchun.yiyundomain.api.Management.MEMBER_TEMPORARY))
                .map(term -> new Input.Option(term, text("ui.add_member.term." + term))).toList());
        String chosen = form().text("role");
        screen.info("ui.add_member.domain", Texts.domain(record.domain()));
        if (chosen.equals(Roles.MANAGER)) {
            screen.info(text("ui.member.manager.desc"));
        } else {
            var selected = book.find(new RoleId(chosen));
            Roles.describe(view, selected, screen);
            Roles.sensitive(book, selected, true).stream().filter(key -> view.hasText(id(), key))
                    .forEach(key -> screen.info(text(key)));
        }
        Component denied = denied(view, record, cn.chlchun.yiyundomain.api.Management.MEMBER_ADD);
        screen.button("add", Icons.CONFIRM).desc().primary().blocked(denied).on((v, _) -> {
            Duration term = TERMS.getOrDefault(form().text("term"), Duration.ZERO);
            boolean manager = form().text("role").equals(Roles.MANAGER);
            RoleId granted = manager ? RoleId.VISITOR : new RoleId(form().text("role"));
            v.run(() -> {
                CompletableFuture<Result<Domain, List<Failure>>> added = v.services().domains().addMember(v.actor(), domain, player,
                        term.isZero() ? null : v.now().plus(term), granted, v.limits(record.domain()));
                return !manager ? added : added.thenCompose(result -> !result.isOk() ? CompletableFuture.completedFuture(result)
                        : v.services().domains().setMemberManager(v.actor(), domain, player, true));
            }, _ -> {
                v.back();
                v.notice(text("ui.members.added", arg("player", v.name(player)), arg("domain", Texts.domain(record.domain()))));
            });
        });
        screen.button("invite", Icons.SEND).desc()
                .line("ui.add_member.invite.role", Roles.name(newcomer)).blocked(inviteAllowed ? denied(view, record, cn.chlchun.yiyundomain.api.Management.INVITE) : text("ui.need.owner")).on((v, _) ->
                v.run(() -> v.services().mail().invite(v.actor(), domain, player, v.limits(record.domain())), _ -> {
                    v.back();
                    v.notice(text("ui.add_member.invited", arg("player", v.name(player))));
                }));
    }

    /// 可以选择的身份，访客在最前。
    static List<Input.Option> options(RoleBook book) {
        List<Input.Option> options = new ArrayList<>();
        options.add(new Input.Option(Roles.VISITOR, Roles.name((MemberRole) null)));
        book.roles().forEach(role -> options.add(new Input.Option(role.id().value(), Roles.name(role))));
        return options;
    }
}
