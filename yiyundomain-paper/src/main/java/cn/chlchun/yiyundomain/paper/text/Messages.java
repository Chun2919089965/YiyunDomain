/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.text;

import cn.chlchun.yiyundomain.paper.Schedulers;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.KnownKeys;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.minimessage.translation.MiniMessageTranslationStore;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.Translator;
import net.kyori.adventure.util.TriState;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

public final class Messages {

    private static final List<Locale> BUNDLED = List.of(Locale.US, Locale.SIMPLIFIED_CHINESE);

    private final ClassLoader resources;
    private final Path directory;
    private volatile java.util.function.Function<java.util.UUID, String> preference = _ -> "auto";
    private volatile Snapshot active;
    private final Translator source = new Translator() {
        @Override public Key name() { return active.store().name(); }
        @Override public TriState hasAnyTranslations() { return active.store().hasAnyTranslations(); }
        @Override public boolean canTranslate(String key, Locale locale) { return active.store().canTranslate(key, locale); }
        @Override public @Nullable MessageFormat translate(String key, Locale locale) {
            return active.store().translate(key, locale);
        }
        @Override public @Nullable Component translate(TranslatableComponent input, Locale locale) {
            return active.store().translate(input, locale);
        }
    };
    private boolean registered;
    private @Nullable Schedulers timers;

    public record Entry(String file, String template) { }

    public record Snapshot(MiniMessageTranslationStore store, Locale console, Map<String, Locale> languages,
                           Map<Locale, Map<String, Entry>> catalogs, Presentation presentation) {
        public Map<String, Entry> entries(Locale locale) {
            Locale fallback = locale.getLanguage().equals("en") ? Locale.US : locale.getLanguage().equals("zh")
                    ? Locale.SIMPLIFIED_CHINESE : console;
            var entries = new HashMap<>(catalogs.getOrDefault(fallback, catalogs.get(Locale.US)));
            entries.putAll(catalogs.getOrDefault(locale, Map.of()));
            return Map.copyOf(entries);
        }
    }

    public Messages(ClassLoader resources, Path directory) {
        this.resources = resources;
        this.directory = directory;
    }

    /// 加载或重新加载翻译。
    public void load(Locale consoleLocale) throws IOException {
        try {
            apply(prepare(consoleLocale, new ConfigFiles(directory, resources), null));
        } catch (ConfigException failure) {
            throw new IOException(failure.getMessage(), failure);
        }
    }

    public static Snapshot prepare(Locale consoleLocale, ConfigFiles files, @Nullable List<ConfigException> problems)
            throws IOException, ConfigException {
        Path directory = files.directory();
        Presentation presentation;
        try {
            presentation = Presentation.load(files);
        } catch (ConfigException invalid) {
            if (problems == null) { throw files.locate(invalid); }
            problems.add(files.locate(invalid));
            presentation = new Presentation(files.loadBundled("config.yml").node("presentation"));
        }
        Map<Locale, Map<String, Entry>> catalogs = new HashMap<>();
        MiniMessageTranslationStore loaded = MiniMessageTranslationStore.create(Key.key("yiyundomain", "messages"));
        loaded.defaultLocale(consoleLocale.getLanguage().equals("zh") ? Locale.SIMPLIFIED_CHINESE : Locale.US);
        Map<String, Locale> available = new HashMap<>();
        List<Locale> locales = new ArrayList<>(BUNDLED);
        for (String folder : List.of("lang", "ui/locales")) {
            Path path;
            try {
                path = files.checkedPath(folder);
            } catch (ConfigException invalid) {
                if (problems == null) { throw invalid; }
                problems.add(invalid);
                continue;
            }
            if (!Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { continue; }
            try (var children = Files.list(path)) {
                for (var child : children.filter(item -> Files.isDirectory(item, java.nio.file.LinkOption.NOFOLLOW_LINKS)).toList()) {
                    String name = child.getFileName().toString();
                    if (!name.matches("[a-z]{2,3}_[A-Z]{2}")) { continue; }
                    Locale locale = Locale.forLanguageTag(name.replace('_', '-'));
                    if (!locales.contains(locale)) { locales.add(locale); }
                }
            }
        }
        List<String> modules = files.bundled("lang/index.txt");
        for (Locale locale : locales) {
            Map<String, String> texts = new HashMap<>();
            Map<String, Entry> entries = new HashMap<>();
            for (String module : modules) {
                String file = "lang/" + locale + "/" + module + ".yml";
                if (!files.isBundled(file) && !Files.isRegularFile(directory.resolve(file))) { continue; }
                Map<String, String> section;
                try {
                    section = TextCatalog.read(file, files.load(file, KnownKeys.of("messages")).node("messages"));
                } catch (ConfigException invalid) {
                    if (problems == null) { throw files.locate(invalid); }
                    problems.add(files.locate(invalid));
                    if (!files.isBundled(file)) { continue; }
                    section = TextCatalog.read(file, files.loadBundled(file).node("messages"));
                }
                for (var entry : section.entrySet()) {
                    String key = "yiyundomain." + entry.getKey();
                    entries.putIfAbsent(entry.getKey(), new Entry(file, entry.getValue()));
                    if (texts.putIfAbsent(key, entry.getValue()) != null) {
                        var duplicate = new ConfigException(file, entry.getKey(), "多个语言模块定义了同一条消息");
                        if (problems == null) { throw duplicate; }
                        problems.add(duplicate);
                    }
                }
            }
            loaded.registerAll(locale, texts);
            catalogs.put(locale, Map.copyOf(entries));
            available.put(locale.toString(), locale);
            if (BUNDLED.contains(locale)) { loaded.registerAll(Locale.of(locale.getLanguage()), texts); }
        }
        return new Snapshot(loaded, consoleLocale, Map.copyOf(available), Map.copyOf(catalogs), presentation);
    }

    public synchronized void apply(Snapshot snapshot) {
        active = snapshot;
        if (!registered) {
            registered = GlobalTranslator.translator().addSource(source);
        }
    }

    public Snapshot snapshot() { return active; }
    public void timers(Schedulers timers) { this.timers = timers; }
    public void forget(java.util.UUID player) { active.presentation().forget(player); }

    public void preferences(java.util.function.Function<java.util.UUID, String> source) { preference = source; }

    public List<String> languages() {
        return java.util.stream.Stream.concat(java.util.stream.Stream.of("auto"), active.languages().keySet().stream().sorted()).toList();
    }

    public Locale locale(Player player) {
        return locale(player.getUniqueId(), player.locale());
    }

    public Locale locale(java.util.UUID player, Locale client) {
        return active.languages().getOrDefault(preference.apply(player), client);
    }

    public synchronized void unload() {
        if (registered) {
            GlobalTranslator.translator().removeSource(source);
            registered = false;
        }
    }

    /// 接收者的语言下的纯文本，用于比较玩家输入的名称。
    public String plain(Audience to, Component component) {
        return PlainTextComponentSerializer.plainText().serialize(render(to, component));
    }

    /// 可翻译的文本。参数用 [#arg] 构造，在翻译里写作 `<名称>`。
    public static Component text(String key, ComponentLike... arguments) {
        return Component.translatable("yiyundomain." + key, arguments);
    }

    public static ComponentLike arg(String name, Object value) {
        return Argument.component(name, value instanceof ComponentLike component ? component
                : Component.text(String.valueOf(value)));
    }

    /// 聊天栏里的按钮，点击后执行命令。
    public static Component button(String key, String command) {
        return text(key).clickEvent(ClickEvent.runCommand(command));
    }

    /// 渲染成接收者的语言。数据包里的文本（例如文字展示实体）不会自动翻译，要先调用它。
    public Component render(Audience audience, Component component) {
        return GlobalTranslator.render(component, audience instanceof Player player ? locale(player) : active.console());
    }

    public void send(CommandSender receiver, String key, ComponentLike... arguments) {
        if (key.startsWith("failure.")) {
            fail(receiver, text(key, arguments));
        } else {
            send(receiver, text(key, arguments));
        }
    }

    /// 失败原因：前面加上统一的 ✘。
    public void fail(CommandSender receiver, Component reason) {
        send(receiver, text("failure.line", arg("reason", reason)));
    }

    /// 带前缀的聊天消息。
    public void send(CommandSender receiver, Component message) {
        active.presentation().send(this, receiver, message, true, Presentation.Channel.CHAT, timers);
    }

    /// 不带前缀，用于多行内容。
    public void line(CommandSender receiver, Component message) {
        active.presentation().send(this, receiver, message, false, Presentation.Channel.CHAT, timers);
    }

    public void actionBar(Player player, Component message) {
        active.presentation().send(this, player, message, false, Presentation.Channel.ACTIONBAR, timers);
    }
}
