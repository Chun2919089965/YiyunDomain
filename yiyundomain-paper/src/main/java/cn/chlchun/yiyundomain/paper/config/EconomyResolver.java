package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.model.Money;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

/// 加载时沿限制档案继承链逐项解析，计费时只查不可变快照。世界价格与世界行为文件互不依赖。
public record EconomyResolver(Map<String, EconomyProfile> profiles, Map<String, WorldPricing> worlds) {
    static final KnownKeys PROFILE_KEYS = KnownKeys.of("claim-multiplier", "upkeep-multiplier", "trade-fee-multiplier", "teleport-cost");
    static final KnownKeys WORLD_KEYS = KnownKeys.of("claim-price-per-block", "upkeep-price-per-block");
    private static final String FILE = ConfigFiles.ECONOMY;

    public record EconomyProfile(BigDecimal claimMultiplier, BigDecimal upkeepMultiplier, BigDecimal tradeFeeMultiplier,
                                 Money teleportCost, Map<String, String> sources) {
        public EconomyProfile { sources = Map.copyOf(sources); }
    }

    /// 未覆盖的单价为 null；显式填写 0 表示免费，不能当作未配置。
    public record WorldPricing(@Nullable BigDecimal claim, @Nullable BigDecimal upkeep) { }

    public EconomyResolver {
        profiles = Map.copyOf(profiles);
        worlds = Map.copyOf(worlds);
    }

    public EconomyProfile profile(Tier tier) {
        return profiles.getOrDefault(tier.name(), profiles.get("default"));
    }

    static String template(ConfigurationNode root, String bundled) {
        for (Object key : root.node("profiles").childrenMap().keySet()) {
            if (key instanceof String name && !name.equals("default") && name.equalsIgnoreCase("default")) {
                return bundled.replaceFirst("(?m)^  default:", "  " + name + ":");
            }
        }
        return bundled;
    }

    static EconomyResolver load(ConfigurationNode root, List<Tier> tiers) throws ConfigException {
        var names = tiers.stream().map(Tier::name).collect(Collectors.toSet());
        var overrides = Limits.overrides(FILE, root.node("profiles"));
        for (var entry : overrides.entrySet()) {
            var node = entry.getValue();
            Settings.require(node.key() instanceof String && names.contains(entry.getKey()), FILE, ConfigFiles.path(node),
                    "rules/limitations/ 中没有这个档案，请先创建同名档案");
        }
        var profiles = new HashMap<String, EconomyProfile>();
        for (Tier tier : tiers) {
            Map<String, String> sources = new HashMap<>();
            Map<String, ConfigurationNode> values = new HashMap<>();
            values.put("teleport-cost", root.node("teleport", "cost"));
            for (String ancestor : tier.ancestry()) {
                var override = overrides.get(ancestor);
                if (override != null) {
                    override.childrenMap().forEach((key, value) -> values.put(key.toString(), value));
                }
            }
            values.forEach((key, value) -> sources.put(key, ConfigFiles.path(value)));
            profiles.put(tier.name(), new EconomyProfile(EconomyConfig.share(values.get("claim-multiplier")),
                    EconomyConfig.share(values.get("upkeep-multiplier")), EconomyConfig.share(values.get("trade-fee-multiplier")),
                    EconomyConfig.fixedCost(values.get("teleport-cost")), sources));
        }
        var worlds = new HashMap<String, WorldPricing>();
        for (var entry : root.node("worlds").childrenMap().entrySet()) {
            String name = entry.getKey().toString();
            Settings.require(entry.getKey() instanceof String && !name.isBlank() && name.equals(name.strip()), FILE,
                    "worlds." + name, "请填写完整的世界名称，数字或布尔值形式的名称请加引号");
            var value = entry.getValue();
            worlds.put(name, new WorldPricing(optional(value.node("claim-price-per-block")), optional(value.node("upkeep-price-per-block"))));
        }
        return new EconomyResolver(profiles, worlds);
    }

    private static @Nullable BigDecimal optional(ConfigurationNode value) throws ConfigException {
        return value.virtual() ? null : EconomyConfig.decimal(FILE, value);
    }
}
