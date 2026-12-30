/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.service.TemplateService;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;

/// 我的模板。
public final class TemplatesPage extends Page {
    private final boolean builtIn;
    public TemplatesPage() { this(false); }
    TemplatesPage(boolean builtIn) { this.builtIn = builtIn; }

    @Override
    public String id() {
        return "templates";
    }

    @Override
    public Screen render(View view) {
        List<Template> templates = view.mailbox().templates(view.player());
        Screen.Builder screen = Screen.of(this, text("ui.templates.title"), Icons.TEMPLATE).list(text("ui.templates.empty"))
                .variant(builtIn ? "builtin" : "mine");
        screen.button("builtin", Icons.PRESET).desc().state(builtIn).on((next, _) -> next.replace(new TemplatesPage(true)));
        screen.button("mine", Icons.TEMPLATE).desc().state(!builtIn).on((next, _) -> next.replace(new TemplatesPage(false)));
        screen.info(text("ui.templates.copy"));
        if (builtIn) {
            for (var preset : view.roleDefaults().presets()) {
                var item = screen.entry("preset_" + preset.id(), cn.chlchun.yiyundomain.paper.ui.Icon.of(preset.icon()), Roles.preset(view, preset));
                Cards.rules(view, preset.rules()).stream().limit(12).forEach(item::line);
                if (!preset.rules().isEmpty()) { item.hint(text("ui.templates.duplicate")).opens(() -> new SaveTemplatePage(preset.rules())); }
            }
            return screen.build();
        }
        screen.info("ui.templates.count", Bars.of(templates.size(), view.accessLimits().templates()));
        screen.info(text("ui.templates.info"));
        for (Template template : templates) {
            Screen.Builder.Item item = screen.entry("template_" + template.id(), Icons.TEMPLATE, Component.text(template.name()));
            Cards.rules(view, template.rules()).stream().limit(12).forEach(item::line);
            item.hint(text("ui.templates.delete_hint")).on((v, _) -> v.open(new ConfirmPage(text("ui.templates.delete"),
                    List.of(text("ui.templates.delete.confirm", arg("name", template.name()))), text("ui.templates.delete"),
                    confirmed -> confirmed.run(() -> confirmed.services().templates().delete(confirmed.player(), template.id()),
                            _ -> confirmed.back()))));
        }
        return screen.build();
    }
}
