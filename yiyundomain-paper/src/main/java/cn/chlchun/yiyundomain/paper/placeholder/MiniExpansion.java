/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.placeholder;

import io.github.miniplaceholders.api.Expansion;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// `<yiyundomain_<名称>>`，以及 `<yiyundomain_can:build.break>`。
final class MiniExpansion {

    private MiniExpansion() {
    }

    static Runnable install(Placeholders values, YiyunDomainPlatform platform) {
        Expansion.Builder builder = Expansion.builder("yiyundomain").author("CHL_chun")
                .version(platform.plugin().getPluginMeta().getVersion());
        for (String key : Placeholders.keys()) {
            builder.audiencePlaceholder(Player.class, key, (player, _, _) -> tag(values, player, key));
            if (Placeholders.GLOBAL.contains(key)) {
                builder.globalPlaceholder(key, (_, _) -> tag(values, null, key));
            }
        }
        for (String prefix : Placeholders.RULES) {
            builder.audiencePlaceholder(Player.class, prefix, (player, arguments, _) ->
                    tag(values, player, prefix + "_" + arguments.popOr("需要填写规则名称").value()));
        }
        builder.audiencePlaceholder(Player.class, "addon", (player, arguments, _) ->
                tag(values, player, "addon_" + arguments.popOr("需要填写附属占位符名").value()));
        Expansion expansion = builder.build();
        expansion.register();
        return expansion::unregister;
    }

    private static @Nullable Tag tag(Placeholders values, @Nullable Player player, String key) {
        Component value = values.value(player, key);
        return value == null ? null : Tag.selfClosingInserting(values.render(player, value));
    }
}
