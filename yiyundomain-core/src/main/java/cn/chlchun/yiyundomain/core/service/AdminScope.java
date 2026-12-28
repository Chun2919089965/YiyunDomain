/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.core.model.ServerId;
import java.util.Set;

/// 管理员能管理哪些服务器上的领地。在发起操作的服务器上按权限节点算出。
///
/// @param network 全网，包括归属服离线时的代管
/// @param servers 可以管理的服务器
public record AdminScope(boolean network, Set<ServerId> servers) {

    /// 不是管理员。
    public static final AdminScope NONE = new AdminScope(false, Set.of());

    public static final AdminScope NETWORK = new AdminScope(true, Set.of());

    public AdminScope {
        servers = Set.copyOf(servers);
    }

    public boolean covers(ServerId server) {
        return network || servers.contains(server);
    }

    public boolean isEmpty() {
        return !network && servers.isEmpty();
    }
}
