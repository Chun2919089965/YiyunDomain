/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainUi;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 附属注册的页面。
final class AddonPage extends Page {

    private final Extensions extensions;
    private final String pageId;
    private final DomainUi.PageContent content;
    private final @Nullable DomainId domain;

    AddonPage(Extensions extensions, String pageId, DomainUi.PageContent content, @Nullable DomainId domain) {
        this.extensions = extensions;
        this.pageId = pageId;
        this.content = content;
        this.domain = domain;
    }

    @Override
    public String id() {
        return "addon_" + pageId.replace(':', '.');
    }

    @Override public String eventId() { return pageId; }

    private boolean active() { return extensions.registered(pageId, content); }

    @Override
    public Screen render(View view) {
        if (!active()) { return Screen.of(this, Component.empty(), Icon.of("minecraft:barrier")).build(); }
        DomainUi.Page page = content.render(new ViewContext(extensions, view, domain));
        Screen.Builder screen = Screen.of(this, Component.translatable(page.title()), Icon.of(page.icon()));
        page.info().forEach(line -> screen.info(Component.translatable(line)));
        page.buttons().forEach(button -> extensions.add(screen, button, domain, this::active));
        return screen.build();
    }
}
