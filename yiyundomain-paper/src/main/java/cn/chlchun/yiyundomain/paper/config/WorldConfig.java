package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

record WorldConfig(boolean enabled, @Nullable ClaimMode mode, RuleSet wilderness, RuleSet permissions) {

    record Source(String file, ConfigurationNode node, Map<String, ConfigurationNode> groups) {
        static Source of(String file, ConfigurationNode node) throws ConfigException {
            return new Source(file, node, Limits.overrides(file, node.node("profiles")));
        }

        WorldConfig load(ConfigFiles files, FlagTable flags, @Nullable WorldConfig base) throws ConfigException {
            ConfigurationNode claim = node.node("claim");
            boolean enabled = claim.node("enabled").virtual() ? base == null || base.enabled()
                    : ConfigFiles.map(file, claim.node("enabled"), Boolean.class);
            ClaimMode mode = claim.node("mode").virtual() ? base == null ? null : base.mode()
                    : ConfigFiles.map(file, claim.node("mode"), ClaimMode.class);
            return new WorldConfig(enabled, mode,
                    rules(files, flags, "wilderness", base == null ? RuleSet.EMPTY : base.wilderness()),
                    rules(files, flags, "permissions", base == null ? RuleSet.EMPTY : base.permissions()));
        }

        private RuleSet rules(ConfigFiles files, FlagTable flags, String key, RuleSet base) throws ConfigException {
            RuleSet values = PermissionsConfig.rules(file, node.node(key));
            PermissionsConfig.checkNames(files, file, key, values.values().keySet(), flags);
            return PermissionsConfig.overlay(flags, base, values);
        }
    }

    static Map<String, Source> sources(ConfigFiles files) throws ConfigException {
        KnownKeys limits = Limits.WORLD_KEYS;
        KnownKeys keys = KnownKeys.of("wilderness", "permissions").with("claim", KnownKeys.of("enabled", "mode"))
                .with("limits", limits).with("profiles", KnownKeys.each(limits)).with("caps", Limits.CAPS);
        Map<String, Source> result = new LinkedHashMap<>();
        ConfigurationNode defaults = files.load(ConfigFiles.WORLDS, keys);
        keys.validateSections(ConfigFiles.WORLDS, defaults);
        result.put("", Source.of(ConfigFiles.WORLDS, defaults));
        for (String file : files.profiles(ConfigFiles.WORLDS)) {
            ConfigurationNode node = files.read(file, keys.with("worlds", KnownKeys.ANY));
            keys.validateSections(file, node);
            ConfigurationNode names = node.node("worlds");
            List<String> worlds = names.virtual() ? List.of(ConfigFiles.profileName(file)) : Limits.strings(file, names);
            Source source = Source.of(file, node);
            for (String world : worlds) {
                Source old = result.putIfAbsent(world, source);
                if (old != null) {
                    throw new ConfigException(file, "worlds", "世界 " + world + " 已在 " + old.file() + " 中配置");
                }
            }
        }
        return result;
    }
}
