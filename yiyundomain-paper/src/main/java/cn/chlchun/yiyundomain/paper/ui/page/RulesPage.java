/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 领地里访客、环境或一名成员的权限：每个分类一张卡片，点进去逐项设置；也可以直接搜索某一项。
public final class RulesPage extends RulePage {

    private final DomainId domain;
    private final RuleSubject subject;

    public RulesPage(DomainId domain, RuleSubject subject) {
        super(new RuleTarget.InDomain(domain, subject));
        this.domain = domain;
        this.subject = subject;
    }

    @Override
    public String id() {
        return "rules";
    }

    @Override
    protected void fill(View view, RuleSet rules, @Nullable Component denied, Screen.Builder screen) {
        screen.info("ui.rules.domain", Texts.domain(view.snapshot(), domain));
        screen.info(target.about());
        screen.info("ui.rules.changed", Component.text(Cards.customCount(view, rules)));
        String query = form().text("query").toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            RuleEntries.categories(view, target, denied, screen);
        } else {
            search(view, query, denied, screen);
        }
        if (!(subject instanceof RuleSubject.OfMember)) {
            // 访客和环境是同一块领地的两面，来回切换不用退回上一页。
            boolean environment = subject instanceof RuleSubject.Environment;
            screen.button("kind", environment ? Icons.RULES : Icons.ENVIRONMENT)
                    .label(text(environment ? "ui.rules.to_guest" : "ui.rules.to_environment"))
                    .hint(text("ui.hint.click"))
                    .on((v, _) -> v.replace(new RulesPage(domain, environment ? new RuleSubject.Guest() : new RuleSubject.Environment())));
            screen.button("preset", Icons.PRESET).desc().blocked(denied).opens(() -> new PresetsPage(domain, subject));
        }
        screen.search(view, Icons.SEARCH, 32);
        screen.button("search", Icons.SEARCH).on((current, _) -> changed(current, "query"));
        RuleEntries.clear(view, target, rules, denied, screen);
    }

    private void search(View view, String query, @Nullable Component denied, Screen.Builder screen) {
        FlagTable flags = view.snapshot().flags();
        screen.list(text("ui.rules.none"));
        view.flagMenus().groups().stream().filter(group -> group.kind() == target.kind())
                .flatMap(group -> group.flags().stream()).distinct().filter(key -> !flags.isDisabled(flags.requireId(key))
                        && !flags.isCategory(flags.requireId(key)) && Cards.isVisible(view, flags, flags.requireId(key)))
                .filter(key -> key.asString().contains(query) || matchesCategory(view, flags, key, query)
                        || view.plain(RuleEntries.label(view, key)).toLowerCase(Locale.ROOT).contains(query))
                .forEach(key -> RuleEntries.toggle(view, target, key, denied, screen));
    }

    /// 输入分类名时列出它的全部细项。
    private static boolean matchesCategory(View view, FlagTable flags, FlagKey key, String query) {
        int parent = flags.parent(flags.requireId(key));
        return view.flagMenus().groups().stream().anyMatch(group -> group.flags().contains(key)
                && view.plain(RuleEntries.label(view, group.key())).toLowerCase(Locale.ROOT).contains(query))
                || parent >= 0 && view.plain(RuleEntries.label(view, flags.key(parent))).toLowerCase(Locale.ROOT).contains(query);
    }

    @Override
    protected void changed(View view, String field) {
        firstPage();
        view.refresh();
    }
}
