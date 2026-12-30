/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Objects;

/// 子领地列表。
final class SubdomainsPage extends DomainPage {

    SubdomainsPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "subdomains";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        List<Domain> children = view.snapshot().children(domain);
        screen.list(text("ui.subdomains.empty"));
        screen.info("ui.subdomains.count", Bars.of(children.size(), view.limits(record.domain()).maxSubdomainsPerDomain()));
        for (Domain child : children) {
            Cards.domain(view, screen, Objects.requireNonNull(view.snapshot().record(child.id()))).opens(() -> new ManagePage(child.id()));
        }
        screen.button("create", Icons.CREATE).desc().primary().blocked(ChildPage.blocked(view, record, role)).opens(() -> new ChildPage(domain));
        if (!record.domain().isTopLevel()) {
            DomainSettings settings = record.domain().settings();
            inherit(view, record, role, screen, "inherit_members", settings.inheritMembers(),
                    new DomainSettings(!settings.inheritMembers(), settings.inheritRules()));
            inherit(view, record, role, screen, "inherit_rules", settings.inheritRules(),
                    new DomainSettings(settings.inheritMembers(), !settings.inheritRules()));
        }
    }

    private void inherit(View view, DomainRecord record, Role role, Screen.Builder screen, String id, boolean on,
                         DomainSettings flipped) {
        screen.button(id, Icons.INHERIT).desc().state(on).hint(text("ui.hint.toggle"))
                .blocked(denied(view, record, cn.chlchun.yiyundomain.api.Management.SETTINGS)).on((v, _) ->
                        v.run(() -> v.services().domains().setSettings(v.actor(), domain, flipped), _ -> v.refresh()));
    }
}
