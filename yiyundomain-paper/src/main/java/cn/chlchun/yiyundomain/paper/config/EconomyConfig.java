/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.economy.InactivityPolicy;
import cn.chlchun.yiyundomain.core.economy.Policies;
import cn.chlchun.yiyundomain.core.economy.PricePolicy;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.economy.UpkeepPolicy;
import cn.chlchun.yiyundomain.core.mail.MailPolicy;
import cn.chlchun.yiyundomain.core.model.ClaimModes;
import cn.chlchun.yiyundomain.core.model.Money;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

/// 全部金额、比率和世界单价只来自 economy.yml；计量方式仍由全局和世界圈地模式决定。
public record EconomyConfig(PricePolicy price, TradePolicy trade, UpkeepPolicy upkeep, Policies.Promotion promotion,
                            EconomyResolver resolver, boolean denyUnpaid, boolean denyUnpaidTeleport, List<Campaign> campaigns) {

    private enum Unavailable { FREE, DENY_IF_PAID }
    public record Campaign(Policies.Promotion promotion, List<String> worlds, List<String> profiles, int maxOwned) { }

    private static final String FILE = ConfigFiles.ECONOMY;

    static EconomyConfig load(ConfigFiles files, List<Tier> tiers) throws ConfigException {
        KnownKeys keys = KnownKeys.of(files.loadBundled(FILE))
                .with("promotions", KnownKeys.each(KnownKeys.of("enabled", "name", "multiplier", "stack", "start", "end", "profiles", "worlds", "max-owned-domains")))
                .with("profiles", KnownKeys.each(EconomyResolver.PROFILE_KEYS))
                .with("worlds", KnownKeys.each(EconomyResolver.WORLD_KEYS));
        ConfigurationNode root = files.load(FILE, keys);
        keys.validateSections(FILE, root);
        validateKeys(root.node("profiles"), EconomyResolver.PROFILE_KEYS);
        validateKeys(root.node("worlds"), EconomyResolver.WORLD_KEYS);
        fixedCost(root.node("teleport", "cost"));
        return new EconomyConfig(price(root.node("claim"), root.node("refund")), trade(root.node("trade"), root.node("rent")),
                upkeep(root.node("upkeep")), promotion(root.node("promotion")), EconomyResolver.load(root, tiers),
                ConfigFiles.map(FILE, root.node("unavailable", "claim"), Unavailable.class) == Unavailable.DENY_IF_PAID,
                ConfigFiles.map(FILE, root.node("unavailable", "teleport"), Unavailable.class) == Unavailable.DENY_IF_PAID,
                campaigns(root.node("promotions"), tiers));
    }

    private static List<Campaign> campaigns(ConfigurationNode section, List<Tier> tiers) throws ConfigException {
        var result = new ArrayList<Campaign>();
        var profiles = tiers.stream().map(Tier::name).toList();
        for (var node : section.childrenMap().values()) {
            Settings.require(node.isMap(), FILE, ConfigFiles.path(node), "活动必须按名称分行填写");
            var worlds = names(node.node("worlds"));
            var allowed = names(node.node("profiles")).stream().map(Limits::id).toList();
            Settings.require(profiles.containsAll(allowed), FILE, ConfigFiles.path(node.node("profiles")), "引用了不存在的档案");
            var max = node.node("max-owned-domains");
            int limit = max.virtual() ? -1 : ConfigFiles.map(FILE, max, Integer.class);
            Settings.require(limit >= -1, FILE, ConfigFiles.path(max), "不得小于 -1");
            if (node.node("stack").virtual()) { node.node("stack").raw(false); }
            if (node.node("name").virtual()) { node.node("name").raw(node.key().toString()); }
            result.add(new Campaign(promotion(node), worlds, allowed, limit));
        }
        return List.copyOf(result);
    }

    private static List<String> names(ConfigurationNode node) throws ConfigException {
        if (node.virtual() || node.isList() && node.childrenList().isEmpty()) { return List.of(); }
        return Limits.strings(FILE, node);
    }

    private Policies.Campaigns selector(Function<String, @Nullable UUID> worldId, Function<UUID, Tier> tierOf) {
        var matches = new HashMap<Campaign, List<UUID>>();
        for (var item : campaigns) {
            matches.put(item, item.worlds().stream().map(worldId).filter(Objects::nonNull).toList());
        }
        return (owner, world, owned, now) -> {
            var tier = tierOf.apply(owner);
            var profile = resolver.profile(tier).claimMultiplier();
            var best = promotion;
            for (var item : campaigns) {
                var candidate = item.promotion();
                if (!candidate.active(now) || item.maxOwned() >= 0 && owned > item.maxOwned()
                        || !item.worlds().isEmpty() && !matches.get(item).contains(world)
                        || !item.profiles().isEmpty() && !item.profiles().contains(tier.name())) { continue; }
                if (!best.active(now) || candidate.apply(profile, now).compareTo(best.apply(profile, now)) < 0) { best = candidate; }
            }
            return best;
        };
    }

    private static BigDecimal flat(ConfigurationNode section) throws ConfigException {
        var value = section.node("flat-price-per-block");
        return value.getString("").equals("-1") ? decimal(FILE, section.node("price-per-block")) : decimal(FILE, value);
    }

    private static void validateKeys(ConfigurationNode section, KnownKeys allowed) throws ConfigException {
        for (var entry : section.childrenMap().values()) {
            for (var key : entry.childrenMap().keySet()) {
                Settings.require(allowed.named().containsKey(key), FILE, ConfigFiles.path(entry.node(key)), "未知经济选项，请核对名称");
            }
        }
    }

    private static Policies.Promotion promotion(ConfigurationNode node) throws ConfigException {
        if (node.virtual()) {
            return Policies.Promotion.NONE;
        }
        Instant start = instant(node.node("start"));
        Instant end = instant(node.node("end"));
        Settings.require(start == null || end == null || start.isBefore(end), FILE, ConfigFiles.path(node.node("end")), "结束时间必须晚于开始时间");
        return new Policies.Promotion(bool(node.node("enabled")), node.node("name").getString(""), share(node.node("multiplier")),
                bool(node.node("stack")), start, end);
    }

    private static @Nullable Instant instant(ConfigurationNode node) throws ConfigException {
        String value = node.getString("").trim();
        try {
            return value.isEmpty() ? null : OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeException error) {
            throw new ConfigException(FILE, ConfigFiles.path(node), "请填带时区的时间，如 2026-12-25T00:00:00+08:00");
        }
    }

    private static PricePolicy price(ConfigurationNode price, ConfigurationNode refund) throws ConfigException {
        Settings.require(price.node("tiers").isList(), FILE, "claim.tiers", "请按示例逐档填写，每一档以 - 开头");
        List<PricePolicy.Tier> tiers = new ArrayList<>();
        for (ConfigurationNode tier : price.node("tiers").childrenList()) {
            tiers.add(new PricePolicy.Tier(ConfigFiles.map(FILE, tier.node("up-to"), Long.class), decimal(FILE, tier.node("rate"))));
        }
        return checked("claim", () -> new PricePolicy(ClaimModes.CUBOID, decimal(FILE, price.node("price-per-block")), Map.of(), tiers,
                decimal(FILE, price.node("extra-per-domain")), decimal(FILE, price.node("subdomain-multiplier")),
                new PricePolicy.Refunds(share(refund.node("delete")), share(refund.node("shrink"))), flat(price)));
    }

    private static TradePolicy trade(ConfigurationNode trade, ConfigurationNode rent) throws ConfigException {
        return checked("trade", () -> new TradePolicy(bool(trade.node("enabled")), bool(rent.node("enabled")),
                new Money(decimal(FILE, trade.node("min-price"))), new Money(decimal(FILE, trade.node("max-price"))),
                share(trade.node("fee-rate")), hours(trade.node("resale-cooldown-hours")), days(trade.node("offer-days")),
                bool(trade.node("check-size")), hours(rent.node("grace-hours")), bool(rent.node("refund-on-quit")),
                hours(trade.node("listing-hours")), hours(rent.node("move-out-hours")),
                duration(rent.node("minimum-minutes"), 60), bool(rent.node("allow-free")),
                bool(rent.node("allow-deposits")), fixedCost(rent.node("min-price")), fixedCost(rent.node("max-price")),
                fixedCost(rent.node("max-deposit")), duration(rent.node("maximum-period"), 60)));
    }

    private static UpkeepPolicy upkeep(ConfigurationNode upkeep) throws ConfigException {
        return new UpkeepPolicy(bool(upkeep.node("enabled")), ClaimModes.CUBOID, decimal(FILE, upkeep.node("price-per-block")), Map.of(),
                parsed(upkeep.node("time-zone"), "不是时区的名字，例如 Asia/Shanghai",
                        zone -> zone.isBlank() ? ZoneId.systemDefault() : ZoneId.of(zone)),
                Objects.requireNonNull(parsed(upkeep.node("time"), "要写成 \"04:00\" 这样的时间，并且加上引号", LocalTime::parse)),
                parsed(upkeep.node("weekday"), "只能写 MONDAY、TUESDAY、WEDNESDAY、THURSDAY、FRIDAY、SATURDAY、SUNDAY，或者 \"\"",
                        day -> day.isBlank() ? null : DayOfWeek.valueOf(day.toUpperCase(Locale.ROOT))),
                days(upkeep.node("grace-days")), hours(upkeep.node("reminder-hours")), bool(upkeep.node("charge-missed")), flat(upkeep));
    }

    @FunctionalInterface
    private interface Policy<T> {
        T create() throws ConfigException;
    }

    /// 几项之间互相矛盾时，由规则自己检查出来，例如最低价高于最高价。
    private static <T> T checked(String section, Policy<T> policy) throws ConfigException {
        try {
            return policy.create();
        } catch (IllegalArgumentException e) {
            throw new ConfigException(FILE, section, String.valueOf(e.getMessage()));
        }
    }

    private static <T extends @Nullable Object> T parsed(ConfigurationNode node, String problem, Function<String, T> parser) throws ConfigException {
        try {
            return parser.apply(node.getString(""));
        } catch (IllegalArgumentException | DateTimeException _) {
            throw new ConfigException(FILE, ConfigFiles.path(node), problem);
        }
    }

    private static boolean bool(ConfigurationNode node) throws ConfigException {
        return ConfigFiles.map(FILE, node, Boolean.class);
    }

    private static Duration days(ConfigurationNode node) throws ConfigException {
        return duration(node, 86400);
    }

    private static Duration hours(ConfigurationNode node) throws ConfigException {
        return duration(node, 3600);
    }

    private static Duration duration(ConfigurationNode node, long seconds) throws ConfigException {
        if (node.getString("").matches(".*[a-z]$")) {
            if (seconds == 60) { return Duration.ofMinutes(Durations.read(FILE, node, 60000, 1, Integer.MAX_VALUE)); }
            return Duration.ofSeconds(Durations.read(FILE, node, 1000, 0, Integer.MAX_VALUE));
        }
        long value = ConfigFiles.map(FILE, node, Long.class);
        Settings.require(value >= 0 && value <= Long.MAX_VALUE / seconds, FILE, ConfigFiles.path(node), "时长不能为负数或超出范围");
        return Duration.ofSeconds(value * seconds);
    }

    /// 固定费用直接交给资金流水，不像按格计费那样先累加再舍入。
    static Money fixedCost(ConfigurationNode node) throws ConfigException {
        Money amount = new Money(decimal(FILE, node));
        try {
            amount.minorUnits();
            return amount;
        } catch (ArithmeticException invalid) {
            throw new ConfigException(FILE, ConfigFiles.path(node), "固定费用最多两位小数，且不能超过 92233720368547758.07");
        }
    }

    /// 0 到 1 之间的比例。
    static BigDecimal share(ConfigurationNode node) throws ConfigException {
        BigDecimal value = decimal(FILE, node);
        Settings.require(value.compareTo(BigDecimal.ONE) <= 0, FILE, ConfigFiles.path(node), "要在 0 到 1 之间，例如 0.5 表示一半");
        return value;
    }

    /// 金额和系数按文本读取，不经过浮点数。
    static BigDecimal decimal(String file, ConfigurationNode node) throws ConfigException {
        try {
            BigDecimal value = new BigDecimal(node.getString("").trim());
            Settings.require(value.signum() >= 0, file, ConfigFiles.path(node), "不能是负数");
            Settings.require(value.scale() >= -16 && value.scale() <= 32 && value.precision() <= 32,
                    file, ConfigFiles.path(node), "数值过大或精度过高");
            return value;
        } catch (NumberFormatException _) {
            throw new ConfigException(file, ConfigFiles.path(node), "应当是数字");
        }
    }

    /// 换成核心使用的规则。世界用名称填写，这时再换成 UID：世界可能在插件启动之后才加载。
    ///
    /// @param worldId   世界名对应的 UID；还没有加载时返回 `null`
    /// @param tierOf 玩家已有的档案匹配结果，不再做第二次权限检查
    Policies policies(MainConfig main, cn.chlchun.yiyundomain.core.model.RoleId newcomer, WorldConfig base, Map<String, WorldConfig> worlds,
                      Function<String, @Nullable UUID> worldId, Function<UUID, Tier> tierOf) {
        var mail = main.mail();
        MainConfig.InactiveSection inactive = main.inactive();
        ClaimModes modes = new ClaimModes(base.mode() == null ? main.claim().mode() : base.mode(), resolve(worlds, WorldConfig::mode, worldId));
        Function<UUID, EconomyResolver.EconomyProfile> profile = tierOf.andThen(resolver::profile);
        return new Policies(
                new PricePolicy(modes, price.unitPrice(), resolve(resolver.worlds(), EconomyResolver.WorldPricing::claim, worldId), price.tiers(),
                        price.perDomain(), price.subdomainRate(), price.refunds(), price.flatPrice()),
                trade,
                new UpkeepPolicy(upkeep.enabled(), modes, upkeep.unitPrice(), resolve(resolver.worlds(), EconomyResolver.WorldPricing::upkeep, worldId),
                        upkeep.zone(), upkeep.time(), upkeep.weekday(), upkeep.grace(), upkeep.reminder(),
                        upkeep.chargeMissed(), upkeep.flatPrice()),
                new InactivityPolicy(inactive.enabled(), Duration.ofDays(inactive.days()), Duration.ofDays(inactive.graceDays())),
                new MailPolicy(Duration.ofDays(mail.requestDays()), Duration.ofHours(mail.deniedCooldownHours()),
                        Duration.ofDays(mail.retentionDays()), Duration.ofDays(mail.unreadRetentionDays()), newcomer),
                owner -> profile.apply(owner).upkeepMultiplier(), owner -> profile.apply(owner).claimMultiplier(),
                owner -> profile.apply(owner).tradeFeeMultiplier(), promotion, denyUnpaid, campaigns.isEmpty() ? null : selector(worldId, tierOf));
    }

    private static <W, T> Map<UUID, T> resolve(Map<String, W> worlds, Function<W, @Nullable T> setting,
                                           Function<String, @Nullable UUID> worldId) {
        Map<UUID, T> resolved = new HashMap<>();
        worlds.forEach((name, world) -> {
            T value = setting.apply(world);
            UUID id = value == null ? null : worldId.apply(name);
            if (id != null) {
                resolved.put(id, value);
            }
        });
        return resolved;
    }
}
