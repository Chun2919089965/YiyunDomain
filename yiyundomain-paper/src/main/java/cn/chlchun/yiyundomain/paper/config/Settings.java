/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.economy.Policies;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.rules.NamePolicy;
import cn.chlchun.yiyundomain.paper.ui.FlagMenus;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

/// 全部配置的不可变快照。要么整体加载成功，要么抛出 [ConfigException]，调用方继续使用旧配置。
///
/// @param standard 没有单独设置的世界使用的规则
/// @param worlds     `rules/worlds/` 里各个世界的设置，键是世界名
public record Settings(
        MainConfig main,
        DateTimeFormatter placeholderDate,
        AdvancedConfig advanced,
        BackupPolicy backup,
        BorderConfig borders,
        MapConfig maps,
        StorageConfig storage,
        NamePolicy names,
        TierIndex tierIndex,
        EconomyConfig economy,
        FlagTable flags,
        FlagMenus flagMenus,
        WorldConfig standard,
        Map<String, WorldConfig> worlds,
        RoleDefaults roles,
        Interactions interactions) {

    public Settings {
        worlds = Map.copyOf(worlds);
    }

    public List<Tier> tiers() {
        return tierIndex.ordered();
    }

    /// 本服的标识。
    public ServerId server() {
        return network().server();
    }

    public NetworkConfig network() {
        return storage.network();
    }

    public UpdatePolicy updates() {
        return main.updates();
    }

    /// 玩家适用的限额档案：优先级最高的匹配项，都不匹配时是默认档案。
    public Tier tier(Predicate<String> hasPermission) {
        return tierIndex.match(hasPermission);
    }

    /// 按名称查找档案，用于不在线的玩家；档案已经被删掉时使用默认档案。
    public Tier tier(@Nullable String name) {
        return tierIndex.named(name);
    }

    /// 没有单独设置的世界的规则。
    public WorldRules defaultRules() {
        return new WorldRules(standard.wilderness(), standard.permissions());
    }

    public boolean claimEnabled(String world) {
        return worlds.getOrDefault(world, standard).enabled();
    }

    /// 单独设置过的世界的规则，键是世界名。
    public Map<String, WorldRules> worldRules() {
        Map<String, WorldRules> rules = new HashMap<>();
        worlds.forEach((name, world) -> rules.put(name, new WorldRules(world.wilderness(),
                world.permissions())));
        return rules;
    }

    /// 价格、交易、维护费、不活跃和申请的规则。
    ///
    /// @param worldId   世界名对应的 UID；还没有加载时返回 `null`
    /// @param tierOf 玩家最近一次匹配的档案，离线玩家也按该档案计费
    public Policies policies(Function<String, @Nullable UUID> worldId, Function<UUID, Tier> tierOf) {
        return economy.policies(main, roles.newcomer(), standard, worlds, worldId, tierOf);
    }

    /// 控制台和没有对应翻译的场合使用的语言。
    public Locale language() {
        return Locale.forLanguageTag(main.language().replace('_', '-'));
    }

    /// @param flagTable 用 `rules/flags/` 的改动生成 flag 表：启动时关闭注册窗口，热重载时更换改动
    public static Settings load(ConfigFiles files, Function<Map<FlagKey, FlagOverride>, FlagTable> flagTable) throws ConfigException {
        try {
            return read(files, flagTable);
        } catch (ConfigException e) {
            throw files.locate(e);
        }
    }

    private static Settings read(ConfigFiles files, Function<Map<FlagKey, FlagOverride>, FlagTable> flagTable) throws ConfigException {
        MainConfig main = ConfigFiles.map(ConfigFiles.MAIN, files.load(ConfigFiles.MAIN), MainConfig.class);
        validate(main);
        DateTimeFormatter placeholderDate = main.placeholders().formatter();
        AdvancedConfig advanced = AdvancedConfig.load(files);
        validate(advanced);
        BorderConfig borders = BorderConfig.load(files);
        MapConfig maps = MapConfig.load(files);
        NamePolicy names;
        try {
            names = new NamePolicy(Pattern.compile(main.claim().names().pattern()), main.claim().names().maxLength());
        } catch (PatternSyntaxException e) {
            throw new ConfigException(ConfigFiles.MAIN, "claim.names.pattern", "不是正确的正则表达式（" + e.getDescription() + "）");
        }
        StorageConfig storage = StorageConfig.load(files);
        Map<String, WorldConfig.Source> sections = WorldConfig.sources(files);
        List<Tier> tiers = Limits.load(files, sections);
        EconomyConfig economy = EconomyConfig.load(files, tiers);
        ConfigurationNode interactions = files.load(ConfigFiles.INTERACTIONS,
                KnownKeys.of("interact-block", "use-item-on-block", "interact-entity", "craftengine"));

        // 先解析所有不依赖 flag 表的文件，最后才关闭注册窗口：它只能成功一次。
        var permissions = PermissionsConfig.resolve(files, flagTable);
        FlagTable flags = permissions.flags();
        Interactions.restoreMissingMappings(files, interactions, flags);
        FlagMenus menus = permissions.flagMenus();
        WorldConfig standard = sections.remove("").load(files, flags, null);
        Map<String, WorldConfig> worlds = new HashMap<>();
        for (var section : sections.entrySet()) {
            worlds.put(section.getKey(), section.getValue().load(files, flags, standard));
        }
        return new Settings(main, placeholderDate, advanced, BackupPolicy.load(files), borders, maps, storage, names, new TierIndex(tiers), economy, flags, menus, standard, worlds, RoleDefaults.load(files, flags),
                Interactions.load(ConfigFiles.INTERACTIONS, interactions, flags));
    }

    private static void validate(MainConfig main) throws ConfigException {
        String file = ConfigFiles.MAIN;
        main.updates().validate(file, "updates.");
        between(file, "audit.retention-days", main.audit().retentionDays(), 0, 36500);
        try { main.audit().zone(); }
        catch (java.time.DateTimeException invalid) { throw new ConfigException(file, "audit.time-zone", "请填写有效时区或留空"); }
        require(ItemSource.parse(main.claim().tool().material()) != null, file, "claim.tool.material", "没有这种物品: " + main.claim().tool().material());
        require(main.greetings().style() != MainConfig.GreetingStyle.DEFAULT, file, "greetings.style", "请选择 TITLE、ACTION_BAR 或 NONE");
        require(main.ui().standard() != Preferences.Ui.AUTO, file, "ui.default", "只能写 DIALOG 或 CHEST");
        between(file, "claim.names.max-length", main.claim().names().maxLength(), 1, 64);
        between(file, "claim.tool.range", main.claim().tool().range(), 1, 200);
        between(file, "claim.around.below", main.claim().around().below(), 0, 384);
        between(file, "claim.around.above", main.claim().around().above(), 0, 384);
        require(main.mail().requestDays() >= 1, file, "mail.request-days", "至少是 1");
        require(main.mail().retentionDays() >= 1, file, "mail.retention-days", "至少是 1");
        require(main.mail().unreadRetentionDays() >= 0, file, "mail.unread-retention-days", "不能是负数");
        require(main.mail().deniedCooldownHours() >= 0, file, "mail.denied-cooldown-hours", "不能是负数");
        require(main.inactive().days() >= 1, file, "inactive.days", "至少是 1");
        require(main.inactive().graceDays() >= 1, file, "inactive.grace-days", "至少是 1");
    }

    private static void validate(AdvancedConfig advanced) throws ConfigException {
        String file = ConfigFiles.ADVANCED;
        between(file, "safety.max-claim-chunks", advanced.safety().maxClaimChunks(), 1, 1_048_576);
        between(file, "safety.max-regions", advanced.safety().maxRegions(), 1, 128);
        between(file, "safety.max-child-regions", advanced.safety().maxChildRegions(), 1, 128);
        between(file, "safety.max-owner-regions", advanced.safety().maxOwnerRegions(), 1, 1_000_000);
        between(file, "safety.max-gap", advanced.safety().maxGap(), 0, 65536);
        between(file, "safety.max-nesting-depth", advanced.safety().maxNestingDepth(), 1, 256);
        between(file, "monitoring.queue-warning", advanced.monitoring().queueWarning(), 1, 1024);
        between(file, "monitoring.slow-commit-millis", advanced.monitoring().slowCommitMillis(), 1, 60000);
        file = ConfigFiles.PROTECTION;
        between(file, "flight.verify-interval", advanced.flight().verifyInterval(), 2, 200);
        between(file, "flight.safety.max-duration-seconds", advanced.flight().safety().maxDurationSeconds(), 1, 120);
        require(advanced.flight().externalFlightPermissions().stream().noneMatch(String::isBlank), file,
                "flight.external-flight-permissions", "权限节点不能为空");
        require(advanced.protection().denyMessageSeconds() >= 0, file, "protection.deny-message-seconds", "不能是负数");
        file = ConfigFiles.ADVANCED;
        require(advanced.history().retentionDays() >= 0, file, "history.retention-days", "不能是负数");
        require(advanced.history().paymentDays() >= 0, file, "history.payment-days", "不能是负数");
        require(advanced.history().contractDays() >= 0, file, "history.contract-days", "不能是负数");
        between(file, "history.batch-size", advanced.history().batchSize(), 1, 1000);
    }

    static void between(String file, String path, int value, int min, int max) throws ConfigException {
        require(value >= min && value <= max, file, path, "要在 " + min + " 到 " + max + " 之间");
    }

    /// 权限名，省略命名空间时是自带的权限。写法不对时为空。
    public static @Nullable FlagKey parseFlag(String text) {
        try {
            return text.indexOf(':') < 0 ? FlagKey.builtin(text) : FlagKey.parse(text);
        } catch (IllegalArgumentException _) {
            return null;
        }
    }

    static void require(boolean condition, String file, String path, String reason) throws ConfigException {
        if (!condition) {
            throw new ConfigException(file, path, reason);
        }
    }
}
