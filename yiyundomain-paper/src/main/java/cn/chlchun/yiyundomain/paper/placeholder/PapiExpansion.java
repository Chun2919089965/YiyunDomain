/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.placeholder;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// `%yiyundomain_<名称>%`。
final class PapiExpansion extends PlaceholderExpansion {

    private final Placeholders values;
    private final String version;

    private PapiExpansion(Placeholders values, String version) {
        this.values = values;
        this.version = version;
    }

    static Runnable install(Placeholders values, YiyunDomainPlatform platform) {
        PapiExpansion expansion = new PapiExpansion(values, platform.plugin().getPluginMeta().getVersion());
        if (!expansion.register()) { throw new IllegalStateException("PlaceholderAPI 未接受 yiyundomain 扩展"); }
        return expansion::unregister;
    }

    @Override
    public String getIdentifier() {
        return "yiyundomain";
    }

    @Override
    public String getAuthor() {
        return "CHL_chun";
    }

    @Override
    public String getVersion() {
        return version;
    }

    /// PlaceholderAPI 重载时不注销。
    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public List<String> getPlaceholders() {
        return Placeholders.keys().stream().map(key -> "%yiyundomain_" + key + "%").toList();
    }

    @Override
    public @Nullable String onPlaceholderRequest(@Nullable Player player, String key) {
        if (player == null) {
            return "";
        }
        Component value = values.value(player, key);
        return value == null ? null : LegacyComponentSerializer.legacySection().serialize(values.render(player, value));
    }
}
