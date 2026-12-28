/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import java.util.UUID;

/// 一台服务器上的一个世界，用来在其他服务器上显示位置、迁移归属服。
public record WorldRecord(ServerId server, UUID world, String name, WorldBounds height) {
}
