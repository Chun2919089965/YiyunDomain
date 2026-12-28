/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一条消息和它的收发信息。
///
/// @param to 接收方；为空时发给所有服务器
public record Envelope(UUID id, ServerId from, @Nullable ServerId to, Instant at, Message body) {

    /// 代理使用的标识的前缀，服务器标识不能以它开头。
    public static final String PROXY_PREFIX = "_proxy";

    public Envelope {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(body, "body");
    }

    public boolean isFromProxy() {
        return isProxy(from);
    }

    public static boolean isProxy(ServerId id) {
        return id.value().startsWith(PROXY_PREFIX);
    }
}
