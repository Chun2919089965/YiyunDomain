/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/// 群组里的一台服务器现在的状态。
///
/// @param lastSeen 最后一次有心跳的时间；从来没有或正常停止时为空
/// @param players  在线人数；不知道时为 -1
/// @param self     就是本服
public record Peer(ServerId id, String displayName, boolean online, @Nullable Instant lastSeen, boolean connected,
                   int protocol, int players, boolean self) {
}
