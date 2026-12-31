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
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 新建身份：起名，选一种现有的身份作为起点。
final class CreateRolePage extends Page {
    private @Nullable String icon;

    @Override
    public String id() {
        return "create_role";
    }

    @Override
    public Screen render(View view) {
        RoleBook book = view.snapshot().roles(view.player());
        Screen.Builder screen = Screen.of(this, text("ui.create_role.title"), Icons.ROLES);
        screen.input("name", Icons.EDIT, "", 32).desc();
        screen.choice("base", Icons.PRESET, Roles.VISITOR, AddMemberPage.options(book)).desc();
        var base = base(book);
        if (!form().text("name").isBlank()) { screen.info(Component.text(form().text("name"))); }
        screen.info(Roles.name(base));
        Roles.describe(view, base, screen);
        if (view.hasButton(id(), "icon")) {
            screen.button("icon", Icon.of(icon(base))).desc().opens(() -> new IconPage((next, chosen) -> {
                icon = chosen;
                next.back();
            }));
        }
        var create = screen.button("create", Icons.CONFIRM).line(Roles.name(base)).primary();
        if (!view.dialog()) {
            String name = form().text("name");
            view.services().domains().rules().names().validate(name).ifPresent(reason -> create.blocked(Component.translatable(reason)));
            if (book.roles().size() >= view.limits().maxRoles()) {
                create.blocked(text("failure.limit.roles", arg("current", book.roles().size()), arg("max", view.limits().maxRoles())));
            }
            if (Roles.isTaken(book, null, name, view::plain)) { create.blocked(text("failure.role_exists")); }
        }
        create.on((next, _) -> create(next));
        return screen.build();
    }

    private String icon(@Nullable MemberRole base) {
        return icon != null ? icon : base == null ? "minecraft:name_tag" : base.icon();
    }

    private @Nullable MemberRole base(RoleBook book) {
        return book.find(new RoleId(form().text("base")));
    }

    private void create(View view) {
        RoleBook book = view.snapshot().roles(view.player());
        String name = form().text("name");
        if (Roles.isTaken(book, null, name, view::plain)) {
            view.fail(text("failure.role_exists"));
            return;
        }
        MemberRole base = base(book);
        view.run(() -> view.services().roles().create(view.actor(), name, icon(base),
                base == null ? RuleSet.EMPTY : base.rules(), view.limits().maxRoles()), created -> view.replace(new RolePage(created.id())));
    }
}
