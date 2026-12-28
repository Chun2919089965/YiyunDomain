/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/// 发件箱里的一条消息。
///
/// @param payload 已经编码好的内容
public record OutboxMessage(UUID id, ServerId origin, String payload, Instant createdAt) {

    public OutboxMessage {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
