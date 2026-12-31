package cn.chlchun.yiyundomain.paper.text;

import cn.chlchun.yiyundomain.paper.Schedulers;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.KnownKeys;
import java.time.Duration;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.TitlePart;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

final class Presentation {
    enum Channel { NATIVE, CHAT, ACTIONBAR, TITLE, SUBTITLE, BOSSBAR }

    record Rule(boolean enabled, Set<Channel> channels, @Nullable Boolean prefix, long cooldown,
                int stay, Title.Times times, @Nullable Sound sound) { }

    private static final String FILE = "config.yml";
    private static final KnownKeys RULE = KnownKeys.of("style", "enabled", "channel", "channels", "prefix", "cooldown-ms",
            "stay-ticks", "fade-in-ticks", "fade-out-ticks", "sound", "volume", "pitch");
    private final Rule defaults;
    private final Map<String, Rule> groups = new HashMap<>();
    private final Map<String, Rule> messages = new HashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();

    static Presentation load(ConfigFiles files) throws ConfigException {
        var section = files.mainSection("presentation");
        files.validateSection(section, KnownKeys.of().with("defaults", RULE)
                .with("styles", KnownKeys.each(RULE)).with("groups", KnownKeys.each(RULE)).with("messages", KnownKeys.each(RULE)));
        return new Presentation(section);
    }

    Presentation(ConfigurationNode root) throws ConfigException {
        for (String section : java.util.List.of("defaults", "groups", "messages")) {
            if (!root.node(section).isMap()) { throw new ConfigException(FILE, "presentation." + section, "必须是映射"); }
        }
        var base = root.node("defaults");
        var styles = root.node("styles");
        if (!styles.virtual() && !styles.isMap()) { throw new ConfigException(FILE, "presentation.styles", "须按样式名分行填写"); }
        for (var style : styles.childrenMap().values()) {
            if (!style.node("style").virtual()) { throw new ConfigException(FILE, ConfigFiles.path(style), "样式不能嵌套引用"); }
            var sample = style.copy();
            inherit(sample, base);
            parse(sample);
        }
        applyStyle(base, styles);
        defaults = parse(base);
        for (var entry : root.node("groups").childrenMap().entrySet()) {
            applyStyle(entry.getValue(), styles);
            inherit(entry.getValue(), base);
            groups.put(entry.getKey().toString(), parse(entry.getValue()));
        }
        for (var entry : root.node("messages").childrenMap().entrySet()) {
            String key = entry.getKey().toString();
            var parent = root.node("groups", group(key));
            applyStyle(entry.getValue(), styles);
            inherit(entry.getValue(), parent.virtual() ? base : parent);
            messages.put(key, parse(entry.getValue()));
        }
    }

    private static void applyStyle(ConfigurationNode node, ConfigurationNode styles) throws ConfigException {
        if (node.node("style").virtual()) { return; }
        var style = styles.node(node.node("style").getString(""));
        if (!style.isMap()) { throw new ConfigException(FILE, ConfigFiles.path(node.node("style")), "没有此投递样式"); }
        inherit(node, style);
    }

    private static String group(String key) {
        int dot = key.indexOf('.');
        return dot < 0 ? key : key.substring(0, dot);
    }

    private static void inherit(ConfigurationNode node, ConfigurationNode base) throws ConfigException {
        if (!node.isMap()) { throw new ConfigException(FILE, ConfigFiles.path(node), "发送规则必须是映射"); }
        boolean own = !node.node("channel").virtual() || !node.node("channels").virtual();
        base.childrenMap().forEach((key, value) -> {
            if (!own || !key.equals("channel") && !key.equals("channels")) { ConfigFiles.fill(node.node(key), value); }
        });
    }

    private static int integer(ConfigurationNode node, String key, int low, int high) throws ConfigException {
        return cn.chlchun.yiyundomain.paper.config.Durations.read(FILE, node.node(key), key.endsWith("ticks") ? 50 : 1, low, high);
    }

    private static Rule parse(ConfigurationNode node) throws ConfigException {
        for (String option : java.util.List.of("enabled", "prefix")) {
            var value = node.node(option);
            if (!value.virtual() && !(value.rawScalar() instanceof Boolean)) {
                throw new ConfigException(FILE, ConfigFiles.path(value), "必须是 true 或 false");
            }
        }
        var channels = EnumSet.noneOf(Channel.class);
        var multiple = node.node("channels");
        if (!multiple.virtual() && !node.node("channel").virtual()) {
            throw new ConfigException(FILE, ConfigFiles.path(node), "channel 和 channels 只能填写一项");
        }
        try {
            if (multiple.virtual()) { channels.add(Channel.valueOf(node.node("channel").getString("native").toUpperCase(Locale.ROOT))); }
            else { multiple.childrenList().forEach(value -> channels.add(Channel.valueOf(value.getString("").toUpperCase(Locale.ROOT)))); }
            if (channels.isEmpty()) { throw new IllegalArgumentException(); }
        } catch (IllegalArgumentException invalid) {
            throw new ConfigException(FILE, ConfigFiles.path(node), "未知或空的消息投递渠道");
        }
        int stay = integer(node, "stay-ticks", 1, 1200);
        var times = Title.Times.times(Duration.ofMillis(integer(node, "fade-in-ticks", 0, 1200) * 50L), Duration.ofMillis(stay * 50L),
                Duration.ofMillis(integer(node, "fade-out-ticks", 0, 1200) * 50L));
        String sound = node.node("sound").getString("");
        float volume = node.node("volume").getFloat(1);
        float pitch = node.node("pitch").getFloat(1);
        if (!sound.isEmpty() && !Key.parseable(sound) || !(volume >= 0 && volume <= 4 && pitch >= 0.5 && pitch <= 2)) {
            throw new ConfigException(FILE, ConfigFiles.path(node), "音效名、音量或音调无效");
        }
        return new Rule(node.node("enabled").getBoolean(true), Set.copyOf(channels),
                node.node("prefix").virtual() ? null : node.node("prefix").getBoolean(), integer(node, "cooldown-ms", 0, 3600000),
                stay, times, sound.isEmpty() ? null : Sound.sound(Key.key(sound), Sound.Source.MASTER, volume, pitch));
    }

    Rule rule(String key) { return messages.getOrDefault(key, groups.getOrDefault(group(key), defaults)); }

    void forget(UUID player) { cooldowns.remove(player); }

    void send(Messages translator, CommandSender receiver, Component message, boolean prefix, Channel original, @Nullable Schedulers timers) {
        if (!(receiver instanceof Player player) || !(message instanceof TranslatableComponent translated)
                || !translated.key().startsWith("yiyundomain.")) {
            Component rendered = translator.render(receiver, prefix ? Messages.text("prefix").append(message) : message);
            if (original == Channel.ACTIONBAR) { receiver.sendActionBar(rendered); } else { receiver.sendMessage(rendered); }
            return;
        }
        String key = translated.key().substring("yiyundomain.".length());
        Rule rule = rule(key);
        boolean important = switch (group(key)) {
            case "failure", "delete", "notice", "refund", "admin", "ops", "lang", "trade", "economy", "confirm" -> true;
            default -> key.contains("confirm") || message.clickEvent() != null || original == Channel.CHAT && !message.children().isEmpty();
        };
        if (!rule.enabled()) {
            if (!important) { return; }
            Component rendered = translator.render(player, message);
            if (original == Channel.ACTIONBAR) { player.sendActionBar(rendered); }
            else { player.sendMessage(prefix ? translator.render(player, Messages.text("prefix")).append(rendered) : rendered); }
            return;
        }
        if (rule.cooldown() > 0 && !important) {
            var last = cooldowns.computeIfAbsent(player.getUniqueId(), _ -> new ConcurrentHashMap<>());
            long now = System.nanoTime();
            Long previous = last.get(key);
            if (previous != null && now - previous < rule.cooldown() * 1_000_000L) { return; }
            last.put(key, now);
        }
        var channels = EnumSet.copyOf(rule.channels());
        if (channels.remove(Channel.NATIVE)) { channels.add(original); }
        if (important && original == Channel.CHAT) { channels.add(Channel.CHAT); }
        Component rendered = translator.render(player, message);
        if (channels.contains(Channel.CHAT)) {
            player.sendMessage((rule.prefix() == null ? prefix : rule.prefix())
                    ? translator.render(player, Messages.text("prefix")).append(rendered) : rendered);
        }
        if (channels.contains(Channel.ACTIONBAR)) { player.sendActionBar(rendered); }
        if (channels.contains(Channel.TITLE) || channels.contains(Channel.SUBTITLE)) {
            player.sendTitlePart(TitlePart.TIMES, rule.times());
            if (channels.contains(Channel.SUBTITLE)) { player.sendTitlePart(TitlePart.SUBTITLE, rendered); }
            player.sendTitlePart(TitlePart.TITLE, channels.contains(Channel.TITLE) ? rendered : Component.empty());
        }
        if (channels.contains(Channel.BOSSBAR) && timers != null) {
            BossBar bar = BossBar.bossBar(rendered, 1, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
            player.showBossBar(bar);
            timers.entityLater(player, rule.stay(), () -> player.hideBossBar(bar));
        }
        if (rule.sound() != null) { player.playSound(rule.sound(), Sound.Emitter.self()); }
    }
}
