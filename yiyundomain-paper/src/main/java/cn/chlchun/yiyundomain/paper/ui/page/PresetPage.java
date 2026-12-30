/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;

/// 套用预设之前显示差异。
final class PresetPage extends DomainPage {

    private static final int MAX_LINES = 18;

    private final RuleSubject subject;
    private final Component name;
    private final Icon icon;
    private final RuleSet rules;

    PresetPage(DomainId domain, RuleSubject subject, Component name, Icon icon, RuleSet rules) {
        super(domain);
        this.subject = subject;
        this.name = name;
        this.icon = icon;
        this.rules = rules;
    }

    @Override
    public String id() {
        return "preset";
    }

    @Override
    protected Screen.Builder start(View view, DomainRecord record) {
        return Screen.of(this, text("ui.preset.title", arg("preset", name)), icon);
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        RuleSet current = Objects.requireNonNullElse(DomainService.rulesOf(record, subject), RuleSet.EMPTY);
        RuleSet replaced = DomainService.replace(view.snapshot().flags(), current, rules);
        List<Component> changes = Cards.diff(view, current, replaced);
        screen.info("ui.presets.subject", Cards.subject(view, subject));
        screen.info(changes.isEmpty() ? text("ui.preset.same") : text("ui.preset.changes", arg("count", changes.size())));
        changes.stream().limit(MAX_LINES).forEach(screen::fact);
        if (changes.size() > MAX_LINES) {
            screen.info(text("ui.more", arg("count", changes.size() - MAX_LINES)));
        }
        screen.button("apply", Icons.CONFIRM).desc().primary().blocked(new RuleTarget.InDomain(domain, subject).denied(view))
                .blocked(changes.isEmpty() ? text("ui.preset.same") : null).on((v, _) ->
                        v.run(() -> v.services().domains().applyRules(v.actor(), domain, subject, rules), _ -> {
                            v.back();
                            v.back();
                            v.notice(text("ui.preset.applied", arg("preset", name)));
                        }));
    }
}
