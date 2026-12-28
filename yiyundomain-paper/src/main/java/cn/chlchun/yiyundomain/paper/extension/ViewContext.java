/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainUi;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 附属的回调里使用的导航操作。
record ViewContext(Extensions extensions, View view, @Nullable DomainId domain) implements DomainUi.Context {

    @Override
    public UUID player() {
        return view.player();
    }

    @Override
    public void open(String page, @Nullable DomainId target) {
        cn.chlchun.yiyundomain.paper.ui.Page next = extensions.page(page, target);
        if (next != null) {
            view.open(next);
        }
    }

    @Override
    public void back() {
        view.back();
    }

    @Override
    public void refresh() {
        view.refresh();
    }

    @Override
    public void close() {
        view.close();
    }

    @Override
    public void message(String text, boolean error) {
        if (error) {
            view.fail(Component.translatable(text));
        } else {
            view.notice(Component.translatable(text));
        }
    }
}
