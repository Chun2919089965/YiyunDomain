/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.core.model.ServerId;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一次修改的发起者。
///
/// @param player       玩家 UUID；控制台和系统任务为空
/// @param name         写进历史记录的名字
/// @param bypassChecks 是否跳过权限、限额和冻结检查（管理员操作）。必须显式指定，不由"是不是控制台"隐含
/// @param scope        `bypassChecks` 对哪些服务器的领地有效。对其他服的领地，超出范围时按普通玩家处理
/// @param origin       发起操作的服务器；为空表示就在归属服上发起
/// @param mode         操作方式，写进历史记录
public record Actor(@Nullable UUID player, String name, boolean bypassChecks, AdminScope scope, @Nullable ServerId origin,
                    Mode mode, @Nullable String plugin, java.util.Set<String> exceptions, long validUntil) {

    public Actor(@Nullable UUID player, String name, boolean bypassChecks, AdminScope scope, @Nullable ServerId origin,
                 Mode mode, @Nullable String plugin) {
        this(player, name, bypassChecks, scope, origin, mode, plugin, java.util.Set.of(), 0);
    }

    public Actor limited(java.util.Set<String> categories, long deadline) {
        return new Actor(player, name, false, scope, origin, mode, plugin, categories, deadline);
    }

    public boolean manages(cn.chlchun.yiyundomain.core.model.Domain domain) {
        return skips("management") || !exceptions.isEmpty() && (skips("management@" + domain.id()) || skips("management@" + domain.world()));
    }

    public boolean skips(String operation) {
        return bypassChecks || mode == Mode.LOCAL && exceptions.contains(operation) && System.currentTimeMillis() < validUntil;
    }

    /// 修改是怎么执行的。
    public enum Mode {
        /// 在归属服上直接操作。
        LOCAL,
        /// 在其他服务器上发起，转发给归属服执行。
        REMOTE,
        /// 归属服离线，由网络管理员代管。
        STEWARD
    }

    private static final Actor SYSTEM = new Actor(null, "system", true);

    public Actor {
        exceptions = java.util.Set.copyOf(exceptions);
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(mode, "mode");
    }

    public Actor(@Nullable UUID player, String name, boolean bypassChecks) {
        this(player, name, bypassChecks, AdminScope.NONE, null, Mode.LOCAL, null);
    }

    public static Actor player(UUID player, String name) {
        return new Actor(player, name, false);
    }

    /// 插件自己发起的修改，例如移除到期的临时成员。
    public static Actor system() {
        return SYSTEM;
    }

    /// 服务器或代理的控制台：可以管理全网。
    public static Actor console(String name) {
        return new Actor(null, name, true, AdminScope.NETWORK, null, Mode.LOCAL, null);
    }

    public static Actor plugin(String name) {
        return new Actor(null, name, true, AdminScope.NETWORK, null, Mode.LOCAL, name);
    }

    public boolean isSystem() {
        return SYSTEM.equals(this);
    }

    public Actor withBypass() {
        return new Actor(player, name, true, scope, origin, mode, plugin);
    }

    public Actor withScope(AdminScope scope) {
        return new Actor(player, name, bypassChecks, scope, origin, mode, plugin, exceptions, validUntil);
    }

    /// 从另一台服务器执行时的发起者。
    public Actor via(ServerId origin, Mode mode, boolean bypassChecks) {
        return new Actor(player, name, bypassChecks, scope, origin, mode, plugin);
    }
}
