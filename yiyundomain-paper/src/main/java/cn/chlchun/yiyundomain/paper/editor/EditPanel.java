/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.button;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.util.ArrayList;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;

/// 聊天栏里的草稿面板，用命令调整时显示。
final class EditPanel {

    private EditPanel() {
    }

    static Component summary(DomainSnapshot snapshot, EditSession session, ClaimMode mode) {
        Cuboid draft = session.draft();
        if (session.domain() == null) {
            return text("panel.selection", arg("size", Texts.extent(draft, mode)));
        }
        Cuboid original = session.original() == null ? draft : session.original();
        return text("panel.edit", arg("domain", Texts.domain(snapshot, session.domain())),
                arg("old", mode == ClaimMode.FLAT ? Texts.footprint(original) : Texts.size(original)),
                arg("size", mode == ClaimMode.FLAT ? Texts.extent(draft, mode) : Texts.size(draft)));
    }

    /// @param creates 确认就是创建领地；否则是提交调整
    static Component buttons(boolean creates, boolean flat) {
        var actions = new ArrayList<Component>();
        actions.add(creates ? button("button.create", "/yd create") : button("button.confirm", "/yd resize confirm"));
        actions.add(button("button.max", "/yd resize max"));
        if (!flat) {
            actions.add(button("button.height", "/yd resize height"));
        }
        actions.add(text("button.exact").clickEvent(ClickEvent.suggestCommand("/yd resize set ")));
        actions.add(button("button.undo", "/yd resize undo"));
        actions.add(button("button.redo", "/yd resize redo"));
        actions.add(button("button.cancel", "/yd resize cancel"));
        return Component.join(JoinConfiguration.spaces(), actions);
    }
}
