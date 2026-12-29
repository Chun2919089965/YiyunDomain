/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.placeholder;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.Settings;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 占位符的取值。PlaceholderAPI 和 MiniPlaceholders 共用。
///
/// 全部来自快照和内存，任何线程上都可以调用，也适合每秒刷新的计分板。
public final class Placeholders {

    /// 玩家所在位置的领地；不在领地里时为空文本。
    private static final Map<String, BiFunction<Placeholders, Domain, Component>> HERE = Map.of(
            "domain", (_, domain) -> Texts.domain(domain),
            "owner", (self, domain) -> Component.text(self.platform.names().name(domain.owner())),
            "size", (_, domain) -> Texts.size(domain.shape()),
            "state", (_, domain) -> text("state." + domain.state().name().toLowerCase(Locale.ROOT)),
            "members", (self, domain) -> {
                DomainRecord record = self.platform.snapshot().record(domain.id());
                return Component.text(record == null ? 0 : record.residents().size());
            });

    /// 玩家自己的数据。
    private static final List<String> OWN = List.of("role", "owned", "owned_limit", "area", "area_limit", "inbox", "server");
    /// `can_<flag>`：玩家在所在位置能不能做这件事。
    static final String CAN = "can_";

    private final YiyunDomainPlatform platform;

    public Placeholders(YiyunDomainPlatform platform) {
        this.platform = platform;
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
        return Stream.concat(HERE.keySet().stream(), OWN.stream()).sorted().toList();
    }

    /// @return 没有这个占位符时为空
    @Nullable Component value(Player player, String key) {
        if (key.startsWith("addon_")) {
            return platform.extensions().placeholder(player.getUniqueId(), key.substring(6));
        }
        Location at = player.getLocation();
        DomainSnapshot snapshot = platform.snapshot();
        UUID id = player.getUniqueId();
        UUID world = player.getWorld().getUID();
        Domain here = snapshot.at(world, at.getBlockX(), at.getBlockY(), at.getBlockZ());
        BiFunction<Placeholders, Domain, Component> field = HERE.get(key);
        if (field != null) {
            return here == null ? Component.empty() : field.apply(this, here);
        }
        if (key.startsWith(CAN)) {
            return can(snapshot, id, at, key.substring(CAN.length()));
        }
        LimitProfile limits = platform.limits(player);
        return switch (key) {
            case "role" -> here == null ? Component.empty()
                    : text("role." + Role.of(snapshot, here, id).name().toLowerCase(Locale.ROOT));
            case "owned" -> Component.text(DomainRules.countDomains(snapshot, id, world, limits));
            case "owned_limit" -> limit(limits.maxDomains(), Integer.MAX_VALUE);
            case "area" -> Component.text(DomainRules.usedArea(snapshot, id, limits));
            case "area_limit" -> limit(limits.areaBudget(), Long.MAX_VALUE);
            case "inbox" -> Component.text(platform.writer().mailbox().attention(id).size());
            case "server" -> Component.text(platform.network().displayName(platform.settings().server()));
            default -> null;
        };
    }

    private static Component limit(long value, long unlimited) {
        return Component.text(value == unlimited ? "∞" : String.valueOf(value));
    }

    private static @Nullable Component can(DomainSnapshot snapshot, UUID player, Location at, String flag) {
        FlagKey key = Settings.parseFlag(flag);
        if (key == null || !snapshot.flags().keys().contains(key) || snapshot.flags().kind(snapshot.flags().requireId(key)) != FlagKind.PRIVILEGE) {
            return null;
        }
        boolean allowed = snapshot.checkPrivilege(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), player,
                snapshot.flags().requireId(key));
        return text(allowed ? "value.allow" : "value.deny");
    }

    Component render(Player player, Component value) {
        return platform.messages().render(player, value);
    }
}
