/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class AppearancePage extends DomainPage {

    private @Nullable String icon;
    private boolean loaded;

    AppearancePage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "appearance";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Domain current = record.domain();
        Appearance appearance = current.appearance();
        if (!loaded) {
            icon = appearance.icon();
            loaded = true;
        }
        Component denied = denied(view, record, cn.chlchun.yiyundomain.api.Management.APPEARANCE);
        if (role.atLeast(Role.OWNER)) {
            screen.input("name", Icons.HOME, current.name(), 64).desc();
        }
        screen.input("display_name", Icons.EDIT, orEmpty(current.displayName()), DomainService.MAX_DISPLAY_NAME).desc();
        screen.paragraph("description", Icons.HELP, orEmpty(appearance.description()), DomainService.MAX_DESCRIPTION);
        screen.input("enter_message", Icons.SOUND, orEmpty(appearance.enterMessage()), DomainService.MAX_DESCRIPTION).desc();
        screen.input("leave_message", Icons.LEAVE, orEmpty(appearance.leaveMessage()), DomainService.MAX_DESCRIPTION);
        Component preview = form().text("display_name").isEmpty() ? Component.text(role.atLeast(Role.OWNER) ? form().text("name") : current.name())
                : Texts.playerText(form().text("display_name"));
        screen.info("ui.appearance.preview", preview);
        screen.info(text("ui.appearance.info"));
        screen.button("webmap", Icons.MAP).blocked(denied(view, record, role, Role.OWNER)).opens(() -> new MapPage(domain));
        screen.button("icon", icon == null ? Icons.of(current) : Icon.of(icon)).desc().opens(() -> new IconPage((v, chosen) -> {
            icon = chosen;
            v.back();
        }));
        screen.button("save", Icons.CONFIRM).primary().blocked(denied).on((v, _) -> save(v, role));
    }

    private static String orEmpty(@Nullable String value) {
        return value == null ? "" : value;
    }

    private static @Nullable String optional(String value) {
        return value.isEmpty() ? null : value;
    }

    private void save(View view, Role role) {
        view.run(() -> view.services().domains().decorate(view.actor(), domain, role.atLeast(Role.OWNER) ? form().text("name") : null,
                optional(form().text("display_name")), old -> new Appearance(icon, optional(form().text("description")),
                        optional(form().text("enter_message")), optional(form().text("leave_message")))),
                _ -> view.notice(text("ui.saved")));
    }
}
