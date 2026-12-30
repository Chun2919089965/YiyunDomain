/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.service.RoleService;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;

/// 玩家自己的身份，用在他的每一块领地。
final class RolesPage extends Page {

    @Override
    public String id() {
        return "roles";
    }

    @Override
    public Screen render(View view) {
        RoleBook book = view.snapshot().roles(view.player());
        MemberRole newcomer = view.services().domains().newcomer(view.snapshot(), view.player());
        Screen.Builder screen = Screen.of(this, text("ui.roles.title"), Icons.ROLES).list(text("ui.roles.empty"));
        screen.info(text("ui.roles.info"));
        screen.info("ui.roles.count", Bars.of(book.roles().size(), view.limits().maxRoles()));
        screen.info("ui.roles.newcomer", Roles.name(newcomer));
        for (MemberRole role : book.roles()) {
            Screen.Builder.Item item = screen.entry("role_" + role.id(), Roles.icon(role), Roles.name(role))
                    .state(role.equals(newcomer) ? "selected" : "");
            if (role.equals(newcomer)) {
                item.line(text("ui.roles.is_newcomer"));
            }
            item.line("ui.role.uses", Component.text(RoleService.uses(view.snapshot(), view.player(), role.id())));
            Roles.describe(view, role, item);
            item.opens(() -> new RolePage(role.id()));
        }
        screen.button("create", Icons.ADD).desc().primary().blocked(book.roles().size() < view.limits().maxRoles() ? null
                : text("failure.limit.roles", arg("current", book.roles().size()), arg("max", view.limits().maxRoles()))).opens(CreateRolePage::new);
        List<MemberRole> stock = view.snapshot().stockRoles();
        var changed = stock.stream().filter(role -> !book.roles().contains(role)).toList();
        int affected = changed.stream().mapToInt(role -> RoleService.uses(view.snapshot(), view.player(), role.id())).sum();
        screen.button("restore", Icons.RESET).desc().blocked(book.roles().containsAll(stock) ? text("ui.roles.restore.same") : null).on((v, _) ->
                v.open(new ConfirmPage(text("ui.roles.restore"), List.of(text("ui.roles.restore.confirm", arg("roles", changed.size()), arg("members", affected))), text("ui.roles.restore"), confirmed ->
                        confirmed.run(() -> confirmed.services().roles().restore(confirmed.actor()), _ -> confirmed.back()))));
        view.extend(id(), null, screen);
        return screen.build();
    }
}
