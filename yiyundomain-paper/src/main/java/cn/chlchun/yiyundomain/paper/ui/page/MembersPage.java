/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.Comparator;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 成员列表，直接显示每个人能做什么。
final class MembersPage extends DomainPage {

    MembersPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "members";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        String query = form().text("query").toLowerCase(Locale.ROOT);
        screen.list(text(query.isEmpty() ? "ui.members.empty" : "ui.members.no_matches"));
        screen.search(view, Icons.SEARCH, 32);
        if (view.dialog()) {
            screen.button("search", Icons.SEARCH).on((current, _) -> changed(current, "query"));
        }
        screen.info("ui.members.count", Bars.of(record.members().size(), view.limits(record.domain()).maxMembersPerDomain()));
        if (record.rental() != null && record.rental().isLeased()) {
            screen.info(text("ui.members.asleep"));
        }
        record.members().values().stream().filter(member -> query.isEmpty()
                || view.name(member.player()).toLowerCase(Locale.ROOT).contains(query)).sorted(Comparator.comparing((Member member) -> !member.manager())
                .thenComparing(member -> view.name(member.player()))).forEach(member -> {
            Screen.Builder.Item item = screen.entry("member_" + member.player(), Icon.head(member.player()),
                    Component.text(view.name(member.player())));
            describe(view, record, member, item);
            item.opens(() -> new MemberPage(domain, member.player())).shortcut(view, "member", "exceptions",
                    (next, _) -> next.open(new RulesPage(domain, new RuleSubject.OfMember(member.player()))));
        });
        screen.button("add", Icons.ADD).desc().primary().blocked(addDenied(view, record)).on((next, _) -> add(next, domain));
        if (record.domain().owner().equals(view.player())) {
            screen.button("access", Icons.RULES).desc().opens(() -> new AccessPage(domain));
        }
        screen.button("roles", Icons.ROLES).desc().blocked(record.domain().owner().equals(view.player()) ? null : text("ui.members.roles.owner"))
                .opens(RolesPage::new);
    }

    static @Nullable Component addDenied(View view, DomainRecord record) {
        return denied(view, record, cn.chlchun.yiyundomain.api.Management.MEMBER_ADD) == null ? null
                : denied(view, record, cn.chlchun.yiyundomain.api.Management.INVITE);
    }

    static void add(View view, DomainId domain) {
        DomainRecord record = view.snapshot().record(domain);
        if (record == null) { view.refresh(); return; }
        Component reason = addDenied(view, record);
        if (reason != null) { view.fail(reason); return; }
        view.open(new PlayerPicker(text("ui.members.add"), player -> !player.equals(record.domain().owner())
                && !record.members().containsKey(player), (next, player) -> next.replace(new AddMemberPage(domain, player))));
    }

    @Override
    protected void changed(View view, String field) {
        firstPage();
        view.refresh();
    }

    static void describe(View view, DomainRecord record, Member member, Screen.Builder.Item item) {
        item.argument("member", view.name(member.player())).argument("member_role", Roles.name(view.snapshot(), member))
                .argument("is_manager", member.manager()).argument("has_expiry", member.expiresAt() != null)
                .line("ui.member.role", Roles.name(view.snapshot(), member));
        if (member.expiresAt() != null) {
            item.argument("remaining", Texts.relative(member.expiresAt(), view.now())).line("ui.members.expires", Texts.relative(member.expiresAt(), view.now()));
        }
        Cards.summary(view, record.domain(), member.player(), item);
    }
}
