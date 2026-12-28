/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.KnownKeys;
import cn.chlchun.yiyundomain.paper.text.TextCatalog;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

public record UiConfig(ChestTheme chestTheme, DialogTheme dialogTheme, Map<Locale, Pack<ChestLayout>> chests,
                       Map<Locale, Pack<DialogLayout>> dialogs) {

    private static final String DEFAULT = "_default";
    private static final String THEME = "theme";

    public UiConfig {
        chests = Map.copyOf(chests);
        dialogs = Map.copyOf(dialogs);
    }

    /// 重新加载时用：任何一个文件有错误都失败，继续使用原来的界面。
    public static UiConfig load(ConfigFiles files) throws ConfigException {
        return load(files, problem -> {
            throw problem;
        });
    }

    /// 启动时用：有错误的文件改用自带的那一份。界面写错不能让领地失去保护。
    ///
    /// @param problems 收集每个文件的错误
    public static UiConfig load(ConfigFiles files, List<ConfigException> problems) throws ConfigException {
        return load(files, problems::add);
    }

    private static UiConfig load(ConfigFiles files, Problems problems) throws ConfigException {
        var chest = theme(files, problems, "ui/chest/theme.yml", "items", ChestTheme.keys(files.loadBundled("ui/chest/theme.yml")), ChestTheme::load);
        var dialog = theme(files, problems, "ui/dialog/theme.yml", "buttons",
                DialogLayout.withButtons(KnownKeys.of(files.loadBundled("ui/dialog/theme.yml"))), DialogTheme::load);
        Map<Locale, Map<String, String>> common = new HashMap<>();
        common.put(Locale.ROOT, Objects.requireNonNull(read(files, problems, "ui/common.yml", KnownKeys.of("texts"), UiConfig::texts)));
        Set<String> languages = new TreeSet<>(Set.of("en_US"));
        try {
            Path folder = files.checkedPath("ui/locales");
            if (Files.isDirectory(folder)) {
                try (var children = Files.list(folder)) {
                    children.filter(path -> Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                            .map(path -> path.getFileName().toString()).filter(name -> name.matches("[a-z]{2,3}_[A-Z]{2}"))
                            .forEach(languages::add);
                }
            }
        } catch (IOException error) {
            problems.report(new ConfigException("ui/locales", "", error.getMessage()));
        } catch (ConfigException error) {
            problems.report(error);
        }
        for (String name : languages) {
            String file = "ui/locales/" + name + "/common.yml";
            var overrides = exists(files, file) ? read(files, problems, file, KnownKeys.of("texts"), UiConfig::texts) : null;
            common.put(Locale.forLanguageTag(name.replace('_', '-')), overrides == null ? Map.of() : overrides);
        }
        var dialogKeys = DialogLayout.withButtons(KnownKeys.of(files.loadBundled("ui/dialog/_default.yml"))
                .with("title", KnownKeys.ANY).with("texts", KnownKeys.ANY).with("inputs", KnownKeys.ANY));
        return new UiConfig(chest.value(), dialog.value(),
                packs(files, problems, common, "chest", "items", chest.components(), ChestLayout.KEYS,
                        (file, node) -> ChestLayout.load(file, node, chest.value())),
                packs(files, problems, common, "dialog", "buttons", dialog.components(), dialogKeys, DialogLayout::load));
    }

    private static boolean exists(ConfigFiles files, String file) {
        return files.isBundled(file) || Files.isRegularFile(files.directory().resolve(file));
    }

    private static Map<String, String> texts(String file, ConfigurationNode root) throws ConfigException {
        return TextCatalog.read(file, root.node("texts"));
    }

    private record Style<T>(T value, ConfigurationNode components) { }

    private static <T> Style<T> theme(ConfigFiles files, Problems problems, String file, String items, KnownKeys keys,
                                      Reader<T> reader) throws ConfigException {
        return Objects.requireNonNull(read(files, problems, file, keys.with("components", KnownKeys.ANY), (name, root) -> {
            var components = root.node("components");
            UiTemplates.inherit(name, components, components);
            UiTemplates.inherit(name, root.node(items), components);
            return new Style<>(reader.read(name, root), components);
        }));
    }

    record Pack<T>(Map<String, T> layouts, Map<String, UiTexts> translations, Map<String, List<ExtraButton>> extras) {
        T layout(String page) { return layouts.getOrDefault(page, Objects.requireNonNull(layouts.get(DEFAULT))); }
        UiTexts texts(String page) { return translations.getOrDefault(page, Objects.requireNonNull(translations.get(DEFAULT))); }
        Screen decorate(Screen screen) { return ExtraButton.append(screen, extras.getOrDefault(screen.id(), List.of())); }
    }

    private record Definition<T>(T layout, ConfigurationNode root, Map<String, String> texts, List<ExtraButton> extras) { }

    private static <T> Definition<T> definition(String file, String page, ConfigurationNode root, String items,
                                                ConfigurationNode components, Reader<T> parser) throws ConfigException {
        UiTemplates.inherit(file, root.node(items), components);
        if (items.equals("buttons")) { UiTemplates.inherit(file, root.node("inputs"), components); }
        T layout = parser.read(file, root);
        if (Screen.requiresSummary(page) && layout instanceof ChestLayout chest && chest.slots(ChestLayout.INFO) == 0) {
            throw new ConfigException(file, "layout", "涉及费用或确认的页面必须保留 i 信息格");
        }
        if (page.equals("confirm") && ChestLayout.hidden(root).contains("confirm")) {
            throw new ConfigException(file, "hidden", "不能隐藏确认按钮");
        }
        return new Definition<>(layout, root, texts(file, root), ExtraButton.load(file, root.node("extras")));
    }

    private static <T> Map<Locale, Pack<T>> packs(ConfigFiles files, Problems problems, Map<Locale, Map<String, String>> common,
            String kind, String items, ConfigurationNode components, KnownKeys keys, Reader<T> parser) throws ConfigException {
        Map<String, Definition<T>> defaults = new HashMap<>();
        KnownKeys pageKeys = keys.with("extras", KnownKeys.ANY);
        Set<String> pages = pages(files, kind, problems);
        pages.remove(DEFAULT);
        for (String page : java.util.stream.Stream.concat(java.util.stream.Stream.of(DEFAULT), pages.stream()).toList()) {
            String path = "ui/" + kind + "/" + page + ".yml";
            Definition<T> definition = read(files, problems, path, pageKeys, (file, root) -> {
                if (kind.equals("dialog") && !page.equals(DEFAULT)) { ConfigFiles.fill(root, defaults.get(DEFAULT).root()); }
                if (kind.equals("chest") && !page.equals(DEFAULT) && root.node("layout").virtual()) {
                    ConfigFiles.fill(root, defaults.get(DEFAULT).root());
                }
                return definition(file, page, root, items, components, parser);
            });
            if (definition != null) { defaults.put(page, definition); }
        }
        Map<Locale, Pack<T>> packs = new HashMap<>();
        for (var language : common.entrySet()) {
            Map<String, String> shared = new HashMap<>(common.get(Locale.ROOT));
            shared.putAll(language.getValue());
            Map<String, T> layouts = new HashMap<>();
            Map<String, List<ExtraButton>> extras = new HashMap<>();
            Map<String, Map<String, String>> local = new HashMap<>();
            for (var entry : defaults.entrySet()) {
                String page = entry.getKey();
                Definition<T> definition = entry.getValue();
                String path = "ui/locales/" + language.getKey() + "/" + kind + "/" + page + ".yml";
                if (!language.getKey().equals(Locale.ROOT) && exists(files, path)) {
                    Definition<T> localized = read(files, problems, path, pageKeys, (file, node) -> {
                        ConfigFiles.fill(node, entry.getValue().root());
                        return definition(file, page, node, items, components, parser);
                    });
                    if (localized != null) { definition = localized; }
                }
                layouts.put(page, definition.layout());
                extras.put(page, definition.extras());
                local.put(page, definition.texts());
                definition.texts().forEach((key, value) -> {
                    if (key.startsWith("ui." + page + ".") || page.equals(DEFAULT)) { shared.put(key, value); }
                });
            }
            Map<String, UiTexts> translations = new HashMap<>();
            Map<String, String> dictionary = Map.copyOf(shared);
            local.forEach((page, values) -> translations.put(page, new UiTexts(values, dictionary)));
            packs.put(language.getKey(), new Pack<>(Map.copyOf(layouts), Map.copyOf(translations), Map.copyOf(extras)));
        }
        return packs;
    }

    @FunctionalInterface
    private interface Problems {
        void report(ConfigException problem) throws ConfigException;
    }

    @FunctionalInterface
    private interface Reader<T> {
        T read(String file, ConfigurationNode node) throws ConfigException;
    }

    /// @return 服主自己新增的文件有错误时为空，这个页面使用 `_default.yml`
    private static <T> @Nullable T read(ConfigFiles files, Problems problems, String file, KnownKeys keys, Reader<T> reader) throws ConfigException {
        try {
            return reader.read(file, files.load(file, keys));
        } catch (ConfigException problem) {
            problems.report(files.locate(problem));
            return files.isBundled(file) ? reader.read(file, files.loadBundled(file)) : null;
        }
    }

    /// 写出页面的布局文件，已经有的不会覆盖。
    ///
    /// @return 写出的文件
    public static List<String> export(ConfigFiles files, String page, boolean chest, boolean dialog) throws ConfigException {
        if (!page.matches("[a-z0-9_.-]+") || page.contains("..")) { throw new ConfigException("ui", page, "无效的页面 ID"); }
        List<String> written = new ArrayList<>();
        for (String kind : List.of("chest", "dialog")) {
            String file = "ui/" + kind + "/" + page + ".yml";
            if ((kind.equals("chest") ? chest : dialog) && files.export(file, """
                    # 各项的含义见 _default.yml，没有写的项用那里的值。预览：/yd ui preview %s %s
                    schema-version: 1
                    """.formatted(page, kind))) {
                written.add(file);
            }
        }
        return written;
    }

    /// 自带的布局，加上服主新增的文件。
    private static Set<String> pages(ConfigFiles files, String kind, Problems problems) throws ConfigException {
        Set<String> pages = new TreeSet<>(files.bundled("ui/" + kind + "/index.txt"));
        Path directory;
        try {
            directory = files.checkedPath("ui/" + kind);
        } catch (ConfigException error) {
            problems.report(error);
            return pages;
        }
        if (Files.isDirectory(directory)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.yml")) {
                for (Path path : stream) {
                    String name = path.getFileName().toString();
                    pages.add(name.substring(0, name.length() - 4));
                }
            } catch (IOException e) {
                problems.report(new ConfigException("ui/" + kind, "", e.getMessage()));
            }
        }
        pages.remove(THEME);
        return pages;
    }

    Theme theme(boolean chest) {
        return chest ? chestTheme.base() : dialogTheme.base();
    }

    ChestLayout chest(String page) {
        return chests.get(Locale.ROOT).layout(page);
    }

    DialogLayout dialog(String page) {
        return dialogs.get(Locale.ROOT).layout(page);
    }

    private Locale match(Locale locale) {
        if (chests.containsKey(locale)) { return locale; }
        return locale.getLanguage().equals("en") ? Locale.US : Locale.ROOT;
    }

    Pack<ChestLayout> chest(Locale locale) { return chests.get(match(locale)); }
    Pack<DialogLayout> dialog(Locale locale) { return dialogs.get(match(locale)); }

    UiTexts texts(boolean chest, String page, Locale locale) {
        return chest ? chest(locale).texts(page) : dialog(locale).texts(page);
    }
}
