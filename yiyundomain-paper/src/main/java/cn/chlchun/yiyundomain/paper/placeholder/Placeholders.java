/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.placeholder;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.util.ArrayList;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 占位符的取值。PlaceholderAPI 和 MiniPlaceholders 共用。
///
/// 全部来自快照和内存，任何线程上都可以调用，也适合每秒刷新的计分板。
public final class Placeholders {

    static final Set<String> GLOBAL = Set.of("server", "server_id", "version", "server_domains", "network_domains",
            "server_for_sale", "server_for_rent");
    static final List<String> RULES = List.of("can_raw", "env_raw", "can", "env");
    private static final Set<String> OWN = Set.of("inbox", "profile", "has_domain", "joined", "rented");
    private static final List<String> KEYS = Stream.of(GLOBAL, OWN, DomainValues.KEYS, TradeValues.KEYS, QuotaValues.KEYS)
            .flatMap(Set::stream).sorted().toList();

    private final YiyunDomainPlatform platform;
    private final TradeValues trades = new TradeValues();
    private final String version;

    public Placeholders(YiyunDomainPlatform platform) {
        this.platform = platform;
        version = platform.plugin().getPluginMeta().getVersion();
    }

    /// 向已经安装的占位符插件注册。
    ///
    /// @return 关闭时执行的注销
    public Map<String, Runnable> register() {
        Map<String, Runnable> registered = new LinkedHashMap<>();
        hook(registered, "PlaceholderAPI", () -> PapiExpansion.install(this, platform));
        hook(registered, "MiniPlaceholders", () -> MiniExpansion.install(this, platform));
        return registered;
    }

    private void hook(Map<String, Runnable> registered, String plugin, Supplier<Runnable> install) {
        if (platform.plugin().getServer().getPluginManager().isPluginEnabled(plugin)) {
            try {
                registered.put(plugin, install.get());
            } catch (LinkageError | RuntimeException e) {
                platform.plugin().getSLF4JLogger().warn("{} 占位符注册失败：{}", plugin, e.toString());
            }
        }
    }

    static List<String> keys() {
        return KEYS;
    }

    static List<String> papiKeys(FlagTable flags) {
        List<String> result = new ArrayList<>(KEYS);
        for (int index = 0; index < flags.size(); index++) {
            if (flags.isCategory(index)) { continue; }
            FlagKey flag = flags.key(index);
            String prefix = flags.kind(index) == FlagKind.PRIVILEGE ? "can_" : "env_";
            String name = flag.namespace().equals(FlagKey.BUILTIN_NAMESPACE) ? flag.path() : flag.asString();
            result.add(prefix + name);
            result.add(prefix + "raw_" + name);
        }
        return result.stream().map(key -> "%yiyundomain_" + key + "%").toList();
    }

    /// @return 没有这个占位符时为空
    @Nullable Component value(@Nullable Player player, String key) {
        if (GLOBAL.contains(key)) { return global(key); }
        if (player == null) { return Component.empty(); }
        UUID id = player.getUniqueId();
        if (key.startsWith("addon_")) { return platform.extensions().placeholder(id, key.substring(6)); }
        if (OWN.contains(key)) {
            return switch (key) {
                case "inbox" -> Component.text(platform.writer().mailbox().attention(id).size());
                case "profile" -> Component.text(platform.tier(id).name());
                case "joined" -> Component.text(platform.snapshot().joinedCount(id));
                case "rented" -> Component.text(platform.snapshot().rentedBy(id).stream().filter(record -> record.domain().state().isInWorld()).count());
                case "has_domain" -> {
                    var snapshot = platform.snapshot();
                    yield Component.text(snapshot.ownedIds(id).stream().anyMatch(owned -> snapshot.domain(owned).state().isInWorld()));
                }
                default -> throw new IllegalArgumentException(key);
            };
        }
        String prefix = rulePrefix(key);
        boolean quota = QuotaValues.KEYS.contains(key);
        if (!quota && prefix == null && !DomainValues.KEYS.contains(key) && !TradeValues.KEYS.contains(key)) { return null; }
        var session = platform.sessions().find(id);
        var view = session == null ? new PlaceholderView() : session.placeholders();
        boolean local = Bukkit.isOwnedByCurrentRegion(player);
        var snapshot = platform.snapshot();
        var settings = platform.settings();
        var format = settings.main().placeholders();
        if (quota) {
            var cached = view.position();
            if (!local && cached == null) { return Component.empty(); }
            UUID world = local ? player.getWorld().getUID() : cached.world();
            var limits = local ? platform.limits(player) : platform.limits(id, world, settings.tier(platform.sessions().tier(id)));
            return QuotaValues.value(key, limits, () -> view.usage(snapshot, id, world, limits), format.unlimited());
        }
        var at = local ? PlaceholderView.Position.of(player.getLocation(), player.locale()) : view.position();
        if (at == null) { return Component.empty(); }
        var values = new DomainValues(snapshot, id, at, format, settings.placeholderDate(), platform.names()::name);
        return prefix == null ? values.value(key) : values.rule(prefix, key.substring(prefix.length() + 1));
    }

    private Component global(String key) {
        return switch (key) {
            case "server" -> Component.text(platform.network().displayName(platform.settings().server()));
            case "server_id" -> Component.text(platform.settings().server().value());
            case "version" -> Component.text(version);
            case "server_domains" -> Component.text(platform.snapshot().localInWorldCount());
            case "network_domains" -> Component.text(platform.snapshot().networkInWorldCount());
            case "server_for_sale" -> Component.text(trades.market(platform.snapshot(), Instant.now()).sales());
            case "server_for_rent" -> Component.text(trades.market(platform.snapshot(), Instant.now()).rentals());
            default -> throw new IllegalArgumentException(key);
        };
    }

    static @Nullable String rulePrefix(String key) {
        if (key.startsWith("can_raw_")) { return "can_raw"; }
        if (key.startsWith("env_raw_")) { return "env_raw"; }
        if (key.startsWith("can_")) { return "can"; }
        if (key.startsWith("env_")) { return "env"; }
        return null;
    }

    Component render(@Nullable Player player, Component value) {
        if (player == null || value instanceof TextComponent && value.children().isEmpty()) { return value; }
        if (Bukkit.isOwnedByCurrentRegion(player)) { return platform.messages().render(player, value); }
        var session = platform.sessions().find(player.getUniqueId());
        var at = session == null ? null : session.placeholders().position();
        return at == null ? Component.empty() : GlobalTranslator.render(value, platform.messages().locale(player.getUniqueId(), at.locale()));
    }
}
