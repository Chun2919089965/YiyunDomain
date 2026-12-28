/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 领地成员。
///
/// @param domain    所属领地
/// @param player    玩家 UUID
/// @param role      领地主人的哪个身份；访客为空，身份已经被删除时也按访客处理
/// @param manager   管理者身份标记，与具体行为的权限规则相互独立
/// @param overrides 个人覆盖规则，优先于身份
/// @param joinedAt  加入时间
/// @param expiresAt 临时成员的到期时间，可空；到期移除由平台层的定时任务负责
public record Member(
        DomainId domain,
        UUID player,
        @Nullable RoleId role,
        boolean manager,
        RuleSet overrides,
        Instant joinedAt,
        @Nullable Instant expiresAt) {

    public Member {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(overrides, "overrides");
        Objects.requireNonNull(joinedAt, "joinedAt");
    }

    public static Member of(DomainId domain, UUID player, Instant joinedAt) {
        return new Member(domain, player, null, false, RuleSet.EMPTY, joinedAt, null);
    }

    public Member withRole(@Nullable RoleId role) {
        return new Member(domain, player, role, manager, overrides, joinedAt, expiresAt);
    }

    public Member withManager(boolean manager) {
        return new Member(domain, player, role, manager, overrides, joinedAt, expiresAt);
    }

    public Member withOverrides(RuleSet overrides) {
        return new Member(domain, player, role, manager, overrides, joinedAt, expiresAt);
    }
}
