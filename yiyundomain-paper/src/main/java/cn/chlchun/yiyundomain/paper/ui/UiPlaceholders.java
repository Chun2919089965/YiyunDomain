package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;

final class UiPlaceholders {
    private UiPlaceholders() { }

    static TagResolver forPlayer(YiyunDomainPlatform platform, Player player) {
        Map<String, Component> cache = new HashMap<>();
        return TagResolver.builder()
                .resolver(TagResolver.resolver("addon", (arguments, context) -> {
                    if (!arguments.hasNext()) { return Tag.selfClosingInserting(Component.empty()); }
                    String key = arguments.pop().value();
                    Component value = cache.computeIfAbsent("addon:" + key, _ -> Objects.requireNonNullElse(
                            platform.extensions().placeholder(player.getUniqueId(), key), Component.empty()));
                    return Tag.selfClosingInserting(Texts.inert(value));
                }))
                .resolver(TagResolver.resolver("papi", (arguments, context) -> {
                    if (!arguments.hasNext()) { return Tag.selfClosingInserting(Component.empty()); }
                    String key = arguments.pop().value();
                    return Tag.selfClosingInserting(cache.computeIfAbsent("papi:" + key, _ -> papi(player, key)));
                })).build();
    }

    private static Component papi(Player player, String key) {
        if (!key.matches("[a-zA-Z0-9_.:-]{1,128}") || !player.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return Component.empty();
        }
        try {
            return Texts.inert(Component.text(me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, "%" + key + "%")));
        } catch (RuntimeException | LinkageError failure) {
            return Component.empty();
        }
    }
}
