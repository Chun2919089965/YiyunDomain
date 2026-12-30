/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.Objects;
import net.kyori.adventure.text.Component;

/// 给访客权限或环境设置选择一个预设或自己的模板。成员的权限由身份决定，见 [RolesPage]。
final class PresetsPage extends DomainPage {

    private final RuleSubject subject;

    PresetsPage(DomainId domain, RuleSubject subject) {
        super(domain);
        this.subject = subject;
    }

    @Override
    public String id() {
        return "presets";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        screen.info("ui.presets.subject", Cards.subject(view, subject));
        screen.info(text("ui.presets.info"));
        screen.list(text("ui.presets.empty"));
        if (subject instanceof RuleSubject.Guest) {
            for (Presets.Preset preset : view.roleDefaults().presets()) {
                if (preset.area()) {
                    screen.entry("preset_" + preset.id(), Icon.of(preset.icon()), Roles.preset(view, preset))
                            .about(Roles.original(view, preset.id(), preset.rules()) ? text("preset." + preset.id() + ".desc") : Component.empty())
                            .opens(() -> new PresetPage(domain, subject, Roles.preset(view, preset), Icon.of(preset.icon()), preset.rules()));
                }
            }
        }
        FlagTable flags = view.snapshot().flags();
        FlagKind kind = subject instanceof RuleSubject.Environment ? FlagKind.ENVIRONMENT : FlagKind.PRIVILEGE;
        for (Template template : view.mailbox().templates(view.player())) {
            RuleSet available = flags.registered(template.rules());
            if (available.values().keySet().stream().noneMatch(key -> flags.kind(flags.requireId(key)) == kind)) {
                continue;
            }
            Screen.Builder.Item item = screen.entry("template_" + template.id(), Icons.TEMPLATE, Component.text(template.name()))
                    .line(text("ui.presets.mine"));
            Cards.rules(view, available).stream().limit(8).forEach(item::line);
            item.opens(() -> new PresetPage(domain, subject, Component.text(template.name()), Icons.TEMPLATE, available));
        }
        RuleSet rules = flags.registered(Objects.requireNonNullElse(DomainService.rulesOf(record, subject), RuleSet.EMPTY));
        screen.button("save", Icons.SAVE).desc().blocked(rules.isEmpty() ? text("failure.template_empty") : null)
                .opens(() -> new SaveTemplatePage(rules));
        screen.button("templates", Icons.TEMPLATE).desc().opens(TemplatesPage::new);
    }
}
