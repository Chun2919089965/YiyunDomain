/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.console.StartupBanner;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagRegistry;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.RegionPolicy;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.paper.craftengine.CraftEngineBridge;
import cn.chlchun.yiyundomain.paper.ui.FlagMenus;
import cn.chlchun.yiyundomain.storage.Dialect;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.spongepowered.configurate.ConfigurationNode;

class ConfigFilesTest {

    @TempDir
    private Path directory;

    private ConfigFiles files() {
        return new ConfigFiles(directory, getClass().getClassLoader());
    }

    @Test void defaultRolesCanBeLoadedAndCustomRolesCannotGrantSpecialPowers() throws Exception {
        var files = files();
        var flags = PermissionsConfig.resolve(files, Fixtures::builtinFlags).flags();
        var defaults = RoleDefaults.load(files, flags);
        assertEquals("construction", defaults.newcomer().value());
        assertEquals(7, defaults.stock().size());
        var construction = defaults.stock().stream().filter(role -> role.id().equals(defaults.newcomer())).findFirst().orElseThrow();
        assertEquals(cn.chlchun.yiyundomain.api.flag.TriState.DENY, construction.rules().get(BuiltinFlags.CONTAINER_CHEST));
        assertEquals(cn.chlchun.yiyundomain.api.flag.TriState.ALLOW, construction.rules().get(BuiltinFlags.BUILD_PLACE));
        assertTrue(defaults.stock().getLast().rules().values().containsKey(BuiltinFlags.BUILD_PLACE));
        assertFalse(defaults.stock().getLast().rules().values().containsKey(BuiltinFlags.GRANT_FLIGHT));
        String template = text("roles.yml");
        for (String bad : List.of("extends: builder", "permissions: {movement.grant_flight: allow}", "permissions: {unknown: allow}", "permisisons: {}")) {
            write("roles.yml", template.replace("extends: friend\n    permissions:\n      build: allow", bad));
            assertThrows(ConfigException.class, () -> RoleDefaults.load(files(), flags), bad);
        }
    }

    @Test void worldCapsOnlyTightenAndExplainUsesActualParentAndFile() throws Exception {
        write("limitations/Vip.yml", "priority: 1\n");
        write("limitations/elite.yml", "extends: vip\npriority: 2\n");
        write("worlds/default.yml", "caps: {max-domains: 6}\n");
        write("worlds/mine.yml", "profiles: {Vip: {max-domains: 10, members: {max-members: 11}}}\ncaps: {max-domains: 8}\n");
        var files = files();
        var tier = tiers(files).getFirst();
        assertEquals(6, tier.limits("mine").maxDomainsInWorld());
        assertEquals(11, tier.limits("mine").maxMembersPerDomain());
        assertTrue(files.snapshot().explain("domains.per-world", tier, "mine").toString().contains("caps.max-domains = 6"));
        assertTrue(files.snapshot().explain("members.max-members", tier, "mine").toString().contains("profiles.Vip.members.max-members = 11"));
        write("worlds/mine.yml", "caps: {max-domains: -1}\n");
        assertThrows(ConfigException.class, () -> tiers(files()));
    }

    @Test void interactionBatchesBeatBundledMappingsButNotIndividualOverrides() throws Exception {
        String batch = "interact-block:\n  none: [chest, barrel]\n";
        write(ConfigFiles.INTERACTIONS, batch + "  minecraft:barrel: container.chest\n");
        var files = files();
        var root = files.load(ConfigFiles.INTERACTIONS, KnownKeys.ANY).node("interact-block");
        assertTrue(files.snapshot().explain("interact-block.minecraft:chest", null, "").toString().contains("interactions.yml:2"));
        assertEquals("none", root.node("minecraft:chest").getString());
        assertEquals("container.chest", root.node("minecraft:barrel").getString());
        assertEquals("container.furnace", root.node("minecraft:smoker").getString());
        write(ConfigFiles.INTERACTIONS, batch + "  container.chest: [minecraft:barrel]\n");
        assertThrows(ConfigException.class, () -> files().load(ConfigFiles.INTERACTIONS, KnownKeys.ANY));
    }

    @Test void snapshotComparesValuesWithoutCredentialsOrChangesToDisk() throws Exception {
        var before = files();
        StorageConfig.load(before);
        BorderConfig.load(before);
        write("storage.yml", "database: {type: SQLITE, password: never-print-this}\n");
        String modified = "holding-tool: {enabled: false}\nmanual: {duration: 2m}\nstyles: {own: {color: '#FFAA66'}}\n";
        write("borders.yml", modified);
        var after = files();
        StorageConfig.load(after);
        var borders = BorderConfig.load(after);
        assertEquals(120, borders.manual().duration());
        assertFalse(borders.holdingTool().enabled());
        assertEquals("#FFAA66", borders.styles().get("own").color());
        var changes = before.snapshot().changes(after.snapshot(), true, false).toString();
        assertTrue(changes.contains("holding-tool.enabled"));
        assertTrue(changes.contains("重启"));
        assertFalse(changes.contains("never-print-this"));
        assertFalse(after.snapshot().explain("database.password", null, "").toString().contains("never-print-this"));
        assertEquals(modified, text("borders.yml"));
        write("storage.yml", "database: {type: SQLITE, password: never-print-this, password-env: YD_INVALID}\n");
        assertFalse(assertThrows(ConfigException.class, () -> StorageConfig.load(files())).getMessage().contains("never-print-this"));
    }

    @Test void protectionReloadIsAtomicAndPreviewExplainsRisksAndDefaults() throws Exception {
        var active = files();
        var settings = AdvancedConfig.load(active);
        var next = files();
        write(ConfigFiles.PROTECTION, "protection:\n  modules: {interaction: false}\n");
        var disabled = AdvancedConfig.load(next);
        assertEquals(java.util.Set.of("interaction"), disabled.protection().disabledModules());
        assertTrue(settings.protection().disabledModules().isEmpty());
        assertThrows(ConfigException.class, () -> settings.requireSameModules(disabled));
        var changes = active.snapshot().changes(next.snapshot(), false, false).toString();
        assertTrue(changes.contains("可能放宽保护"));
        assertTrue(changes.contains("整次热重载将被拒绝"));
        assertTrue(next.snapshot().explain("protection.modules.building", null, "").toString().contains("内置默认"));
        write(ConfigFiles.PROTECTION, "protection: {observe-only: true}\n");
        settings.requireSameModules(AdvancedConfig.load(files()));
    }

    @Test void legacyLayoutsAreRejectedBeforeAnyDefaultsAreWritten() throws Exception {
        write("advanced/settings.yml", "protection: {observe-only: true}\n");
        assertThrows(ConfigException.class, () -> files().addNewOptions());
        assertFalse(Files.exists(directory.resolve("storage.yml")));
    }

    @Test void restrictedMapFieldsAndExactDurationUnits() throws Exception {
        var world = java.util.UUID.randomUUID();
        write("maps.yml", "privacy:\n  worlds:\n    " + world + ": {owner: false}\n  frozen: {owner: true, market: false}\n");
        var privacy = MapConfig.load(files()).privacy();
        assertFalse(privacy.allows(world, true, "owner"));
        assertFalse(privacy.allows(world, true, "market"));
        assertTrue(privacy.allows(world, false, "market"));
        var time = ConfigFiles.parse("time.yml", "value: 1.5h").node("value");
        assertEquals(90, Durations.read("time.yml", time, 60000, 1, 90));
        time.raw("61s");
        assertThrows(ConfigException.class, () -> Durations.read("time.yml", time, 60000, 1, 90));
        write("economy.yml", "rent: {minimum-minutes: 61s}\n");
        assertThrows(ConfigException.class, () -> EconomyConfig.load(files(), tiers(files())));
    }

    @Test void cheapestEligibleCampaignWinsWithoutMakingOfflineFeesFree() throws Exception {
        var files = files();
        var tier = tiers(files).getFirst();
        write("economy.yml", """
                promotion: {enabled: true, multiplier: 0.8}
                promotions:
                  starter: {enabled: true, multiplier: 0.5, worlds: [mine], profiles: [default], max-owned-domains: 1}
                  other: {enabled: true, multiplier: 0.3, worlds: [missing]}
                """);
        var config = EconomyConfig.load(files, List.of(tier));
        assertTrue(config.denyUnpaid() && config.denyUnpaidTeleport());
        var world = java.util.UUID.randomUUID();
        var base = WorldConfig.sources(files).get("").load(files, Fixtures.flags(), null);
        var active = config.policies(main(files), RoleDefaults.BUILTIN.newcomer(), base, Map.of(), Map.of("mine", world)::get, _ -> tier);
        var owner = java.util.UUID.randomUUID();
        assertEquals(new BigDecimal("0.5"), active.campaigns().select(owner, world, 1, java.time.Instant.EPOCH).rate());
        assertEquals(new BigDecimal("0.8"), active.campaigns().select(owner, world, 2, java.time.Instant.EPOCH).rate());
    }

    @Test void brokenMapConfigDisablesPublishingWithoutReplacingTheFile() throws Exception {
        String invalid = "interval-ms: 0\n";
        write("maps.yml", invalid);
        ConfigFiles startup = files();
        var problem = assertThrows(ConfigException.class, () -> MapConfig.load(startup));
        assertTrue(startup.fallBack(problem));
        assertFalse(MapConfig.load(startup).enabled());
        startup.saveCopy();
        assertEquals(invalid, Files.readString(directory.resolve("maps.yml")));
        assertThrows(ConfigException.class, () -> MapConfig.load(files()));
        write("maps.yml", "enabled: true\n");
        assertTrue(MapConfig.load(files()).enabled());
    }

    @Test void misspelledOrAmbiguousPrivacyOptionsNeverFallBackToPublishing() throws Exception {
        for (String invalid : List.of("", "privacy: {mdoe: PRIVATE}", "privcy: {mode: PRIVATE}",
                "privacy: {mode: SECRET}", "privacy:\n  mode: PRIVATE\n  mode: PUBLIC", "display: {owenr: false}")) {
            write("maps.yml", invalid + "\n");
            var startup = files();
            var problem = assertThrows(ConfigException.class, () -> MapConfig.load(startup), invalid);
            assertTrue(startup.fallBack(problem));
            assertFalse(MapConfig.load(startup).enabled());
        }
        write("maps.yml", "privacy: {mode: PRIVATE}\n");
        assertEquals(MapConfig.Visibility.PRIVATE, MapConfig.load(files()).privacy().mode());
    }

    @Test void protectionSwitchesMustBeExplicitBooleansAndKnownModules() throws Exception {
        for (String invalid : List.of("modules: {buidling: false}", "modules: {interaction: 0}", "observe-only: 'true'")) {
            write(ConfigFiles.PROTECTION, "protection:\n  " + invalid + "\n");
            assertThrows(ConfigException.class, () -> AdvancedConfig.load(files()), invalid);
        }
    }

    private void write(String name, String text) throws IOException {
        Path file = directory.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private String text(String name) throws IOException {
        return Files.readString(directory.resolve(name));
    }

    private static MainConfig main(ConfigFiles files) throws ConfigException {
        return ConfigFiles.map("config.yml", files.load("config.yml"), MainConfig.class);
    }

    private static AdvancedConfig advanced(ConfigFiles files) throws ConfigException {
        return AdvancedConfig.load(files);
    }

    @Test
    void regionConnectivityDefaultsToNearbyWithoutOverwritingConfiguredModes() throws Exception {
        var defaults = advanced(files()).safety();
        assertEquals(RegionPolicy.Connectivity.NEARBY, defaults.connectivity());
        assertEquals(16, defaults.maxGap());
        write(ConfigFiles.ADVANCED, "safety:\n  max-gap: 5\n");
        files().addNewOptions();
        var upgraded = advanced(files()).safety();
        assertEquals(RegionPolicy.Connectivity.NEARBY, upgraded.connectivity());
        assertEquals(5, upgraded.maxGap());
        for (var mode : List.of(RegionPolicy.Connectivity.CONNECTED, RegionPolicy.Connectivity.UNRESTRICTED)) {
            write(ConfigFiles.ADVANCED, "safety:\n  connectivity: " + mode + "\n");
            files().addNewOptions();
            assertEquals(mode, advanced(files()).safety().connectivity());
        }
    }

    @Test
    void startupLoggingDefaultsAreMergedWithoutOverwritingOptOuts() throws Exception {
        String path = "advanced/system.yml";
        var defaults = new AdvancedConfig.LoggingSection(StartupBanner.Mode.STANDARD, true, true);
        assertEquals(defaults, advanced(files()).logging());
        write(path, "schema-version: 1\nsafety:\n  max-gap: 12\n");
        assertEquals(defaults, advanced(files()).logging());
        files().addNewOptions();
        assertTrue(text(path).contains("startup: STANDARD"));
        assertEquals(12, advanced(files()).safety().maxGap());
        write(path, "logging:\n  startup: MINIMAL\n  ascii: false\n  colors: false\n");
        files().addNewOptions();
        assertEquals(new AdvancedConfig.LoggingSection(StartupBanner.Mode.MINIMAL, false, false), advanced(files()).logging());
        write(path, "logging:\n  startup: UNKNOWN\n");
        assertThrows(ConfigException.class, () -> advanced(files()));
    }

    @Test
    void placeholderDefaultsUpgradeWithoutReplacingCustomOutput() throws Exception {
        write("config.yml", "schema-version: 1\nplaceholders:\n  wilderness: Wild\n  allowed: 'YES'\n");
        files().addNewOptions();
        var values = main(files()).placeholders();
        assertEquals("Wild", values.wilderness());
        assertEquals("YES", values.allowed());
        assertEquals("", values.denied());
        assertEquals("∞", values.unlimited());
        assertEquals("yyyy-MM-dd HH:mm", values.dateFormat());
        assertTrue(text("config.yml").contains("date-format:"));
        values.formatter();
        write("config.yml", "placeholders:\n  date-format: 'invalid #'\n");
        assertEquals("placeholders.date-format", assertThrows(ConfigException.class, () -> main(files()).placeholders().formatter()).path());
        write("config.yml", "placeholders: false\n");
        assertThrows(ConfigException.class, () -> main(files()));
        write("config.yml", "placeholders:\n  none: a\n  none: b\n");
        assertThrows(ConfigException.class, () -> main(files()));
    }

    @Test
    void bstatsDefaultsOnAndPreservesExplicitOptOutAcrossUpgrades() throws Exception {
        assertTrue(main(files()).bstats().enabled());
        write("config.yml", "schema-version: 1\nupdates:\n  enabled: false # keep\n");
        assertTrue(main(files()).bstats().enabled());
        files().addNewOptions();
        assertTrue(text("config.yml").contains("plugins/bStats/config.yml"));
        assertTrue(text("config.yml").contains("enabled: false # keep"));
        assertTrue(main(files()).bstats().enabled());
        assertFalse(main(files()).updates().enabled());
        write("config.yml", "bstats:\n  enabled: false # keep\n");
        write("updates.yml", "enabled: true\n");
        files().addNewOptions();
        assertFalse(main(files()).bstats().enabled());
        assertTrue(text("config.yml").contains("enabled: false # keep"));
        assertTrue(main(files()).updates().enabled());
        assertTrue(files().addNewOptions().isEmpty());
    }

    @Test
    void invalidOrDuplicateBstatsSettingsDisableReportingOnFallback() throws Exception {
        write("config.yml", "bstats:\n  enabled: true\n");
        var valid = files();
        assertTrue(main(valid).bstats().enabled());
        valid.saveCopy();
        for (String setting : List.of("bstats: true", "bstats:\n  enabled: 'true'", "bstats:\n  enabled: 1",
                "bstats:\n  enabled: false\n  enabled: true", "bstats: {enabled: false}\nbstats: {enabled: true}")) {
            write("config.yml", setting + "\n");
            var startup = files();
            var problem = assertThrows(ConfigException.class, () -> main(startup), setting);
            assertTrue(startup.fallBack(problem));
            assertFalse(main(startup).bstats().enabled());
        }
    }

    @Test
    void automaticUpdatesDefaultOnWithoutOverridingLegacyOptOuts() throws Exception {
        var defaults = main(files()).updates();
        assertTrue(defaults.enabled());
        assertEquals(UpdatePolicy.Channel.AUTO, defaults.channel());
        assertEquals(10, defaults.startupDelaySeconds());
        assertEquals(6, defaults.intervalHours());
        assertEquals(60, defaults.joinRefreshMinutes());
        assertEquals(12, defaults.remindHours());
        write("config.yml", "updates:\n  startup-delay-seconds: 30\n  interval-hours: 24\n  notify-admins: false\n");
        files().addNewOptions();
        assertEquals(new UpdatePolicy(true, UpdatePolicy.Channel.AUTO, 30, 24, false, 60, 12, List.of()), main(files()).updates());
        assertFalse(Files.exists(directory.resolve("updates.yml")));
        for (String config : List.of("language: en_US\n", "updates:\n  interval-hours: 12\n")) {
            write("config.yml", config);
            assertTrue(main(files()).updates().enabled());
            files().addNewOptions();
            assertTrue(main(files()).updates().enabled());
        }
        write("config.yml", "language: en_US\n");
        write("updates.yml", "enabled: false\n");
        files().addNewOptions();
        assertFalse(main(files()).updates().enabled());
    }

    @Test
    void updatesArePartOfMainAndOldSettingsMigrateOnceWithABackup() throws Exception {
        write("config.yml", "schema-version: 1\nlanguage: en_US # keep\n");
        String old = "schema-version: 1\nenabled: true\nchannel: RC\ninterval-hours: 12\nnotify-admins: false\nignore: [v1.0.0-rc.1]\n";
        write("updates.yml", old);
        files().addNewOptions();
        assertEquals(new UpdatePolicy(true, UpdatePolicy.Channel.RC, 10, 12, false, 60, 12, List.of("1.0.0-rc.1")), main(files()).updates());
        assertTrue(main(files()).bstats().enabled());
        assertTrue(text("config.yml").contains("language: en_US # keep"));
        assertTrue(text("config.yml").contains("# AUTO"));
        assertFalse(Files.exists(directory.resolve("updates.yml")));
        try (var entries = Files.list(directory.resolve("backups"))) {
            assertEquals(old, Files.readString(entries.filter(path -> path.toString().endsWith(".yml.bak")).findFirst().orElseThrow()));
        }
        assertTrue(files().addNewOptions().isEmpty());
        write("updates.yml", "enabled: false\n");
        files().addNewOptions();
        assertTrue(main(files()).updates().enabled());
    }

    @Test
    void updateMigrationPreservesLegacyStableDefaultAndDoesNotConsumeBrokenFiles() throws Exception {
        write("updates.yml", "enabled: true\ninterval-hours: 0\n");
        assertThrows(ConfigException.class, () -> files().addNewOptions());
        assertTrue(Files.exists(directory.resolve("updates.yml")));
        assertFalse(Files.exists(directory.resolve("config.yml")));
        write("updates.yml", "enabled: true\n");
        files().addNewOptions();
        assertTrue(main(files()).updates().enabled());
        assertEquals(UpdatePolicy.Channel.STABLE, main(files()).updates().channel());
        assertFalse(Files.exists(directory.resolve("updates.yml")));
    }

    @Test
    void ignoreCanAddOnlyTheMissingListToAShortMainConfig() throws Exception {
        write("config.yml", "language: en_US # keep\nupdates:\n  interval-hours: 5\n");
        var policy = main(files()).updates();
        var changed = policy.withIgnore(List.of("1.1.0"));
        UpdateConfig.saveIgnore(files(), policy, changed);
        assertEquals(changed, main(files()).updates());
        assertTrue(text("config.yml").contains("language: en_US # keep"));
        assertFalse(text("config.yml").contains("claim:"));
    }

    @Test
    void ignoreEditsPreserveOtherFieldsCommentsAndWindowsNewlines() throws Exception {
        String original = "# 🎯\r\nupdates:\r\n  ignore:\r\n    - v1.0.0-beta.2\r\n  channel: AUTO # keep\r\nlanguage: en_US\r\n";
        write("config.yml", original);
        var policy = main(files()).updates();
        var changed = policy.withIgnore(List.of("1.0.0-beta.3"));
        UpdateConfig.saveIgnore(files(), policy, changed);
        assertEquals(changed, main(files()).updates());
        assertTrue(text("config.yml").endsWith("  channel: AUTO # keep\r\nlanguage: en_US\r\n"));
        assertTrue(text("config.yml").startsWith("# 🎯\r\n"));
    }

    @Test
    void rejectsInvalidUpdateSettingsBeforeEnablingNetworking() throws Exception {
        for (String setting : List.of("channel: DEV", "interval-hours: 0", "startup-delay-seconds: 3601", "ignore: bad", "ignore: [nope]",
                "enabled: invalid", "notify-admins: []", "enabled: true\n  enabled: false")) {
            write("config.yml", "updates:\n  " + setting + "\n");
            assertThrows(ConfigException.class, () -> main(files()).updates().validate("config.yml", "updates."), setting);
        }
    }

    @Test
    void quickSelectionOffsetsCanBeConfiguredIndependently() throws Exception {
        var defaults = main(files()).claim();
        assertEquals(8, defaults.around().below());
        assertEquals(24, defaults.around().above());
        write("config.yml", "claim:\n  around:\n    below: 0\n    above: 12\n");
        var custom = main(files()).claim();
        assertEquals(0, custom.around().below());
        assertEquals(12, custom.around().above());
        assertEquals(defaults.tool().range(), custom.tool().range());
    }

    @Test
    void terrainOutlineRespectsDefaultsPlayerOverridesAndSceneLimits() throws Exception {
        write("borders.yml", "profile: LOW\n");
        assertEquals(BorderConfig.TerrainOutline.DEFAULT, BorderConfig.load(files()).terrainOutline());
        write("borders.yml", """
                terrain-outline:
                  default-enabled: false
                  show-when:
                    manual: false
                """);
        var outline = BorderConfig.load(files()).terrainOutline();
        assertFalse(outline.enabled(Preferences.Terrain.AUTO));
        assertTrue(outline.enabled(Preferences.Terrain.ON, BorderConfig.Scene.HOLDING_TOOL));
        assertTrue(outline.enabled(Preferences.Terrain.ON, BorderConfig.Scene.EDITING));
        assertFalse(outline.enabled(Preferences.Terrain.ON, BorderConfig.Scene.MANUAL));
        assertFalse(outline.enabled(Preferences.Terrain.OFF));
        for (boolean enabled : java.util.List.of(true, false)) {
            write("borders.yml", "terrain-outline:\n  default-enabled: " + enabled + "\n  allow-player-override: false\n");
            var locked = BorderConfig.load(files()).terrainOutline();
            for (var preference : Preferences.Terrain.values()) {
                assertEquals(enabled, locked.enabled(preference));
            }
        }
    }

    @Test
    void borderProfilesPreserveSwitchesAndBudgetWhileReplacingOnlyMotion() throws Exception {
        BorderConfig defaults = BorderConfig.load(files());
        assertEquals(BorderConfig.Profile.BALANCED, defaults.profile());
        assertEquals(330, defaults.network().perPlayer().particlesPerSecond());
        assertEquals(96, defaults.network().perPlayer().particlesPerRefresh());
        assertFalse(defaults.network().global().enabled());
        assertEquals(30, defaults.manual().duration());
        write("borders.yml", "profile: QUALITY\nparticles:\n  enabled: false\nautomatic:\n  duration: 0\nmanual:\n  show-names: false\n");
        BorderConfig quality = BorderConfig.load(files());
        assertEquals(0, quality.automatic().duration());
        assertEquals(0xC084FC, quality.regionDivider().rgb());
        assertTrue(quality.regionDivider().showWhen().holdingTool());
        assertFalse(quality.regionDivider().showWhen().automatic());
        assertFalse(quality.regionDivider().showOthers());
        assertFalse(quality.manual().showNames());
        assertFalse(quality.particles().enabled());
        assertEquals(2.7, quality.particles().near().travelDistance());
        write("borders.yml", "profile: LOW\n");
        assertEquals(16, BorderConfig.load(files()).particles().near().distance());
        write("borders.yml", "profile: CUSTOM\nparticles:\n  speed: 2.5\n");
        assertEquals(2.5, BorderConfig.load(files()).particles().speed());
    }

    @Test
    void unsafeBorderMotionAndBudgetsAreRejected() throws Exception {
        for (String invalid : List.of("particles:\n  speed: .NaN", "particles:\n  speed: 0", "particles:\n  near:\n    spacing: 0",
                "particles:\n  far:\n    spacing: 1.7", "particles:\n  far:\n    travel-distance: 1.0",
                "network:\n  per-player:\n    particles-per-second: 0", "fallback:\n  particles:\n    max-points: 0",
                "region-divider:\n  width: .NaN", "region-divider:\n  width: 0", "region-divider:\n  color: green")) {
            write("borders.yml", "profile: CUSTOM\n" + invalid + "\n");
            assertThrows(ConfigException.class, () -> BorderConfig.load(files()), invalid);
        }
    }

    private static List<Tier> tiers(ConfigFiles files) throws ConfigException {
        return Limits.load(files, WorldConfig.sources(files));
    }

    @Test
    void diagnosticsFollowFileChangesAndReloadedLineNumbers() throws Exception {
        ConfigFiles config = files();
        write("first.yml", "limit: 5\n");
        write("second.yml", "# comment\nlimit: 6\n");
        config.read("first.yml", KnownKeys.of("limit"));
        config.read("second.yml", KnownKeys.of("limit"));
        config.warn("second.yml", "limit", "second");
        config.warn("first.yml", "limit", "first");
        write("first.yml", "# changed\n# again\nlimit: 4\n");
        config.read("first.yml", KnownKeys.of("limit"));
        config.warn("first.yml", "limit", "updated");
        assertEquals(List.of("second.yml 第 2 行：second", "first.yml 第 1 行：first", "first.yml 第 3 行：updated"), config.warnings());
    }

    @Test
    void defaultsAreWrittenOnceAndFillInMissingKeys() throws Exception {
        MainConfig defaults = main(files());
        var storage = StorageConfig.load(files());
        assertEquals(Dialect.SQLITE, storage.database().type());
        assertEquals(4, storage.database().poolSize());
        assertEquals(1, storage.database().connection(directory).poolSize());
        assertFalse(storage.network().enabled());
        assertFalse(Files.exists(directory.resolve("network.yml")));
        assertFalse(text("config.yml").contains("database:"));
        var protection = advanced(files()).protection();
        assertEquals(13, protection.modules().size());
        assertTrue(protection.modules().get("projectile"));
        assertEquals("MUTUAL", protection.pvpMode().name());
        assertTrue(protection.harvestMatureOnly());
        assertTrue(text("config.yml").contains("#"), "默认文件带注释");

        write("config.yml", "claim:\n  mode: FLAT\n");
        MainConfig partial = main(files());
        assertEquals(ClaimMode.FLAT, partial.claim().mode());
        assertEquals(defaults.claim().tool(), partial.claim().tool());
        assertEquals("claim:\n  mode: FLAT\n", text("config.yml"), "加载时不改动服主的文件");
    }

    /// 写成空的也算写了；只写了名称、后面什么都没有时用默认值。
    @Test
    void emptyValuesReplaceTheDefaults() throws Exception {
        write("ui/chest/theme.yml", "sounds: { open: '', back: , click: [] }\nlore:\n");
        ConfigurationNode theme = files().load("ui/chest/theme.yml");
        ConfigurationNode defaults = files().loadBundled("ui/chest/theme.yml");
        assertEquals("", theme.node("sounds", "open").getString());
        assertTrue(theme.node("sounds", "click").isList());
        assertEquals(defaults.node("sounds", "back").getString(), theme.node("sounds", "back").getString());
        assertEquals(defaults.node("sounds", "page").getString(), theme.node("sounds", "page").getString());
        assertEquals(defaults.node("lore").raw(), theme.node("lore").raw());

        write("ui/chest/theme.yml", "");
        assertEquals(defaults.raw(), files().load("ui/chest/theme.yml").raw());
    }

    @Test
    void errorsSayWhereAndWhatIsAllowed() throws IOException {
        assertProblem("claim:\n  mode: ROUND\n", "config.yml 第 2 行 → claim.mode", "CUBOID、FLAT");
        assertProblem("inactive:\n  enabled: ture\n", "config.yml 第 2 行 → inactive.enabled", "true 或 false");
        assertProblem("inactive: { days: far }\n", "config.yml 第 1 行 → inactive.days", "整数");
        assertProblem("language: zh_CN\nclaim: [\n", "config.yml 第 ", "格式不对");
        assertProblem("schema-version: 99\n", "config.yml 第 1 行 → schema-version", "请升级插件");
        Files.write(directory.resolve("config.yml"), "# 中文\n".getBytes(Charset.forName("GBK")));
        assertTrue(assertThrows(ConfigException.class, () -> main(files())).getMessage().contains("UTF-8"));
    }

    private void assertProblem(String text, String where, String reason) throws IOException {
        write("config.yml", text);
        ConfigFiles files = files();
        String message = files.locate(assertThrows(ConfigException.class, () -> main(files))).getMessage();
        assertTrue(message.startsWith(where) && message.contains(reason), message);
    }

    /// 写错名字的选项原来会被悄悄忽略。
    @Test
    void unknownOptionsAreReportedWithAHint() throws Exception {
        write("config.yml", """
                claim:
                  mod: FLAT
                  style: TITLE
                  days: 5
                language: zh_CN
                langauge: en_US
                claim-mode: FLAT
                """);
        ConfigFiles files = files();
        assertEquals("zh_CN", main(files).language());
        assertEquals(5, files.warnings().size(), files.warnings()::toString);
        assertWarning(files, "config.yml 第 2 行", "claim.mod ", "想写 mode");
        assertWarning(files, "config.yml 第 3 行", "claim.style ", "写在 greetings 下面");
        assertWarning(files, "config.yml 第 4 行", "claim.days ", "写在 inactive 下面");
        assertWarning(files, "config.yml 第 6 行", "langauge ", "想写 language");
        assertWarning(files, "config.yml 第 7 行", "claim-mode ", "已经忽略");

        write("limitations/default.yml", "domains:\n  maax: 3\n");
        write("limitations/vip.yml", "permission: a.b\ndomains:\n  max: 9\n  max: 8\nprioritty: 3\n");
        write("worlds/world_nether.yml", "limits:\n  max-total-area: 5\n  max-domains: 1\n");
        ConfigFiles limits = files();
        assertEquals(8, tiers(limits).getFirst().limits("world").maxDomains());
        assertEquals(4, limits.warnings().size(), limits.warnings()::toString);
        assertWarning(limits, "limitations/default.yml 第 2 行", "domains.maax ", "想写 max");
        assertWarning(limits, "limitations/vip.yml 第 4 行", "domains.max 写了两次");
        assertWarning(limits, "limitations/vip.yml 第 5 行", "prioritty ", "想写 priority");
        assertWarning(limits, "worlds/world_nether.yml 第 2 行", "limits.max-total-area ");
    }

    private static void assertWarning(ConfigFiles files, String... parts) {
        assertTrue(files.warnings().stream().anyMatch(warning -> List.of(parts).stream().allMatch(warning::contains)),
                () -> List.of(parts) + " 不在 " + files.warnings());
    }

    @Test
    void bundledFilesHaveNoProblems() throws Exception {
        ConfigFiles files = files();
        main(files);
        advanced(files);
        EconomyConfig.load(files, tiers(files));
        StorageConfig.load(files);
        PermissionsConfig.resolve(files, Fixtures::builtinFlags);
        assertEquals(List.of(), files.warnings());
        assertEquals(List.of(), files().addNewOptions());
    }

    /// 启动时写坏的文件换成上次能用的。
    @Test
    void theLastWorkingCopyStepsIn() throws Exception {
        write("config.yml", "claim:\n  mode: FLAT\n");
        write("limitations/default.yml", "domains:\n  max: 7\n");
        ConfigFiles good = files();
        main(good);
        tiers(good);
        good.saveCopy();

        write("limitations/default.yml", "domains:\n  max: many\n");
        ConfigFiles broken = files();
        ConfigException problem = assertThrows(ConfigException.class, () -> tiers(broken));
        assertTrue(broken.fallBack(problem));
        assertEquals(7, tiers(broken).getFirst().limits("world").maxDomains());
        assertFalse(broken.fallBack(problem), "副本也有错时不能一直重试");
        broken.saveCopy();
        assertEquals("domains:\n  max: many\n", text("limitations/default.yml"), "不改动服主的文件");
        assertTrue(text("cache/config/limitations/default.yml").contains("7"), "写坏的不能存成副本");
    }

    /// 连错数据库比停下来更危险。
    @Test
    void storageIsNeverCachedOrReplacedByTheMainConfigFallback() throws Exception {
        write("config.yml", "claim:\n  mode: FLAT\n");
        ConfigFiles good = files();
        main(good);
        StorageConfig.load(good);
        good.saveCopy();
        assertFalse(Files.exists(directory.resolve("cache/config/storage.yml")));
        write("config.yml", "claim: [\n");
        write("storage.yml", "database:\n  type: MYSQL\n  host: db\n");
        ConfigFiles changed = files();
        assertTrue(changed.fallBack(assertThrows(ConfigException.class, () -> main(changed))));
        assertEquals(ClaimMode.FLAT, main(changed).claim().mode());
        assertEquals("db", StorageConfig.load(changed).database().host());
        write("cache/config/storage.yml", "database: { type: SQLITE }\n");
        for (String invalid : List.of("", "database: [", "database: { host: db }", "database: { type: ORACLE }",
                "database: { type: MYSQL, pool-size: 0 }", "database: { type: MYSQL, port: 65536 }",
                "database: { type: MYSQL }\nenabled: true\n", "database: { type: MYSQL }\nnetwork: invalid\n",
                "database:\n  type: MYSQL\n  type: SQLITE\n", "database: { type: SQLITE }\nnetwork: { enabled: true }")) {
            write("storage.yml", invalid);
            ConfigFiles broken = files();
            var problem = assertThrows(ConfigException.class, () -> StorageConfig.load(broken), invalid);
            assertEquals("storage.yml", problem.file());
            assertFalse(broken.fallBack(problem));
        }
    }

    @Test
    void invalidStorageNeverPrintsCredentialsOrGetsAReplacementDatabaseType() throws Exception {
        for (String invalid : List.of("database:\n  password: 'secret-value\n", "database:\n  password: secret-value\n",
                "database: { type: MYSQL }\nsecret: secret-value\n")) {
            write("storage.yml", invalid);
            var error = assertThrows(ConfigException.class, () -> files().upgrade(true));
            assertFalse(error.getMessage().contains("secret-value"));
            assertEquals(List.of(), files().addNewOptions());
            assertEquals(invalid, text("storage.yml"));
        }
    }

    @Test
    void refusesLegacySectionsEvenWithAWorkingCopy() throws Exception {
        for (String file : List.of("config.yml", "advanced/system.yml")) {
            write("cache/config/" + file, "schema-version: 1\n");
            write(file, "database: { type: MYSQL }\n");
            ConfigFiles config = files();
            var problem = assertThrows(ConfigException.class, () -> config.load(file));
            assertTrue(problem.getMessage().contains("storage.yml"));
            assertFalse(config.fallBack(problem));
        }
    }

    @Test
    void connectionsAreRestartOnlyAndSecretsStayOutOfMessages() throws Exception {
        String source = """
                database:
                  type: POSTGRESQL
                  port: 5432
                  pool-size: 8
                  password: db-private
                network:
                  enabled: true
                  server-id: lobby
                  secret: unique-network-key
                  transport: REDIS
                  redis:
                    password: redis-private
                """;
        write("storage.yml", source);
        var storage = StorageConfig.load(files());
        assertTrue(storage.network().enabled());
        assertEquals(8, storage.database().connection(directory).poolSize());
        assertEquals("redis-private", storage.network().redis().password());
        storage.requireUnchanged(StorageConfig.load(files()));
        for (String field : List.of("db-private", "unique-network-key", "redis-private", "lobby", "pool-size: 8")) {
            write("storage.yml", source.replace(field, field + (field.startsWith("pool-size") ? "0" : "-changed")));
            var changed = StorageConfig.load(files());
            String problem = assertThrows(ConfigException.class, () -> storage.requireUnchanged(changed)).getMessage();
            assertTrue(problem.contains("重启"));
            for (String secret : List.of("db-private", "unique-network-key", "redis-private")) {
                assertFalse((storage.toString() + problem).contains(secret));
            }
        }
    }

    @Test
    void upgradesCanBePreviewedAndRestoredWithoutSwitchingDatabaseOrNetwork() throws Exception {
        main(files());
        String original = text("config.yml").replace("schema-version: 1", "");
        write("config.yml", original);
        var plan = files().upgrade(true);
        assertTrue(plan.summary().getFirst().contains("schema-version"));
        Path isolated = Files.createTempDirectory(directory, "preview-");
        plan.overlay(isolated);
        assertEquals(1, new ConfigFiles(isolated, getClass().getClassLoader()).load("config.yml").node("schema-version").getInt());
        assertEquals(original, text("config.yml"));
        plan.apply();
        assertEquals(Files.readString(isolated.resolve("config.yml")), text("config.yml"));
        String backup;
        try (var backups = Files.list(directory.resolve("backups"))) {
            backup = backups.findFirst().orElseThrow().getFileName().toString();
        }
        assertThrows(IOException.class, () -> files().restore("../config.yml"));
        files().restore(backup).apply();
        assertEquals(original, text("config.yml"));
        String originalStorage = "database: { type: SQLITE }\nnetwork: { server-id: current }\n";
        write("storage.yml", originalStorage);
        String stored = "backups/" + backup + "/storage.yml";
        write(stored, originalStorage.replace("current", "old"));
        assertThrows(IOException.class, () -> files().restore(backup));
        write(stored, originalStorage.replace("SQLITE", "MYSQL"));
        assertThrows(IOException.class, () -> files().restore(backup));
        assertEquals(originalStorage, text("storage.yml"));
        write(".config-upgrade-pending", backup);
        assertThrows(ConfigException.class, () -> main(files()));
    }

    @Test
    void fillsMissingOptionsWithoutChangingVersionsCommentsOrConcurrentEdits() throws Exception {
        String source = "schema-version: 1 # keep\r\nclaim:\r\n  mode: FLAT # keep\r\n  tool: GOLDEN_HOE\r\n";
        write("config.yml", source);
        var plan = files().upgrade(true);
        assertEquals(source, text("config.yml"));
        assertTrue(plan.summary().getFirst().contains("greetings"));
        write("config.yml", source + "# newer\r\n");
        assertThrows(java.io.IOException.class, plan::apply);
        assertTrue(text("config.yml").contains("# newer"));
        files().upgrade(true).apply();
        assertTrue(text("config.yml").contains("schema-version: 1 # keep"));
        assertTrue(text("config.yml").contains("mode: FLAT # keep"));
        assertTrue(text("config.yml").contains("tool: GOLDEN_HOE"));
        assertEquals(List.of(), files().upgrade(true).summary());
    }

    @Test
    void upgradeRefusesAmbiguousAndFutureConfigurationsWithoutWritingThem() throws Exception {
        for (String source : List.of("claim:\n  flat: true\n  mode: CUBOID\n", "claim:\n  wand: STICK\n",
                "claim:\n  flat: false\n", "schema-version: 2\n", "schema-version: 0\n", "schema-version: bad\n",
                "schema-version: 1\nschema-version: 2\n", "claim: &loop\n  wand: *loop\n", "# empty\n", "[invalid]\n")) {
            write("config.yml", source);
            assertThrows(ConfigException.class, () -> files().upgrade(true));
            assertThrows(ConfigException.class, () -> main(files()));
            assertEquals(List.of(), files().addNewOptions());
            assertEquals(source, text("config.yml"));
        }
    }

    @Test
    void newOptionsAreAddedAfterABackup() throws Exception {
        String own = "database:\n  type: MYSQL\n  password: secret\n";
        write("storage.yml", own);
        write("limitations/default.yml", "default: [\n");
        List<String> changes = files().addNewOptions();
        assertEquals(1, changes.size(), changes::toString);
        assertTrue(changes.getFirst().startsWith("storage.yml：") && changes.getFirst().contains("database.host")
                && changes.getFirst().contains("network"), changes.getFirst());
        assertFalse(changes.getFirst().contains("password=secret"));
        assertEquals("secret", StorageConfig.load(files()).database().password());
        assertTrue(text("storage.yml").startsWith("schema-version: 1\n"));
        assertEquals("default: [\n", text("limitations/default.yml"), "写坏的文件留给服主改");
        try (var backups = Files.walk(directory.resolve("backups"))) {
            Path backup = backups.filter(Files::isRegularFile).findFirst().orElseThrow();
            assertEquals("storage.yml", backup.getFileName().toString());
            assertEquals(own, Files.readString(backup));
        }
        assertEquals(List.of(), files().addNewOptions(), "第二次没有要加的");
    }

    /// 世界里写的 > 这一组的 > 所有人的；世界里单独给一组写的最优先。
    @Test
    void worldLimitsApplyOnTopOfTheGroups() throws Exception {
        write("limitations/default.yml", "domains:\n  max: 5\nsize:\n  x:\n    min: 4\n    max: 100\n");
        write("limitations/vip.yml", """
                permission: my.vip
                priority: 10
                domains:
                  max: 20
                size:
                  x:
                    max: 500
                """);
        write("limitations/staff.yml", "permission: my.staff\npriority: 20\n");
        write("worlds/world_nether.yml", """
                limits:
                  max-domains: 2
                  size:
                    x:
                      max: 64
                profiles:
                  vip:
                    max-domains: 4
                """);
        write("worlds/world_empty.yml", "");
        ConfigFiles files = files();
        List<Tier> tiers = tiers(files);
        assertEquals(List.of("staff", "vip", "default"), tiers.stream().map(Tier::name).toList());
        assertEquals(List.of(), files.warnings());
        LimitProfile everyone = tiers.getLast().limits("world_nether");
        assertEquals(5, everyone.maxDomains(), "总数的上限不变");
        assertEquals(2, everyone.maxDomainsInWorld());
        assertEquals(64, everyone.sizeX().max());
        assertEquals(Integer.MAX_VALUE, everyone.sizeY().max(), "没有写的和其他世界一样");
        Tier vip = tiers.get(1);
        assertEquals(500, vip.limits("world").sizeX().max());
        assertEquals(Integer.MAX_VALUE, vip.limits("world").maxDomainsInWorld());
        assertEquals(20, vip.limits("world_nether").maxDomains());
        assertEquals(4, vip.limits("world_nether").maxDomainsInWorld());
        assertEquals(64, vip.limits("world_nether").sizeX().max());
        assertEquals(vip.limits("world"), vip.limits("world_empty"));

        write("worlds/world_nether.yml", "limits:\n  size:\n    y:\n      min: 9\n      max: 4\n");
        ConfigFiles wrong = files();
        String message = wrong.locate(assertThrows(ConfigException.class, () -> tiers(wrong))).getMessage();
        assertTrue(message.startsWith("worlds/world_nether.yml 第 5 行 → limits.size.y.max"), message);
        write("worlds/world_nether.yml", "");
        write("limitations/vip.yml", "permission: ''\n");
        assertTrue(assertThrows(ConfigException.class, () -> tiers(files())).getMessage().contains("permission"));
    }

    @Test
    void profilesInheritValuesButNotTheirMatchingRules() throws Exception {
        write("limitations/vip.yml", "priority: 7\npermissions:\n  - group.vip\n  - my.vip\ndomains:\n  max: -1\n  max-total-area: -1\n");
        write("limitations/elite.yml", "extends: vip\nsize:\n  y-range:\n    min: -1\n    max: 123\n");
        write("worlds/pair.yml", "worlds:\n  - end\n  - end2\nlimits:\n  max-domains: 0\n");
        List<Tier> tiers = tiers(files());
        Tier elite = tiers.get(1);
        TierIndex index = new TierIndex(tiers);
        assertEquals(elite, index.named("elite"));
        assertEquals(tiers.getLast(), index.named(null));
        assertEquals(tiers.getLast(), index.named("deleted"));
        assertEquals(tiers.getFirst(), index.match(permission -> permission.equals("my.vip") || permission.endsWith("elite")));
        assertEquals(tiers.getLast(), index.match(_ -> false));
        assertEquals(List.of("default", "vip", "elite"), elite.ancestry());
        assertEquals(List.of("yiyundomain.limit.elite"), elite.permissions());
        assertEquals(0, elite.priority());
        assertEquals(0, elite.limits("end2").maxDomainsInWorld());
        assertEquals(Integer.MAX_VALUE, elite.base().maxDomains());
        assertEquals(Long.MAX_VALUE, elite.base().areaBudget());
        assertEquals(-1, elite.base().minY());
        assertEquals("limitations/vip.yml", elite.sources().get(":domains.max"));
        write("worlds/end.yml", "limits:\n  max-domains: 1\n");
        assertTrue(assertThrows(ConfigException.class, () -> tiers(files())).getMessage().contains("pair.yml"));
    }

    @Test
    void plusProfilesWorkWithPermissionsInheritanceAndOverrides() throws Exception {
        write("limitations/vip.yml", "domains: {max: 12}\n");
        write("limitations/vip+.yml", "extends: vip\npriority: 10\n");
        write("limitations/vip++.yml", "extends: VIP+\n");
        write("worlds/Realm.yml", "profiles: {VIP+: {max-domains: 3}}\n");
        write("economy.yml", "profiles: {vip+: {claim-multiplier: 0.8}}\n");
        var files = files();
        var tiers = tiers(files);
        var index = new TierIndex(tiers);
        var plus = index.named("VIP+");
        assertEquals("vip+", plus.name());
        assertEquals(plus, index.match(List.of("yiyundomain.limit.vip", "yiyundomain.limit.vip+")::contains));
        assertEquals(3, plus.limits("Realm").maxDomainsInWorld());
        var child = index.named("vip++");
        assertEquals(List.of("default", "vip", "vip+", "vip++"), child.ancestry());
        assertEquals(12, child.base().maxDomains());
        assertEquals(new BigDecimal("0.8"), EconomyConfig.load(files, tiers).resolver().profile(child).claimMultiplier());
    }

    @Test
    void profileReferencesIgnoreCaseWithoutChangingWorldNamesPermissionsOrSources() throws Exception {
        write("limitations/Vip.yml", "extends: DEFAULT\ndomains: {max: 12}\n");
        write("limitations/svip.yml", "extends: vIP\npermission: MyServer.SVIP\n");
        write("worlds/NetherZone.yml", "profiles: {SvIp: {max-domains: 3}}\n");
        write("economy.yml", """
                profiles:
                  DEFAULT:
                    upkeep-multiplier: 0.9
                  VIP: {claim-multiplier: 0.8}
                worlds: {NetherZone: {claim-price-per-block: 5}}
                """);
        var files = files();
        var tiers = tiers(files);
        var index = new TierIndex(tiers);
        assertTrue(index.contains("VIP"));
        assertFalse(index.contains("missing"));
        assertEquals("default", index.named("missing").name());
        assertEquals(List.of("yiyundomain.limit.vip"), index.named("ViP").permissions());
        var child = index.named("SVIP");
        assertEquals(List.of("default", "vip", "svip"), child.ancestry());
        assertEquals(List.of("MyServer.SVIP"), child.permissions());
        assertEquals(12, child.base().maxDomains());
        assertEquals("limitations/Vip.yml", child.sources().get(":domains.max"));
        assertEquals(3, child.limits("NetherZone").maxDomainsInWorld());
        assertEquals(Integer.MAX_VALUE, child.limits("netherzone").maxDomainsInWorld());
        var resolver = EconomyConfig.load(files, tiers).resolver();
        assertEquals(new BigDecimal("0.8"), resolver.profile(child).claimMultiplier());
        assertEquals(new BigDecimal("0.9"), resolver.profile(child).upkeepMultiplier());
        assertEquals("profiles.VIP.claim-multiplier", resolver.profile(child).sources().get("claim-multiplier"));
        assertTrue(resolver.worlds().containsKey("NetherZone"));
        assertEquals(List.of(), files.warnings());
        files.addNewOptions();
        assertFalse(text("economy.yml").contains("\n  default:"));
        assertEquals(List.of(), files().checkEconomy());
    }

    @Test
    void rejectsAmbiguousProfileFilesAndOverridesInsteadOfPickingOne() throws Exception {
        write("limitations/vip.yml", "priority: 1\n");
        write("worlds/Realm.yml", "profiles: {VIP: {max-domains: 2}, vip: {max-domains: 3}}\n");
        var groups = assertThrows(ConfigException.class, () -> tiers(files()));
        assertTrue(groups.getMessage().contains("profiles.VIP") && groups.getMessage().contains("profiles.vip"), groups::getMessage);
        write("worlds/Realm.yml", "profiles: {}\n");
        write("economy.yml", "profiles: {Vip: {claim-multiplier: 0.1}, VIP: {claim-multiplier: 0.2}}\n");
        var prices = assertThrows(ConfigException.class, () -> EconomyConfig.load(files(), tiers(files())));
        assertTrue(prices.getMessage().contains("profiles.Vip") && prices.getMessage().contains("profiles.VIP"), prices::getMessage);
        if (Files.notExists(directory.resolve("limitations/VIP.yml"))) {
            write("limitations/VIP.yml", "priority: 2\n");
            var duplicate = assertThrows(ConfigException.class, () -> tiers(files()));
            assertTrue(duplicate.getMessage().contains("VIP.yml") && duplicate.getMessage().contains("vip.yml"), duplicate::getMessage);
        }
    }

    @Test
    void migrationMergesMixedCaseReferencesIntoTheExistingProfile() throws Exception {
        write("limitations/VIP.yml", "economy: {claim-rate: 0.8}\n");
        write("economy.yml", "profiles: {ViP: {teleport-cost: 0}, DEFAULT: {upkeep-multiplier: 0.9}}\n");
        files().addNewOptions();
        var tiers = tiers(files());
        var profile = EconomyConfig.load(files(), tiers).resolver().profile(new TierIndex(tiers).named("VIP"));
        assertTrue(profile.teleportCost().isZero());
        assertEquals(new BigDecimal("0.8"), profile.claimMultiplier());
        assertEquals(new BigDecimal("0.9"), profile.upkeepMultiplier());
        assertEquals("profiles.ViP.claim-multiplier", profile.sources().get("claim-multiplier"));
        assertEquals(List.of(), files().addNewOptions());
    }

    @Test
    void rejectsBadInheritanceAndNegativeOrExcessiveValues() throws Exception {
        write("limitations/vip.yml", "extends: ELITE\n");
        assertTrue(assertThrows(ConfigException.class, () -> tiers(files())).getMessage().contains("父档案"));
        write("limitations/elite.yml", "extends: Vip\n");
        assertTrue(assertThrows(ConfigException.class, () -> tiers(files())).getMessage().contains("循环继承"));
        for (String invalid : List.of("domains: 5", "size:\n  x: 1", "size:\n  x:\n    min: -1", "domains:\n  max: -2", "teleport:\n  cooldown: -1",
                "size:\n  y-range: -1", "economy:\n  claim-rate: 1.01", "permission: my.vip\npermissions:\n  - my.other")) {
            write("limitations/vip.yml", invalid + "\n");
            assertThrows(ConfigException.class, () -> tiers(files()), invalid);
        }
    }

    @Test
    void flightDefaultsAndExplicitOwnerOptInAreIndependentOfBulkMovement() throws Exception {
        var flight = advanced(files()).flight();
        assertEquals(AdvancedConfig.Landing.FALL_PROTECTION, flight.safety().denied());
        assertEquals(AdvancedConfig.Landing.FALL_PROTECTION, flight.safety().grantRevoked());
        assertEquals(20, flight.verifyInterval());
        assertTrue(flight.externalFlightPermissions().isEmpty());
        int grant = Fixtures.flags().requireId(BuiltinFlags.GRANT_FLIGHT);
        var original = PermissionsConfig.resolve(files(), Fixtures::builtinFlags).flags();
        assertFalse(original.grantsOwner(grant));
        assertEquals(FlagVisibility.ADMIN, original.spec(grant).visibility());
        write("flags/privilege/movement.yml", "flags:\n  movement.grant_flight:\n    grant-owner: true\n    admin-only: false\n");
        var updated = PermissionsConfig.resolve(files(), original::withOverrides).flags();
        assertTrue(updated.grantsOwner(grant));
        assertTrue(updated.spec(grant).grant());
        assertEquals(FlagVisibility.ADVANCED, updated.spec(grant).visibility());
        assertFalse(updated.defaultValue(grant));
        write("flags/privilege/movement.yml", "flags:\n  movement.fly:\n    grant-owner: true\n");
        assertThrows(ConfigException.class, () -> PermissionsConfig.resolve(files(), updated::withOverrides));
    }

    @Test
    void permissionsAreReadFromAllThreePlaces() throws Exception {
        write("flags/privilege/container.yml", "flags:\n  container.chest: {default: allow, admin-only: true}\n");
        write("flags/privilege/vehicle.yml", "flags:\n  vehicle.ride: {enabled: false}\n");
        write("flags/environment/explosion.yml", "flags:\n  explosion.tnt: {admin-only: true}\n");
        ConfigFiles files = files();
        FlagTable flags = PermissionsConfig.resolve(files, Fixtures::builtinFlags).flags();
        assertTrue(flags.defaultValue(flags.requireId(BuiltinFlags.CONTAINER_CHEST)));
        assertEquals(FlagVisibility.ADMIN, flags.spec(flags.requireId(BuiltinFlags.CONTAINER_CHEST)).visibility());
        assertEquals(FlagVisibility.ADMIN, flags.spec(flags.requireId(BuiltinFlags.EXPLOSION_TNT)).visibility());
        assertTrue(flags.isDisabled(flags.requireId(FlagKey.builtin("vehicle.ride"))));
        write("worlds/default.yml", "wilderness:\n  build.place: deny\n");
        write("worlds/nether.yml", "wilderness:\n  build: allow\n");
        RuleSet nether = ConfigSample.load(files, flags).wilderness("nether");
        assertEquals(TriState.ALLOW, nether.get(BuiltinFlags.BUILD_PLACE));
        write("flags/privilege/build.yml", "flags:\n  build.place:\n    default: false\n");
        ConfigFiles wrong = files();
        String message = wrong.locate(assertThrows(ConfigException.class,
                () -> PermissionsConfig.resolve(wrong, Fixtures::builtinFlags))).getMessage();
        assertTrue(message.startsWith("flags/privilege/build.yml 第 3 行 → flags.build.place.default") && message.contains("deny"), message);
    }

    /// 每项权限都列在文件里，默认值和中文名都和代码里的一样。加了新权限而忘了写进文件时，这里会失败。
    @Test
    void thePermissionFileListsEveryPermission() throws Exception {
        var names = files().loadBundled("lang/zh_CN/permissions.yml").node("messages");
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        registry.register(CraftEngineBridge.FURNITURE_FLAG);
        FlagTable flags = registry.freeze(Map.of());
        var source = files();
        StringBuilder combined = new StringBuilder();
        for (String name : source.bundled("flags/categories.txt")) { combined.append(source.bundledText(name)).append('\n'); }
        Matcher listed = Pattern.compile("(?m)^  # (.+)\n  ([a-z_.]+):\n    enabled: true\n    default: (allow|deny)$").matcher(combined);
        Map<String, String> found = new TreeMap<>();
        while (listed.find()) {
            assertNull(found.put(listed.group(2), listed.group(3) + " " + listed.group(1).replace("，需要 CraftEngine", "")), listed.group(1));
        }
        Map<String, String> expected = new TreeMap<>();
        for (int id = 0; id < flags.size(); id++) {
            FlagSpec spec = flags.spec(id);
            String name = spec.key().path();
            if (!flags.isCategory(id)) {
                expected.put(name, (spec.defaultValue() ? "allow " : "deny ") + names.node("flag." + name).getString());
            }
        }
        assertEquals(expected, found);
    }

    @Test
    void menusCoverEveryBuiltinAndReloadWithoutRegisteringFlagsAgain() throws Exception {
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        registry.register(CraftEngineBridge.FURNITURE_FLAG);
        ConfigFiles files = files();
        var loaded = PermissionsConfig.resolve(files, registry::freeze);
        FlagTable initial = loaded.flags();
        var menus = loaded.flagMenus();
        assertEquals(List.of(), files.warnings());
        assertEquals(196, menus.icons().size());
        menus.groups().forEach(group -> assertEquals(group, menus.byKey().get(group.key())));
        assertThrows(UnsupportedOperationException.class, () -> menus.byKey().clear());
        assertFalse(menus.groups().stream().anyMatch(group -> group.id().equals("other")));
        assertEquals(menus.icons().size(), menus.groups().stream().mapToInt(group -> group.flags().size()).sum());
        write("flags/settings.yml", "flag-display: STATE\n");
        write("flags/privilege/build.yml", "flags:\n  build.break: {enabled: true}\n");
        write("flags/privilege/custom.yml", """
                category: {name: 自定义, order: 1, batch-edit: false}
                flags:
                  build.place: {material: DIAMOND, force: deny, name: 放置, description: [提示]}
                include: [container.chest, build.place]
                """);
        var changed = PermissionsConfig.resolve(files(), initial::withOverrides);
        FlagTable flags = changed.flags();
        assertTrue(flags.sameDefinitions(initial));
        assertEquals(Boolean.FALSE, flags.forced(flags.requireId(BuiltinFlags.BUILD_PLACE)));
        var custom = changed.flagMenus();
        assertTrue(custom.stateIcons());
        assertEquals("DIAMOND", custom.icons().get(BuiltinFlags.BUILD_PLACE).item());
        assertEquals("放置", custom.names().get(BuiltinFlags.BUILD_PLACE));
        assertEquals(List.of("提示"), custom.descriptions().get(BuiltinFlags.BUILD_PLACE));
        var first = custom.groups().iterator().next();
        assertFalse(first.batchEdit());
        assertEquals(List.of(BuiltinFlags.BUILD_PLACE, BuiltinFlags.CONTAINER_CHEST), first.flags());
        assertFalse(text("flags/privilege/build.yml").contains("build.place:"));
        assertTrue(text("flags/privilege/build.yml").contains("build.ignite:"));
        write("flags/privilege/copy.yml", "flags:\n  build.place: {default: allow}\n");
        var duplicate = assertThrows(ConfigException.class, () -> PermissionsConfig.resolve(files(), initial::withOverrides));
        assertTrue(duplicate.getMessage().contains("custom.yml") && duplicate.getMessage().contains("copy.yml"));
    }

    @Test
    void customFlagsAreStableAcrossMovesAndStartupRecoveryIsDirectoryWide() throws Exception {
        write("flags/privilege/tools.yml", "flags:\n  'custom:machine': {default: deny}\n");
        var files = files();
        var first = PermissionsConfig.resolve(files, Fixtures::builtinFlags).flags();
        files.saveCopy();
        FlagKey machine = FlagKey.of("custom", "machine");
        assertFalse(first.defaultValue(first.requireId(machine)));
        write("flags/privilege/tools.yml", "flags:\n  'custom:machine': {default: allow}\n");
        var second = PermissionsConfig.resolve(files(), first::withOverrides).flags();
        assertTrue(first.sameDefinitions(second));
        assertTrue(second.defaultValue(first.requireId(machine)));
        write("flags/privilege/invalid.yml", "flags: [broken\n");
        var broken = files();
        var problem = assertThrows(ConfigException.class, () -> PermissionsConfig.resolve(broken, Fixtures::builtinFlags));
        assertTrue(broken.fallBack(problem));
        assertFalse(PermissionsConfig.resolve(broken, Fixtures::builtinFlags).flags().defaultValue(first.requireId(machine)));
    }

    @Test
    void hiddenCategoriesDoNotLeakIntoOtherAndGenerationCanBeDisabled() throws Exception {
        write("flags/settings.yml", "updates: {append-missing-flags: false, generate-missing-categories: false}\n");
        String original = "category: {visible: false}\nflags:\n  build.place: {default: allow}\n";
        write("flags/privilege/build.yml", original);
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        FlagKey addon = FlagKey.of("magic", "cast");
        registry.register(FlagSpec.privilege(addon).build());
        var resolved = PermissionsConfig.resolve(files(), registry::freeze);
        assertFalse(Files.exists(directory.resolve("flags/addons/magic/privilege-default.yml")));
        assertTrue(resolved.flagMenus().groups().stream().anyMatch(group -> group.flags().contains(addon)));
        assertEquals(original, text("flags/privilege/build.yml"));
        assertFalse(Files.exists(directory.resolve("flags/environment/trigger.yml")));
        assertTrue(resolved.flags().defaultValue(resolved.flags().requireId(BuiltinFlags.BUILD_PLACE)));
        var groups = resolved.flagMenus().groups();
        assertTrue(groups.stream().allMatch(group -> group.id().equals("other")));
        assertTrue(groups.stream().anyMatch(group -> group.flags().contains(FlagKey.builtin("build.break"))));
        assertFalse(groups.stream().anyMatch(group -> group.flags().contains(BuiltinFlags.BUILD_PLACE)));
    }

    @Test
    void addonCategoryIdsAreDistinctAndStableAcrossReloads() throws Exception {
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        for (String namespace : List.of("machine.tools", "machine_tools", "long".repeat(18))) {
            registry.register(FlagSpec.privilege(FlagKey.of(namespace, "open")).build());
        }
        var initial = PermissionsConfig.resolve(files(), registry::freeze);
        var reloaded = PermissionsConfig.resolve(files(), initial.flags()::withOverrides);
        assertEquals(initial.flagMenus().byKey().keySet(), reloaded.flagMenus().byKey().keySet());
        assertEquals(3, reloaded.flagMenus().groups().stream().filter(group -> group.id().startsWith("addon_")).count());
    }

    @Test
    void addonCategoryFollowsRegistrationNotTheGeneratedFile() throws Exception {
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        FlagKey key = FlagKey.of("magic", "cast.fire");
        var group = new cn.chlchun.yiyundomain.api.flag.FlagCategory("spells", "法术", "BOOK", 1);
        registry.register(FlagSpec.privilege(key).category(group).icon("minecraft:book").build());
        registry.register(FlagSpec.privilege(FlagKey.of("magic", "cast.ice")).category(group).build());
        var initial = PermissionsConfig.resolve(files(), registry::freeze);
        int index = initial.flags().requireId(key);
        String file = "flags/addons/magic/privilege-spells.yml";
        assertTrue(text(file).contains("magic:cast.ice"));
        assertEquals("minecraft:book", initial.flagMenus().icons().get(key).item());
        assertEquals("法术", initial.flagMenus().groups().iterator().next().name());
        write(file, text(file).replace("default: deny", "default: allow"));
        var changed = PermissionsConfig.resolve(files(), initial.flags()::withOverrides);
        assertTrue(changed.flags().defaultValue(index));
        assertEquals(-1, PermissionsConfig.resolve(files(), Fixtures::builtinFlags).flags().id(key));
        write(file, text(file).replace("default: allow", "default: wrong"));
        assertEquals(file, assertThrows(ConfigException.class, () -> PermissionsConfig.resolve(files(), changed.flags()::withOverrides)).file());
        assertThrows(IllegalArgumentException.class, () -> FlagKey.of("magic", "a".repeat(91)));
    }

    @Test
    void badReferencesDoNotWriteAnyPendingDefaults() throws Exception {
        String path = "flags/privilege/build.yml";
        String original = "flags:\n  build.place: {default: allow}\ninclude: [fluid.flow.water]\n";
        write(path, original);
        assertThrows(ConfigException.class, () -> PermissionsConfig.resolve(files(), Fixtures::builtinFlags));
        assertEquals(original, text(path));
        assertFalse(Files.exists(directory.resolve("flags/environment/trigger.yml")));
    }

    @Test
    void inactiveAddonMappingsFallBackWithoutOverwritingOperatorChoices() throws Exception {
        String source = "interact-block:\n  minecraft:chest: 'magic:cast'\n  minecraft:stone: 'magic:stone'\n";
        write(ConfigFiles.INTERACTIONS, source);
        ConfigFiles files = files();
        var root = ConfigFiles.parse(ConfigFiles.INTERACTIONS, source);
        Interactions.restoreMissingMappings(files, root, Fixtures.flags());
        assertEquals("container.chest", root.node("interact-block", "minecraft:chest").getString());
        assertTrue(root.node("interact-block", "minecraft:stone").virtual());
        assertEquals(source, text(ConfigFiles.INTERACTIONS));
        assertEquals(2, files.warnings().size());
    }

    @Test
    void theDefaultInteractionMapOnlyUsesPrivilegeFlags() throws Exception {
        FlagTable flags = Fixtures.flags();
        for (var section : files().load("advanced/interactions.yml").childrenMap().values()) {
            for (var entry : section.childrenMap().values()) {
                String text = entry.getString("");
                if (!text.equals("none")) {
                    int id = flags.id(Objects.requireNonNull(Settings.parseFlag(text)));
                    assertFalse(id < 0, text);
                    assertEquals(FlagKind.PRIVILEGE, flags.kind(id), text);
                }
            }
        }
    }

    @Test
    void theEconomyFileExplainsItsMistakes() throws Exception {
        for (Map.Entry<String, String> wrong : Map.of("trade:\n  fee-rate: 5\n", "trade.fee-rate", "upkeep:\n  time: noon\n", "upkeep.time",
                "upkeep:\n  weekday: FUNDAY\n", "upkeep.weekday", "upkeep:\n  time-zone: Nowhere\n", "upkeep.time-zone",
                "refund:\n  delete: -1\n", "refund.delete", "rent:\n  enabled: ture\n", "rent.enabled").entrySet()) {
            write("economy.yml", wrong.getKey());
            ConfigFiles files = files();
            String message = files.locate(assertThrows(ConfigException.class, () -> EconomyConfig.load(files, tiers(files)))).getMessage();
            assertTrue(message.startsWith("economy.yml 第 2 行 → " + wrong.getValue()), message);
        }
        write("economy.yml", "trade: { min-price: 10, max-price: 5 }\n");
        assertTrue(assertThrows(ConfigException.class, () -> EconomyConfig.load(files(), tiers(files()))).getMessage().contains("最低价格"));
    }

    @Test
    void economyReusesTierAncestryAndBindsPricesIndependentlyOfWorldRules() throws Exception {
        write("limitations/vip.yml", "priority: 1\n");
        write("limitations/elite.yml", "extends: vip\npriority: 2\n");
        write("economy.yml", """
                claim: {price-per-block: 2}
                teleport: {cost: 10}
                profiles:
                  default: {upkeep-multiplier: 0.9}
                  vip: {claim-multiplier: 0.8, trade-fee-multiplier: 0.5, teleport-cost: 0}
                  elite: {claim-multiplier: 0.6}
                worlds:
                  nether: {claim-price-per-block: 5}
                  resource: {upkeep-price-per-block: 0}
                promotion: {enabled: true, stack: true, multiplier: 0.7}
                """);
        var files = files();
        var tiers = tiers(files);
        var settings = new TierIndex(tiers);
        var economy = EconomyConfig.load(files, tiers);
        assertEquals(List.of(), files.warnings());
        var tier = settings.match(permission -> permission.endsWith("elite") || permission.endsWith("vip"));
        var resolver = economy.resolver();
        var profile = resolver.profile(tier);
        assertEquals("elite", tier.name());
        assertEquals(new BigDecimal("0.6"), profile.claimMultiplier());
        assertEquals(new BigDecimal("0.9"), profile.upkeepMultiplier());
        assertEquals("profiles.vip.trade-fee-multiplier", profile.sources().get("trade-fee-multiplier"));
        assertEquals("profiles.default.upkeep-multiplier", profile.sources().get("upkeep-multiplier"));
        assertTrue(profile.teleportCost().isZero());
        assertEquals(BigDecimal.TEN, resolver.profile(settings.named("deleted")).teleportCost().amount());
        UUID nether = UUID.randomUUID();
        UUID resource = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        var base = WorldConfig.sources(files).get("").load(files, Fixtures.flags(), null);
        var initial = economy.policies(main(files), new cn.chlchun.yiyundomain.core.model.RoleId("builder"), base, Map.of(), _ -> null, _ -> tier);
        assertTrue(initial.price().worldPrices().isEmpty());
        var active = economy.policies(main(files), new cn.chlchun.yiyundomain.core.model.RoleId("builder"), base, Map.of(), Map.of("nether", nether, "resource", resource)::get, _ -> tier);
        assertEquals(Map.of(nether, new BigDecimal("5")), active.price().worldPrices());
        assertEquals(Map.of(resource, BigDecimal.ZERO), active.upkeep().worldPrices());
        assertEquals(new BigDecimal("0.025"), active.feeRate(owner));
        assertEquals(new BigDecimal("0.9"), active.discounts().apply(owner));
        assertEquals(new BigDecimal("0.42"), active.promotion().apply(active.claims().apply(owner), java.time.Instant.EPOCH));
    }

    @Test
    void migrationPreviewsAndBacksUpAllLegacyPricesAndExpandsWorldGroupsOnce() throws Exception {
        String old = """
                schema-version: 1
                price:
                  per-block: 1
                  tiers: [{up-to: 1000, rate: 1.5}]
                  extra-per-domain: 0.2
                  subdomain-rate: 0.25
                upkeep: {per-block: 0.003}
                trade: {fee-rate: 0.02}
                promotion: {enabled: true, rate: 0.6, name: '周年庆 #1'}
                """;
        write("economy.yml", old);
        write("limitations/default.yml", "schema-version: 1\neconomy: {claim-rate: 1, upkeep-rate: 1, trade-fee-rate: 1}\nteleport:\n  cost: 4\n  cooldown: 7\n");
        String vip = "priority: 10 # keep\r\neconomy:\r\n  claim-rate: 0.8\r\n  upkeep-rate: 0.75\r\nteleport:\r\n  cost: 0\r\n";
        write("limitations/vip.yml", vip);
        write("worlds/default.yml", "schema-version: 1\neconomy: {price-per-block: 3}\n");
        write("worlds/shared.yml", "worlds: [nether, end]\neconomy: {price-per-block: 5, upkeep-per-block: 0}\n");
        var plan = files().upgrade(true);
        assertEquals(old, text("economy.yml"));
        assertEquals(vip, text("limitations/vip.yml"));
        assertTrue(plan.matches(files().upgrade(true)));
        plan.apply();
        var tiers = tiers(files());
        var settings = new TierIndex(tiers);
        var economy = EconomyConfig.load(files(), tiers);
        assertEquals(new BigDecimal("3"), economy.price().unitPrice());
        assertEquals(new BigDecimal("0.25"), economy.price().subdomainRate());
        assertEquals(new BigDecimal("0.2"), economy.price().perDomain());
        assertEquals(new BigDecimal("1.5"), economy.price().tiers().getFirst().rate());
        assertEquals(new BigDecimal("0.003"), economy.upkeep().unitPrice());
        assertEquals(new BigDecimal("0.02"), economy.trade().feeRate());
        assertEquals(new BigDecimal("0.6"), economy.promotion().rate());
        assertEquals("周年庆 #1", economy.promotion().name());
        assertEquals(7, settings.named("default").teleport().cooldownSeconds());
        assertEquals(new BigDecimal("4"), economy.resolver().profile(settings.named("default")).teleportCost().amount());
        var profile = economy.resolver().profile(settings.named("vip"));
        assertEquals(new BigDecimal("0.8"), profile.claimMultiplier());
        assertEquals(new BigDecimal("0.75"), profile.upkeepMultiplier());
        assertTrue(profile.teleportCost().isZero());
        var worlds = economy.resolver().worlds();
        assertEquals(new BigDecimal("5"), worlds.get("nether").claim());
        assertEquals(BigDecimal.ZERO, worlds.get("end").upkeep());
        assertEquals(worlds.get("nether"), worlds.get("end"));
        assertTrue(text("limitations/vip.yml").contains("priority: 10 # keep\r\n"));
        assertFalse(text("limitations/vip.yml").contains("economy:"));
        assertFalse(text("worlds/shared.yml").contains("economy:"));
        assertTrue(text("economy.yml").contains("/yd admin economy check"));
        assertEquals(List.of(), files().addNewOptions());
        try (var backups = Files.list(directory.resolve("backups"))) {
            Path backup = backups.findFirst().orElseThrow();
            assertEquals(old, Files.readString(backup.resolve("economy.yml")));
            assertEquals(vip, Files.readString(backup.resolve("limitations/vip.yml")));
        }
    }

    @Test
    void migrationHandlesAProfileWithoutAnyOtherSettingsOrExistingEconomyFile() throws Exception {
        write("limitations/vip.yml", "economy: {claim-rate: 0.8}\n");
        files().addNewOptions();
        var tiers = tiers(files());
        var economy = EconomyConfig.load(files(), tiers);
        assertEquals(new BigDecimal("0.8"), economy.resolver().profile(new TierIndex(tiers).named("vip")).claimMultiplier());
        assertEquals(List.of(), files().addNewOptions());
    }

    @Test
    void emptyLegacyTiersAndNonPricingValuesSurviveMigrationAndChecksDoNotWrite() throws Exception {
        write("economy.yml", "schema-version: 1\nprice:\n  per-block: 0\n  tiers:\n  extra-per-domain: 0\n  subdomain-rate: 0\n"
                + "upkeep:\n  per-block: 0.001\npromotion:\n  rate: 0.7\n");
        write("limitations/default.yml", "teleport: {cost: 5, cooldown: 4}\neconomy: {claim-rate: 0.8}\n");
        write("worlds/default.yml", "claim: {mode: FLAT}\neconomy: {upkeep-per-block: 0.2}\n");
        files().addNewOptions();
        var tiers = tiers(files());
        var economy = EconomyConfig.load(files(), tiers);
        assertEquals(List.of(), economy.price().tiers());
        assertEquals(new BigDecimal("0.2"), economy.upkeep().unitPrice());
        assertEquals(4, tiers.getLast().teleport().cooldownSeconds());
        assertEquals(new BigDecimal("5"), economy.resolver().profile(tiers.getLast()).teleportCost().amount());
        assertEquals(ClaimMode.FLAT, WorldConfig.sources(files()).get("").load(files(), Fixtures.flags(), null).mode());
        assertEquals(List.of(), files().addNewOptions());
        assertEquals(List.of(), files().checkEconomy());
        String invalid = "profiles:\n  missing:\n    claim-multiplier: 0.75\n";
        write("economy.yml", invalid);
        var error = assertThrows(ConfigException.class, () -> files().checkEconomy());
        assertTrue(error.getMessage().contains("economy.yml 第 2 行 → profiles.missing"), error::getMessage);
        assertEquals(invalid, text("economy.yml"));
    }

    @Test
    void invalidOrConflictingPricesNeverPartiallyMigrate() throws Exception {
        String old = "price: {per-block: 2}\nprofiles: {vip: {claim-multiplier: 0.7}}\n";
        write("economy.yml", old);
        String vip = "economy: {claim-rate: 0.8}\n";
        write("limitations/vip.yml", vip);
        assertTrue(assertThrows(ConfigException.class, () -> files().addNewOptions()).getMessage().contains("profiles.vip.claim-multiplier"));
        assertEquals(old, text("economy.yml"));
        assertEquals(vip, text("limitations/vip.yml"));
        write("economy.yml", "price: {per-block: 2}\n");
        write("limitations/vip.yml", "economy: {claim-rate: 2}\n");
        assertThrows(ConfigException.class, () -> files().addNewOptions());
        assertEquals("price: {per-block: 2}\n", text("economy.yml"));
        assertEquals("economy: {claim-rate: 2}\n", text("limitations/vip.yml"));
        assertFalse(Files.exists(directory.resolve("backups")));
    }

    @Test
    void invalidProfilesPricesAndDuplicateKeysReportTheirPaths() throws Exception {
        for (var invalid : Map.of("profiles: {missing: {claim-multiplier: 1}}", "profiles.missing",
                "profiles: {default: {trade-fee-multiplier: 1.1}}", "profiles.default.trade-fee-multiplier",
                "profiles: {default: {claim-multipler: 0.1}}", "profiles.default.claim-multipler",
                "profiles: {default: {teleport-cost: -1}}", "profiles.default.teleport-cost",
                "teleport: {cost: 0.001}", "teleport.cost", "upkeep: {grace-days: 9223372036854775807}", "upkeep.grace-days",
                "worlds: {late: {upkeep-price-per-block: -1}}", "worlds.late.upkeep-price-per-block",
                "worlds: {late: 5}", "worlds.late", "claim: {price-per-block: 5, price-per-block: 6}", "claim.price-per-block",
                "promotion: {multiplier: 1.1}", "promotion.multiplier").entrySet()) {
            write("economy.yml", invalid.getKey() + "\n");
            var files = files();
            var error = assertThrows(ConfigException.class, () -> EconomyConfig.load(files, tiers(files)), invalid.getKey());
            assertEquals(invalid.getValue(), error.path(), error::getMessage);
        }
    }
}
