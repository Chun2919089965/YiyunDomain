/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.RoleId;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;
import org.spongepowered.configurate.objectmapping.meta.Setting;

/// `config.yml`，只放最常用的设置。缺少的项用 jar 内默认文件补齐，所以这里的字段都不为空。
@ConfigSerializable
public record MainConfig(
        String language,
        ClaimSection claim,
        UiSection ui,
        GreetingsSection greetings,
        PlaceholderSection placeholders,
        MembersSection members,
        InactiveSection inactive,
        AdminSection admin,
        BStatsSection bstats,
        UpdatePolicy updates) {

    /// @param tool 圈地用的物品，写法见 [ItemSource]
    @ConfigSerializable
    public record ClaimSection(ClaimMode mode, String tool) {
    }

    @ConfigSerializable
    public record UiSection(@Setting("default") Preferences.Ui standard) {
    }

    @ConfigSerializable
    public record GreetingsSection(GreetingStyle style, boolean wilderness) {
    }

    @ConfigSerializable
    public record PlaceholderSection(String wilderness, String none, String unlimited, String allowed, String denied, String dateFormat) {
        public DateTimeFormatter formatter() throws ConfigException {
            try {
                if (dateFormat.isBlank() || dateFormat.length() > 100) { throw new IllegalArgumentException(); }
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern(dateFormat, Locale.ROOT).withZone(ZoneId.systemDefault());
                formatter.format(Instant.EPOCH);
                return formatter;
            } catch (IllegalArgumentException | DateTimeException invalid) {
                throw new ConfigException(ConfigFiles.MAIN, "placeholders.date-format", "请填写有效的日期格式，例如 yyyy-MM-dd HH:mm");
            }
        }
    }

    public enum GreetingStyle {
        TITLE,
        ACTION_BAR,
        NONE
    }

    @ConfigSerializable
    public record MembersSection(String defaultRole) {

        /// 主人没有另外选择时，新成员的身份。
        public RoleId newcomer() {
            return new RoleId(defaultRole);
        }
    }

    /// 主人很久没上线的领地。
    @ConfigSerializable
    public record InactiveSection(boolean enabled, int days, int graceDays) {
    }

    @ConfigSerializable
    public record BStatsSection(boolean enabled) {
    }

    /// @param notifyOwner 管理员修改领地后是否通知主人
    @ConfigSerializable
    public record AdminSection(boolean bypassByDefault, boolean notifyOwner, boolean logDenials, boolean blockReadOnlyLogin,
                               int queueWarning, int slowCommitMillis) {
    }
}
