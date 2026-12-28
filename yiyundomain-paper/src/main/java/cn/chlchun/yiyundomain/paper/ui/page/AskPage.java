/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;

/// 申请权限：列出自己现在没有的权限，点一下就发出申请。
public final class AskPage extends DomainPage {

    public AskPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "ask";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        DomainSnapshot snapshot = view.snapshot();
        screen.info(text("ui.ask.info"));
        screen.list(text("ui.ask.empty"));
        for (FlagKey flag : Cards.roots(view, FlagKind.PRIVILEGE)) {
            if (snapshot.flags().requestable(flag).stream().allMatch(leaf ->
                    snapshot.explainPrivilege(record.domain(), view.player(), leaf).allowed())) {
                continue;
            }
            boolean pending = view.mailbox().requests().stream().anyMatch(request -> request.isPending() && request.domain().equals(domain)
                    && request.requester().equals(view.player()) && flag.equals(request.flag()));
            screen.entry("ask_" + flag.path(), RuleEntries.display(view, flag), Texts.flag(flag))
                    .blocked(pending ? text("ui.domain.join.pending") : null).hint(text("ui.ask.hint")).on((v, _) ->
                            v.run(() -> v.services().mail().permission(v.actor(), domain, flag), _ -> v.notice(text("ui.request_sent"))));
        }
    }
}
