/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;

/// 确认危险操作。
public final class ConfirmPage extends Page.Prompt {

    private final Component title;
    private final List<Component> lines;
    private final Component label;
    private final Consumer<View> action;

    public ConfirmPage(Component title, List<Component> lines, Component label, Consumer<View> action) {
        this.title = title;
        this.lines = List.copyOf(lines);
        this.label = label;
        this.action = action;
    }

    @Override
    public String id() {
        return "confirm";
    }

    @Override
    public Screen render(View view) {
        Screen.Builder screen = Screen.of(this, supplied(title), Icons.HELP);
        lines.stream().map(this::supplied).forEach(screen::info);
        screen.button("confirm", Icons.CONFIRM).label(supplied(label)).danger().on((v, _) -> action.accept(v));
        screen.button("cancel", Icons.RESET).label(text("ui.cancel")).on((v, _) -> v.back());
        return screen.build();
    }
}
