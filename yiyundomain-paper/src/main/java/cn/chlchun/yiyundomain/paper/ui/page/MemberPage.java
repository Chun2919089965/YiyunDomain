/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.permission.ManagementAccess;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 一名成员：选择身份，或者只给他单独开关几项权限。
final class MemberPage extends DomainPage {

    private final UUID player;

    MemberPage(DomainId domain, UUID player) {
        super(domain);
        this.player = player;
    }

    @Override
    public String id() {
        return "member";
    }

    @Override
    protected Screen.Builder start(View view, DomainRecord record) {
        return Screen.of(this, Component.text(view.name(player)), Icon.head(player));
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Member member = record.members().get(player);
        if (member == null) {
            screen.info(text("failure.not_member"));
            return;
        }
        screen.info("ui.member.role", Roles.name(view.snapshot(), member));
        screen.info("ui.members.joined", Texts.relative(member.joinedAt(), view.now()));
        if (member.expiresAt() != null) {
            screen.info("ui.members.expires", Texts.relative(member.expiresAt(), view.now()));
        }
        if (!member.overrides().isEmpty()) {
            screen.info(text("ui.member.custom", arg("count", member.overrides().size())));
        }
        Component denied = denied(view, record, cn.chlchun.yiyundomain.api.Management.MEMBER_ROLE);
        Component ownerOnly = denied(view, record, role, Role.OWNER);
        screen.list(Component.empty());
        MemberRole current = view.snapshot().role(member);
        var book = view.snapshot().roles(record.domain().owner());
        boolean protectedMember = ManagementAccess.protectedMember(book, record.domain(), member);
        choice(view, member, null, current, protectedMember ? ownerOnly : denied, screen);
        for (MemberRole option : book.roles()) {
            choice(view, member, option, current, protectedMember || !ManagementAccess.delegable(book, option.id()) ? ownerOnly : denied, screen);
        }
        screen.entry("role_manager", Icons.MANAGER, text("role.manager")).about(text("ui.member.manager.desc"))
                .state(member.manager() ? "selected" : "").hint(text("ui.hint.choose")).blocked(ownerOnly)
                .on((v, _) -> v.run(() -> v.services().domains().setMemberManager(v.actor(), domain, player, !member.manager()), _ -> v.refresh()));
        if (record.domain().owner().equals(view.player())) {
            screen.button("management", Icons.MANAGER).desc().opens(() -> new ManagementPage(member));
        }
        Screen.Builder.Item rules = screen.button("rules", Icons.RULES).desc();
        Cards.summary(view, record.domain(), player, rules);
        rules.opens(() -> new RulesPage(domain, new RuleSubject.OfMember(player)));
        screen.button("remove", Icons.REMOVE).desc().danger().blocked(protectedMember ? ownerOnly : denied(view, record, cn.chlchun.yiyundomain.api.Management.MEMBER_REMOVE)).on((v, _) ->
                v.open(new ConfirmPage(text("ui.member.remove"), List.of(text("ui.member.remove.confirm", arg("player", v.name(player)),
                        arg("domain", Texts.domain(record.domain())))), text("ui.member.remove"), confirmed ->
                        confirmed.run(() -> confirmed.services().domains().removeMember(confirmed.actor(), domain, player), _ -> {
                            confirmed.back();
                            confirmed.back();
                            confirmed.notice(text("ui.member.removed", arg("player", confirmed.name(player)),
                                    arg("domain", Texts.domain(record.domain()))));
                        }))));
    }

    /// @param option 为空表示访客
    private void choice(View view, Member member, @Nullable MemberRole option, @Nullable MemberRole current, @Nullable Component denied,
                        Screen.Builder screen) {
        RoleId id = option == null ? RoleId.VISITOR : option.id();
        Screen.Builder.Item item = screen.entry("role_" + id, Roles.icon(option), Roles.name(option));
        Roles.describe(view, option, item);
        var domainRecord = view.snapshot().domain(domain);
        if (domainRecord != null && !domainRecord.owner().equals(view.player())
                && !cn.chlchun.yiyundomain.core.permission.ManagementAccess.delegable(view.snapshot().roles(domainRecord.owner()), id)) {
            denied = text("ui.need.owner");
        }
        item.state(Objects.equals(option, current) ? "selected" : "").hint(text("ui.hint.choose")).blocked(denied)
                .on((v, _) -> v.run(() -> v.services().domains().setMemberRole(v.actor(), domain, player, id), _ -> v.refresh()));
    }
}
