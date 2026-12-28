/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.time.Instant;
import java.util.UUID;

/// 一条历史记录。修改前后的完整数据由存储层从快照和 `ChangeSet` 生成，用于审计和回滚。
///
/// @param domain 被直接操作的领地
/// @param action 操作名，例如 `create`、`resize`
public record HistoryEntry(DomainId domain, Actor actor, String action, Instant at, UUID operationId) {

    public HistoryEntry(DomainId domain, Actor actor, String action, Instant at) {
        this(domain, actor, action, at, cn.chlchun.yiyundomain.core.id.UuidV7.next());
    }

    /// 和具体领地无关的写入，例如收件箱和模板。这类写入不产生历史记录。
    static HistoryEntry none(Instant at) {
        return new HistoryEntry(new DomainId(new UUID(0, 0)), Actor.system(), "none", at);
    }
}
