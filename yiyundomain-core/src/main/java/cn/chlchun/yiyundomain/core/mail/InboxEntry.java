/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.mail;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 收件箱里的一条。需要处理的申请和定向转让另有数据，这里只指向它们。
///
/// @param request 指向的申请；定向转让的邀请没有申请，用 `offer` 指向挂牌的领地
public record InboxEntry(
        UUID id,
        UUID player,
        Notice notice,
        @Nullable UUID request,
        @Nullable DomainId offer,
        Instant createdAt,
        boolean read) {

    public InboxEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(notice, "notice");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public static InboxEntry of(UUID player, Notice notice, Instant now) {
        return new InboxEntry(UuidV7.next(), player, notice, null, null, now, false);
    }

    public InboxEntry forRequest(UUID request) {
        return new InboxEntry(id, player, notice, request, null, createdAt, read);
    }

    public InboxEntry forOffer(DomainId domain) {
        return new InboxEntry(id, player, notice, null, domain, createdAt, read);
    }

    public InboxEntry asRead() {
        return read ? this : new InboxEntry(id, player, notice, request, offer, createdAt, true);
    }
}
