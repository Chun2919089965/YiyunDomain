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

/// `advanced/system.yml`，不常改的设置。`downloads` 在下载依赖之前就要用，由加载器单独读取。
@ConfigSerializable
public record AdvancedConfig(
        LoggingSection logging,
        SafetySection safety,
        ProtectionSection protection,
        FlightSection flight,
        Monitoring monitoring,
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

        public java.util.Set<String> disabledModules() {
            return modules.entrySet().stream().filter(entry -> !entry.getValue()).map(Map.Entry::getKey)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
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
    public record Monitoring(boolean blockReadOnlyLogin, int queueWarning, int slowCommitMillis) { }

    enum Ability { TRUSTED_CREATION, ADMINISTRATION, POLICY, DELIVERY }

    public void requireSameModules(AdvancedConfig next) throws ConfigException {
        if (!protection.modules().equals(next.protection.modules())) {
            throw new ConfigException(ConfigFiles.PROTECTION, "protection.modules", "监听模块只能在重启后切换，本次未重载任何设置");
        }
    }

    static AdvancedConfig load(ConfigFiles files) throws ConfigException {
        var system = files.load(ConfigFiles.ADVANCED);
        var protection = files.load(ConfigFiles.PROTECTION);
        var switches = protection.node("protection", "modules");
        Settings.require(switches.isMap(), ConfigFiles.PROTECTION, "protection.modules", "请按模块填写开关");
        for (var option : switches.childrenMap().values()) {
            Settings.require(option.rawScalar() instanceof Boolean, ConfigFiles.PROTECTION, ConfigFiles.path(option), "必须填写 true 或 false");
        }
        Settings.require(protection.node("protection", "observe-only").rawScalar() instanceof Boolean,
                ConfigFiles.PROTECTION, "protection.observe-only", "必须填写 true 或 false");
        var addons = files.load(ConfigFiles.ADDONS, KnownKeys.of("share-database")
                .with("plugins", KnownKeys.each(KnownKeys.of("abilities"))));
        var abilities = new java.util.EnumMap<Ability, List<String>>(Ability.class);
        for (var ability : Ability.values()) { abilities.put(ability, new java.util.ArrayList<>()); }
        var plugins = addons.node("plugins");
        Settings.require(plugins.isMap(), ConfigFiles.ADDONS, "plugins", "请按插件名分行填写");
        for (var entry : plugins.childrenMap().entrySet()) {
            var list = entry.getValue().node("abilities");
            String name = entry.getKey().toString();
            Settings.require(!name.isBlank() && list.isList(), ConfigFiles.ADDONS, ConfigFiles.path(list), "请填写插件名及能力列表");
            for (var item : list.childrenList()) {
                var ability = ConfigFiles.map(ConfigFiles.ADDONS, item, Ability.class);
                Settings.require(!abilities.get(ability).contains(name), ConfigFiles.ADDONS, ConfigFiles.path(item), "重复授权");
                abilities.get(ability).add(name);
            }
        }
        return new AdvancedConfig(ConfigFiles.map(ConfigFiles.ADVANCED, system.node("logging"), LoggingSection.class),
                ConfigFiles.map(ConfigFiles.ADVANCED, system.node("safety"), SafetySection.class),
                ConfigFiles.map(ConfigFiles.PROTECTION, protection.node("protection"), ProtectionSection.class),
                ConfigFiles.map(ConfigFiles.PROTECTION, protection.node("flight"), FlightSection.class),
                ConfigFiles.map(ConfigFiles.ADVANCED, system.node("monitoring"), Monitoring.class),
                ConfigFiles.map(ConfigFiles.ADVANCED, system.node("history"), HistorySection.class),
                new AddonsSection(abilities.get(Ability.TRUSTED_CREATION), ConfigFiles.map(ConfigFiles.ADDONS,
                        addons.node("share-database"), Boolean.class), abilities.get(Ability.ADMINISTRATION),
                        abilities.get(Ability.POLICY), abilities.get(Ability.DELIVERY)));
    }

    /// 箱子菜单里输入文字的方式。
    public enum TextInput {
        DIALOG,
        ANVIL,
        CHAT
    }

    @ConfigSerializable
    public record MailSection(int requestDays, int deniedCooldownHours, int retentionDays, int unreadRetentionDays) {
    }

    /// @param retentionDays 修改记录保留多少天；0 表示一直保留
    @ConfigSerializable
    public record HistorySection(int retentionDays, int paymentDays, int contractDays, int batchSize) {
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
