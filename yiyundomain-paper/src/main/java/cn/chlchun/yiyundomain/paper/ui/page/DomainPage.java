/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 关于某块领地的页面。领地被删除后显示一句说明，而不是报错。
abstract class DomainPage extends Page {

    protected final DomainId domain;

    DomainPage(DomainId domain) {
        this.domain = domain;
    }

    @Override
    public final Screen render(View view) {
        DomainRecord record = view.snapshot().record(domain);
        if (record == null) {
            return Screen.of(this, text("ui.gone.title"), Icons.DELETE).info(text("ui.gone.text")).build();
        }
        Screen.Builder screen = start(view, record);
        describe(view, record, screen);
        fill(view, record, view.role(record.domain()), screen);
        view.extend(id(), domain, screen);
        return screen.build();
    }

    /// 每个领地页面都有的内容：标题里的占位符、在哪台服务器。
    static void describe(View view, DomainRecord record, Screen.Builder screen) {
        Cards.variables(view, record).forEach(screen::argument);
        Component remote = view.remote(record.domain());
        if (remote != null) {
            screen.info(remote);
        }
    }

    protected Screen.Builder start(View view, DomainRecord record) {
        return Screen.of(this, text("ui." + id() + ".title", arg("domain", Texts.domain(record.domain()))), Icons.of(record.domain()));
    }

    protected abstract void fill(View view, DomainRecord record, Role role, Screen.Builder screen);

    // ———————————————————————— 不能操作的原因 ————————————————————————

    /// 修改领地前的共同条件：身份、状态、没有租出去。
    protected static @Nullable Component denied(View view, DomainRecord record, cn.chlchun.yiyundomain.api.Management operation) {
        return view.can(record.domain(), operation) ? uneditable(view, record) : text("ui.need.manager");
    }

    protected static @Nullable Component denied(View view, DomainRecord record, Role role, Role required) {
        if (!role.atLeast(required)) {
            return text(required == Role.OWNER ? "ui.need.owner" : "ui.need.manager");
        }
        return uneditable(view, record);
    }

    protected static @Nullable Component uneditable(View view, DomainRecord record) {
        List<Failure> failures = view.services().domains().rules().checkEditable(view.snapshot(), record.domain().id());
        return failures.isEmpty() ? null : view.failures(failures);
    }
}
