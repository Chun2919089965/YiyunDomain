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
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.service.RoleService;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;

/// 玩家自己的一种身份：按分类列出的权限、名称、图标。每次修改立刻对有这个身份的所有人生效。
final class RolePage extends Page {

    private final RoleId role;

    RolePage(RoleId role) {
        this.role = role;
    }

    @Override
    public String id() {
        return "role";
    }

    @Override
    public Screen render(View view) {
        RuleTarget.OfRole target = new RuleTarget.OfRole(role);
        MemberRole current = target.find(view);
        if (current == null) {
            return Screen.of(this, text("ui.gone.title"), Icons.DELETE).info(text("failure.no_role")).build();
        }
        int uses = RoleService.uses(view.snapshot(), view.player(), role);
        boolean newcomer = current.equals(view.services().domains().newcomer(view.snapshot(), view.player()));
        Screen.Builder screen = Screen.of(this, text("ui.role.title", arg("role", Roles.name(current))), Roles.icon(current));
        screen.info("ui.role.uses", Component.text(uses));
        var grants = view.snapshot().roles(view.player()).authority().bindings().stream()
                .filter(binding -> role.equals(binding.role()) && binding.until() > view.now().toEpochMilli()).toList();
        var authority = view.snapshot().roles(view.player()).authority();
        long affected = view.snapshot().ownedBy(view.player()).stream().filter(domain -> grants.stream().anyMatch(binding -> binding.applies(domain, authority))
                || view.snapshot().members(domain.id()).stream().anyMatch(member -> role.equals(member.role()))).count();
        var impact = text("ui.role.impact", arg("domains", affected), arg("grants", grants.size()));
        screen.info(impact);
        screen.info(target.about());
        screen.button("management", Icons.MANAGER).desc().opens(() -> new ManagementPage(role));
        RuleEntries.categories(view, target, null, screen);
        screen.input("name", Icons.EDIT, view.plain(Roles.name(current)), 32);
        screen.button("rename", Icons.SAVE).on((v, _) -> changed(v, "name"));
        screen.button("icon", Icons.APPEARANCE).desc().opens(() -> new IconPage((v, chosen) -> v.run(() -> v.services().roles()
                .setIcon(v.actor(), role, chosen == null ? Roles.standardIcon(role) : chosen), _ -> v.back())));
        screen.button("newcomer", Icons.ADD).desc().state(newcomer).hint(text("ui.hint.toggle")).on((v, _) ->
                v.run(() -> v.services().roles().setNewcomer(v.actor(), newcomer ? RoleId.VISITOR : role), _ -> v.refresh()));
        RuleEntries.clear(view, target, current.rules(), null, screen);
        screen.button("delete", Icons.DELETE).desc().danger().on((v, _) ->
                v.open(new ConfirmPage(text("ui.role.delete"), List.of(text("ui.role.delete.confirm", arg("role", Roles.name(current)),
                        arg("count", uses)), impact), text("ui.role.delete"), confirmed ->
                        confirmed.run(() -> confirmed.services().roles().delete(confirmed.actor(), role), _ -> {
                            confirmed.back();
                            confirmed.back();
                        }))));
        view.extend(id(), null, screen);
        return screen.build();
    }

    @Override
    protected void changed(View view, String field) {
        RoleBook book = view.snapshot().roles(view.player());
        MemberRole current = book.find(role);
        String name = form().text("name");
        // 没有改动时保持自带的名称，别的语言的玩家仍然看到译名。
        if (current == null || name.equals(view.plain(Roles.name(current)))) {
            view.refresh();
        } else if (Roles.isTaken(book, role, name, view::plain)) {
            view.fail(text("failure.role_exists"));
        } else {
            view.run(() -> view.services().roles().rename(view.actor(), role, name), _ -> view.notice(text("ui.saved")));
        }
    }
}
