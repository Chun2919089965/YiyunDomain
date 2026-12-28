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
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 设置权限的页面，见 [RuleTarget]。
abstract class RulePage extends Page {

    protected final RuleTarget target;

    RulePage(RuleTarget target) {
        this.target = target;
    }

    @Override
    public final Screen render(View view) {
        DomainId domain = target instanceof RuleTarget.InDomain(DomainId id, _) ? id : null;
        DomainRecord record = domain == null ? null : view.snapshot().record(domain);
        if (domain != null && record == null) {
            return Screen.of(this, text("ui.gone.title"), Icons.DELETE).info(text("ui.gone.text")).build();
        }
        Screen.Builder screen = Screen.of(this, title(view), icon(view));
        if (record != null) {
            DomainPage.describe(view, record, screen);
        }
        RuleSet rules = target.rules(view);
        if (rules == null) {
            screen.info(text(record == null ? "failure.no_role" : "failure.not_member"));
        } else {
            fill(view, rules, target.denied(view), screen);
        }
        view.extend(id(), domain, screen);
        return screen.build();
    }

    protected Component title(View view) {
        return text("ui.rules.title", arg("subject", target.name(view)));
    }

    protected Icon icon(View view) {
        return target.icon(view);
    }

    protected abstract void fill(View view, RuleSet rules, @Nullable Component denied, Screen.Builder screen);
}
