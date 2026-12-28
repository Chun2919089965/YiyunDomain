/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/// 成员的一种身份：一个名字和一套权限。
///
/// @param name 名称。自带的身份没有改过名时是 `#` 加标识（见 [#stockName]），显示时换成玩家的语言
/// @param icon 界面图标（原版物品）
public record MemberRole(RoleId id, String name, String icon, RuleSet rules) {

    private static final String STOCK = "#";

    public MemberRole {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(icon, "icon");
        Objects.requireNonNull(rules, "rules");
    }

    /// 自带身份 `preset` 的名称。
    public static String stockName(String preset) {
        return STOCK + preset;
    }

    /// 名称来自哪个自带身份；玩家自己起的名字返回 `null`。
    public @Nullable String stock() {
        int number = name.indexOf('-');
        return isStockName(name) ? name.substring(STOCK.length(), number < 0 ? name.length() : number) : null;
    }

    /// 自带身份的名称后面的编号，例如 `-2`；只在转让领地带来重名的身份时有。
    public String stockNumber() {
        int number = name.indexOf('-');
        return isStockName(name) && number >= 0 ? name.substring(number) : "";
    }

    /// 玩家起名时不能用这种写法。
    public static boolean isStockName(String name) {
        return name.startsWith(STOCK);
    }

    public MemberRole withName(String name) {
        return new MemberRole(id, name, icon, rules);
    }

    public MemberRole withIcon(String icon) {
        return new MemberRole(id, name, icon, rules);
    }

    public MemberRole withRules(RuleSet rules) {
        return new MemberRole(id, name, icon, rules);
    }
}
