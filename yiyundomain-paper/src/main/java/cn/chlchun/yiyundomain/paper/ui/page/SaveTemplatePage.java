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
import net.kyori.adventure.text.Component;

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
        if (!form().text("name").isBlank()) { screen.info(Component.text(form().text("name"))); }
        screen.info(text("ui.save_template.info"));
        var preview = Cards.rules(view, rules);
        preview.stream().limit(10).forEach(screen::fact);
        if (preview.size() > 10) { screen.info(text("ui.save_template.more", arg("count", preview.size() - 10))); }
        screen.input("name", Icons.EDIT, "", 32);
        var save = screen.button("save", Icons.CONFIRM).primary().blocked(rules.isEmpty() ? text("failure.template_empty") : null);
        if (!view.dialog()) {
            String name = form().text("name");
            view.services().domains().rules().names().validate(name).ifPresent(reason -> save.blocked(Component.translatable(reason)));
            if (view.services().templates().find(view.player(), name) != null) { save.line(text("ui.save_template.overwrite", arg("name", name))); }
            else if (view.mailbox().templates(view.player()).size() >= view.accessLimits().templates()) { save.blocked(text("failure.template_limit")); }
        }
        save.on((v, _) -> {
            String name = form().text("name");
            v.run(() -> v.services().templates().save(v.player(), name, rules), saved -> {
                v.back();
                v.notice(text("ui.save_template.done", arg("name", saved.name())));
            });
        });
        return screen.build();
    }
}
