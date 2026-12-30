/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.service.AdminScope;
import cn.chlchun.yiyundomain.network.Peer;
import java.util.stream.Collectors;
import org.bukkit.permissions.Permissible;

/// Bukkit 权限节点，默认值在 `paper-plugin.yml` 中声明。
public final class Permissions {

    public static final String USE = "yiyundomain.use";
    public static final String CREATE = "yiyundomain.create";
    public static final String WAND = "yiyundomain.wand";
    public static final String TELEPORT = "yiyundomain.teleport";
    public static final String ADMIN = "yiyundomain.admin";
    public static final String ADMIN_BYPASS = "yiyundomain.admin.bypass";

    /// 可以管理全网的领地，包括归属服离线时代管。
    public static final String ADMIN_NETWORK = "yiyundomain.admin.network";
    /// 后面加服务器标识：可以远程管理那台服务器上的领地。
    public static final String ADMIN_SERVER = "yiyundomain.admin.server.";

    private Permissions() {
    }

    /// 能不能使用管理命令和页面；具体能管理哪些领地看 [#administers]。
    public static boolean isAdmin(Permissible sender) {
        return sender.hasPermission(ADMIN) || sender.hasPermission(ADMIN_NETWORK) || sender.getEffectivePermissions().stream()
                .anyMatch(granted -> granted.getValue() && granted.getPermission().startsWith(ADMIN_SERVER));
    }

    public static boolean canBypass(Permissible sender) {
        return sender.hasPermission(ADMIN_BYPASS) || cn.chlchun.yiyundomain.paper.session.AccessSettings.CATEGORIES.stream()
                .anyMatch(category -> sender.hasPermission(ADMIN_BYPASS + "." + category));
    }

    /// 可以远程管理哪些服务器。
    public static AdminScope scope(YiyunDomainPlatform platform, Permissible sender) {
        if (!platform.network().isEnabled()) {
            return AdminScope.NONE;
        }
        return sender.hasPermission(ADMIN_NETWORK) ? AdminScope.NETWORK : new AdminScope(false, platform.network().peers().stream()
                .map(Peer::id).filter(server -> sender.hasPermission(ADMIN_SERVER + server.value())).collect(Collectors.toSet()));
    }

    public static boolean administers(YiyunDomainPlatform platform, Permissible sender, ServerId server) {
        return !platform.network().isEnabled() ? sender.hasPermission(ADMIN)
                : server.equals(platform.network().self()) && sender.hasPermission(ADMIN) || scope(platform, sender).covers(server);
    }

    public static boolean administers(YiyunDomainPlatform platform, Permissible sender, Domain domain) {
        return platform.network().isRemote(domain) ? administers(platform, sender, domain.server())
                : administers(platform, sender, platform.network().self());
    }
}
