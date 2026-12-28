/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一次修改的发起者。
///
/// @param player       玩家；控制台、插件和自动处理为空
/// @param name         写进历史记录的名字
/// @param bypassChecks 是否跳过权限、限额和冻结检查。必须显式指定
public record DomainActor(@Nullable UUID player, String name, boolean bypassChecks) {

    public DomainActor {
        Objects.requireNonNull(name, "name");
        if (name.isBlank() || name.length() > 32) {
            throw new IllegalArgumentException("名字的长度必须在 1 到 32 之间: " + name);
        }
    }

    /// 以玩家的身份修改，检查和收费都与玩家自己操作一样。
    public static DomainActor player(UUID player, String name) {
        return new DomainActor(Objects.requireNonNull(player, "player"), name, false);
    }

    /// 以插件的身份修改，须通过获得 ADMINISTER 授权的附属上下文的 editor 提交；名称本身不授予权限。
    public static DomainActor plugin(String name) {
        return new DomainActor(null, name, true);
    }
}
