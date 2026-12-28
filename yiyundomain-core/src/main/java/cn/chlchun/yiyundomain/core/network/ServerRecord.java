/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import java.time.Instant;
import java.util.UUID;

/// 登记在数据库里的一台服务器。
///
/// @param instance  每次启动都不同，用来发现两台服务器用了同一个标识
/// @param heartbeat 最后一次心跳；正常停止后为 [Instant#EPOCH]
/// @param connected 是否连着同步总线。为假时其他服务器要通过数据库给它留言
/// @param protocol  跨服协议的版本
public record ServerRecord(ServerId id, String displayName, UUID instance, Instant heartbeat, boolean connected,
                           int protocol) {
}
