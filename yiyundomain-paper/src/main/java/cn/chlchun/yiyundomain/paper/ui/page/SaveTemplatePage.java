/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;

/// 把一组规则保存成模板。
final class SaveTemplatePage extends Page {

    private final RuleSet rules;

    SaveTemplatePage(RuleSet rules) {
        this.rules = rules;
    }

    @Override
    public String id() {
        return "save_template";
    }

    @Override
    public Screen render(View view) {
        Screen.Builder screen = Screen.of(this, text("ui.save_template.title"), Icons.TEMPLATE);
        screen.info(text("ui.save_template.info"));
        Cards.rules(view, rules).stream().limit(12).forEach(screen::fact);
        screen.input("name", Icons.EDIT, "", 32);
        screen.button("save", Icons.CONFIRM).primary().on((v, _) -> {
            String name = form().text("name");
            v.run(() -> v.services().templates().save(v.player(), name, rules), saved -> {
                v.back();
                v.notice(text("ui.save_template.done", arg("name", saved.name())));
            });
        });
        return screen.build();
    }
}
