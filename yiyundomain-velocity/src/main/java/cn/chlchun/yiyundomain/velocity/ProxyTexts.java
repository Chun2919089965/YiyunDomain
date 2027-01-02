/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.velocity;

import cn.chlchun.yiyundomain.core.config.BlockYaml;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import java.io.IOException;
import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.minimessage.translation.MiniMessageTranslationStore;
import net.kyori.adventure.translation.GlobalTranslator;

/// 代理端的翻译。玩家按客户端语言显示，控制台用配置的语言。
final class ProxyTexts {

    private static final String PREFIX = "yiyundomain.proxy.";

    private final MiniMessageTranslationStore store = MiniMessageTranslationStore.create(Key.key("yiyundomain", "proxy"));
    private final Locale console;

    ProxyTexts(Locale console, Path directory) throws IOException {
        this.console = console;
        store.defaultLocale(console);
        Path folder = directory.resolve("lang");
        if (Files.isSymbolicLink(folder)) { throw new IOException("lang 不能是符号链接"); }
        Files.createDirectories(folder);
        for (Locale locale : new Locale[] {Locale.US, Locale.SIMPLIFIED_CHINESE}) {
            String defaults = bundled(locale);
            Path file = folder.resolve(locale + ".yml");
            if (Files.isSymbolicLink(file)) { throw new IOException("语言包不能是符号链接: " + file); }
            if (Files.notExists(file)) { Files.writeString(file, defaults, java.nio.file.StandardOpenOption.CREATE_NEW); }
            Map<String, String> texts = parse(defaults);
            texts.putAll(load(file));
            store.registerAll(locale, texts);
            // 同一语言的其他地区（例如 zh_TW、en_GB）也使用它。
            store.registerAll(Locale.of(locale.getLanguage()), texts);
        }
        try (var files = Files.list(folder)) {
            for (Path file : files.filter(path -> Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)).toList()) {
                String name = file.getFileName().toString();
                if (!name.matches("[a-z]{2,3}_[A-Z]{2}\\.yml") || name.equals("zh_CN.yml") || name.equals("en_US.yml")) { continue; }
                store.registerAll(Locale.forLanguageTag(name.substring(0, name.length() - 4).replace('_', '-')), load(file));
            }
        }
        GlobalTranslator.translator().addSource(store);
    }

    static String bundled(Locale locale) throws IOException {
        try (var input = Objects.requireNonNull(ProxyTexts.class.getResourceAsStream("/velocity/" + locale + ".yml"))) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static Map<String, String> load(Path file) throws IOException {
        String original = Files.readString(file);
        var values = parse(original);
        String expanded = BlockYaml.expand(original);
        if (!expanded.equals(original) && values.equals(parse(expanded))) {
            ProxyConfig.replace(file, original, expanded, file.getFileName() + "-format-");
        }
        return values;
    }

    static Map<String, String> parse(String source) throws IOException {
        var root = YamlConfigurationLoader.builder().source(() -> new BufferedReader(new StringReader(source))).build().load();
        if (!root.node("schema-version").getString("1").equals("1") || !root.node("messages").isMap()) {
            throw new IOException("语言文件应使用 schema-version: 1 和 messages 映射");
        }
        Map<String, String> values = new HashMap<>();
        for (var entry : root.node("messages").childrenMap().entrySet()) {
            if (!(entry.getValue().rawScalar() instanceof String text)) { throw new IOException("无效语言条目: " + entry.getKey()); }
            values.put(PREFIX + entry.getKey(), text);
        }
        return values;
    }

    void close() {
        GlobalTranslator.translator().removeSource(store);
    }

    static Component text(String key, ComponentLike... arguments) {
        return Component.translatable(PREFIX + key, arguments);
    }

    static ComponentLike arg(String name, Object value) {
        return Argument.component(name, value instanceof ComponentLike component ? component : Component.text(String.valueOf(value)));
    }

    Locale locale(CommandSource source) {
        Locale chosen = source instanceof Player player ? player.getEffectiveLocale() : console;
        return chosen == null ? console : chosen;
    }

    /// 带前缀的消息。
    void send(CommandSource source, String key, ComponentLike... arguments) {
        line(source, text("prefix").append(text(key, arguments)));
    }

    void line(CommandSource source, Component message) {
        source.sendMessage(GlobalTranslator.render(message, locale(source)));
    }
}
