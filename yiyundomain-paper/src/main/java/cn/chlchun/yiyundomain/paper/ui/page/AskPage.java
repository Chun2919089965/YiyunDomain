/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import org.jspecify.annotations.Nullable;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;

/// 申请权限：列出自己现在没有的权限，点一下就发出申请。
public final class AskPage extends DomainPage {
    private final @Nullable FlagKey category;

    public AskPage(DomainId domain) {
        this(domain, null);
    }

    private AskPage(DomainId domain, @Nullable FlagKey category) {
        super(domain);
        this.category = category;
    }

    @Override
    public String id() {
        return "ask";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        screen.info(text("ui.ask.info"));
        screen.list(text("ui.ask.empty"));
        String query = searchList(view, screen);
        boolean pending = view.mailbox().requests().stream().anyMatch(request -> request.isPending() && request.domain().equals(domain)
                && request.requester().equals(view.player()) && request.kind() == DomainRequest.Kind.PERMISSION);
        if (pending) { screen.info(text("ui.domain.join.pending")); }
        FlagChoices.show(view, screen, category, query, key -> !view.snapshot().explainPrivilege(record.domain(), view.player(), key).allowed(),
                key -> new AskPage(domain, key), (key, row) -> row.blocked(pending ? text("ui.domain.join.pending") : null)
                        .hint(text("ui.ask.hint")).on((next, _) -> next.run(() -> next.services().mail().permission(next.actor(), domain, key),
                                _ -> next.notice(text("ui.request_sent")))));
    }
}
