/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import org.jspecify.annotations.Nullable;

/// 新建身份：起名，选一种现有的身份作为起点。
final class CreateRolePage extends Page {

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
        Roles.describe(view, base(book), screen);
        screen.button("create", Icons.CONFIRM).desc().primary().on((v, _) -> create(v));
        return screen.build();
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
        view.run(() -> view.services().roles().create(view.actor(), name, base == null ? "minecraft:name_tag" : base.icon(),
                base == null ? RuleSet.EMPTY : base.rules(), view.limits().maxRoles()), created -> view.replace(new RolePage(created.id())));
    }
}
