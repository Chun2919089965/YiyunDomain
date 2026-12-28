/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.MailService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;

/// 申请加入领地。
final class JoinPage extends DomainPage {

    JoinPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "join";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        screen.info(text("ui.join.info", arg("owner", view.name(record.domain().owner()))));
        screen.paragraph("message", Icons.EDIT, "", MailService.MAX_MESSAGE);
        screen.button("send", Icons.SEND).primary().on((v, _) ->
                v.run(() -> v.services().mail().join(v.actor(), domain, form().text("message")), _ -> {
                    v.back();
                    v.notice(text("ui.request_sent"));
                }));
    }
}
