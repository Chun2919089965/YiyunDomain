/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.mail;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 需要对方处理的申请。
///
/// @param target     被邀请的玩家；发给领地的申请（加入、权限）为空，由主人和管理者处理
/// @param flag       申请的权限，只用于权限申请
/// @param resolvedBy 处理的人；到期作废时为空
public record DomainRequest(
        UUID id,
        Kind kind,
        DomainId domain,
        UUID requester,
        @Nullable UUID target,
        @Nullable FlagKey flag,
        String message,
        Status status,
        Instant createdAt,
        Instant expiresAt,
        @Nullable UUID resolvedBy,
        @Nullable Instant resolvedAt) {

    public enum Kind {
        INVITE,
        JOIN,
        PERMISSION
    }

    public enum Status {
        PENDING,
        APPROVED,
        DENIED,
        EXPIRED,
        WITHDRAWN
    }

    public DomainRequest {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(requester, "requester");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(status, "status");
        if ((kind == Kind.INVITE) != (target != null)) {
            throw new IllegalArgumentException("只有成员邀请有收件人: " + id);
        }
        if ((kind == Kind.PERMISSION) != (flag != null)) {
            throw new IllegalArgumentException("只有权限申请有 flag: " + id);
        }
    }

    public boolean isPending() {
        return status == Status.PENDING;
    }

    public DomainRequest resolved(Status status, @Nullable UUID by, Instant now) {
        return new DomainRequest(id, kind, domain, requester, target, flag, message, status, createdAt, expiresAt, by, now);
    }
}
