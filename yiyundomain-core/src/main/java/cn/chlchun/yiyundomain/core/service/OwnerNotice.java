/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.List;
import java.util.Set;

/// 管理员改了别人的领地时，给主人的收件箱留一条记录。可以在配置中关闭。
public final class OwnerNotice implements CommitGate {

    /// 这些操作自己会通知主人。
    private static final Set<String> SELF_REPORTED = Set.of("transfer", "attachment");

    private volatile boolean enabled = true;

    public void enabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public Result<Commit, List<Failure>> review(DomainSnapshot before, Commit commit) {
        HistoryEntry history = commit.history();
        Actor actor = history.actor();
        Domain domain = before.domain(history.domain());
        if (!enabled || !actor.bypassChecks() || actor.isSystem() || domain == null || commit.changes().isEmpty()
                || SELF_REPORTED.contains(history.action())
                || (actor.player() != null && Role.of(before, domain, actor.player()).atLeast(Role.MANAGER))) {
            return Result.ok(commit);
        }
        SideEffects effects = SideEffects.builder().all(commit.effects()).send(InboxEntry.of(domain.owner(),
                Notice.of("yiyundomain.notice.admin_change").domain(domain).text("admin", actor.name())
                        .term("action", "yiyundomain.action." + history.action()), history.at())).build();
        return Result.ok(commit.with(effects));
    }
}
