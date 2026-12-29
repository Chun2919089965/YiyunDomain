/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.api.flag.PvpMode;
import cn.chlchun.yiyundomain.core.console.StartupBanner;
import cn.chlchun.yiyundomain.core.rules.RegionPolicy;
import java.util.List;
import java.util.Map;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;

/// `advanced/settings.yml`，不常改的设置。`downloads` 在下载依赖之前就要用，由加载器单独读取。
@ConfigSerializable
public record AdvancedConfig(
        LoggingSection logging,
        SafetySection safety,
        ProtectionSection protection,
        FlightSection flight,
        NamesSection names,
        ToolSection tool,
        TextInput textInput,
        MailSection mail,
        HistorySection history,
        AddonsSection addons) {

    @ConfigSerializable
    public record LoggingSection(StartupBanner.Mode startup, boolean ascii, boolean colors) { }

    @ConfigSerializable
    public record SafetySection(int maxClaimChunks, int maxNestingDepth, int maxRegions, int maxChildRegions,
                                int maxOwnerRegions, RegionPolicy.Connectivity connectivity, int maxGap) {
    }

    /// @param modules 各保护模块的开关，键是模块名
    @ConfigSerializable
    public record ProtectionSection(boolean observeOnly, boolean spawnProtection, double denyMessageSeconds,
                                    boolean harvestMatureOnly, boolean checkCommandTeleport, boolean checkPluginTeleport,
                                    PvpMode pvpMode, Map<String, Boolean> modules) {
        public ProtectionSection {
            modules = Map.copyOf(modules);
        }

        public boolean isEnabled(String module) {
            return modules.getOrDefault(module, true);
        }
    }

    @ConfigSerializable
    public record FlightSection(int verifyInterval, FlightSafety safety, FlightMessages messages,
                                List<String> externalFlightPermissions) {
        public FlightSection { externalFlightPermissions = List.copyOf(externalFlightPermissions); }
    }

    public enum Landing { FALL_PROTECTION, SLOW_FALLING, SAFE_LANDING, NONE }

    @ConfigSerializable
    public record FlightSafety(Landing denied, Landing grantRevoked, int maxDurationSeconds) {}

    @ConfigSerializable
    public record FlightMessages(boolean granted, boolean revoked, boolean denied) {}

    @ConfigSerializable
    public record NamesSection(String pattern, int maxLength) {
    }

    @ConfigSerializable
    public record ToolSection(int range, int aroundBelow, int aroundAbove) {
    }

    /// 箱子菜单里输入文字的方式。
    public enum TextInput {
        DIALOG,
        ANVIL,
        CHAT
    }

    @ConfigSerializable
    public record MailSection(int requestDays, int deniedCooldownHours, int retentionDays) {
    }

    /// @param retentionDays 修改记录保留多少天；0 表示一直保留
    @ConfigSerializable
    public record HistorySection(int retentionDays) {
    }

    /// @param trustedPlugins 创建领地时可以免费、不受尺寸限制的插件
    /// @param shareDatabase  附属插件能不能使用本体的数据库连接
    @ConfigSerializable
    public record AddonsSection(List<String> trustedPlugins, boolean shareDatabase, List<String> administrators,
                                List<String> policyProviders, List<String> deliveryProviders) {
        public AddonsSection {
            trustedPlugins = List.copyOf(trustedPlugins);
            administrators = List.copyOf(administrators);
            policyProviders = List.copyOf(policyProviders);
            deliveryProviders = List.copyOf(deliveryProviders);
        }
    }
}
