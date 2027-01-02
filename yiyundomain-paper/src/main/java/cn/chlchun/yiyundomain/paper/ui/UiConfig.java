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
        Set<Locale> locales = new java.util.LinkedHashSet<>();
        locales.add(Locale.ROOT);
        for (String name : languages) { locales.add(Locale.forLanguageTag(name.replace('_', '-'))); }
        Map<String, DialogContract> contracts = new HashMap<>();
        return new UiConfig(chest.value(), dialog.value(),
                packs(files, problems, locales, "chest", ChestLayout.KEYS, (file, page, node, pages) -> {
                    UiTemplates.check(files, file, node);
                    UiTemplates.inherit(file, node.node("items"), chest.components());
                    for (var variant : node.node("variants").childrenMap().values()) {
                        UiTemplates.inherit(file, variant.node("items"), chest.components());
                    }
                    var layout = ChestLayout.load(file, node, chest.value());
                    validateChest(file, page, layout, pages);
                    if (!layout.variants().isEmpty()) {
                        if (!contracts.containsKey(page)) { contracts.put(page, DialogContract.of(files, page)); }
                        for (var entry : layout.variants().entrySet()) {
                            String path = "variants." + entry.getKey();
                            if (!contracts.get(page).variants().contains(entry.getKey())) { throw new ConfigException(file, path, "未知页面形态"); }
                            try { validateChest(file, page, entry.getValue(), pages); }
                            catch (ConfigException error) { throw error.under(path); }
                        }
                    }
                    return layout;
                }),
                packs(files, problems, locales, "dialog", DialogLayout.KEYS, (file, page, node, pages) -> {
                    if (!contracts.containsKey(page)) { contracts.put(page, DialogContract.of(files, page)); }
                    UiTemplates.check(files, file, node);
                    var layout = DialogLayout.load(file, node, dialog.components());
                    contracts.get(page).validate(file, node, layout, pages, dialog.value());
                    return layout;
                }));
    }

    private static boolean exists(ConfigFiles files, String file) {
        return files.isBundled(file) || Files.isRegularFile(files.directory().resolve(file));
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

    record Pack<T>(Map<String, T> layouts, Map<String, UiTexts> translations) {
        T layout(String page) { return layouts.getOrDefault(page, Objects.requireNonNull(layouts.get(DEFAULT))); }
        UiTexts texts(String page) { return translations.getOrDefault(page, Objects.requireNonNull(translations.get(DEFAULT))); }
    }

    private record Definition<T>(T layout, ConfigurationNode root, Map<String, String> texts) { }

    @FunctionalInterface
    private interface LayoutReader<T> {
        T read(String file, String page, ConfigurationNode node, Set<String> pages) throws ConfigException;
    }

    private static void validateChest(String file, String page, ChestLayout chest, Set<String> pages) throws ConfigException {
        chest.validateActions(file, pages);
        if (Screen.requiresSummary(page) && !chest.contains(ChestLayout.Type.INFO, "")) {
            throw new ConfigException(file, "layout", "涉及费用或确认的页面必须保留无条件显示的 INFO 信息格");
        }
        if (page.equals("confirm") && (chest.hidden().contains("confirm") || !chest.contains(ChestLayout.Type.BUTTON, "confirm"))) {
            throw new ConfigException(file, "hidden", "不能隐藏确认按钮");
        }
    }

    private static <T> Definition<T> definition(String file, String page, ConfigurationNode root, Set<String> pages,
                                                LayoutReader<T> parser) throws ConfigException {
        T layout = parser.read(file, page, root, pages);
        return new Definition<>(layout, root, TextCatalog.page(file, page, root));
    }

    private static <T> Map<Locale, Pack<T>> packs(ConfigFiles files, Problems problems, Set<Locale> locales,
            String kind, KnownKeys pageKeys, LayoutReader<T> parser) throws ConfigException {
        Map<String, Definition<T>> defaults = new HashMap<>();
        Set<String> pages = pages(files, kind, problems);
        pages.remove(DEFAULT);
        for (String page : java.util.stream.Stream.concat(java.util.stream.Stream.of(DEFAULT), pages.stream()).toList()) {
            String path = "ui/" + kind + "/" + page + ".yml";
            Definition<T> definition = read(files, problems, path, pageKeys, (file, root) -> {
                if (kind.equals("dialog") && !page.equals(DEFAULT)) {
                    if (root.node("layout").virtual()) { throw new ConfigException(file, "layout", "必须声明新版对话框布局，不能使用旧的文本覆盖页"); }
                    ConfigFiles.fill(root.node("layout"), defaults.get(DEFAULT).root().node("layout"));
                }
                return definition(file, page, root, pages, parser);
            });
            if (definition != null) { defaults.put(page, definition); }
        }
        Map<Locale, Pack<T>> packs = new HashMap<>();
        for (Locale language : locales) {
            Map<String, T> layouts = new HashMap<>();
            Map<String, UiTexts> translations = new HashMap<>();
            for (var entry : defaults.entrySet()) {
                String page = entry.getKey();
                Definition<T> definition = entry.getValue();
                String path = "ui/locales/" + language + "/" + kind + "/" + page + ".yml";
                if (!language.equals(Locale.ROOT) && exists(files, path)) {
                    Definition<T> localized = read(files, problems, path, pageKeys, (file, node) -> {
                        if (node.node("size").virtual() && node.node("layout").virtual()) {
                            ConfigFiles.fill(node, entry.getValue().root());
                        } else if (kind.equals("dialog")) {
                            ConfigFiles.fill(node.node("layout"), defaults.get(DEFAULT).root().node("layout"));
                        }
                        return definition(file, page, node, pages, parser);
                    });
                    if (localized != null) { definition = localized; }
                }
                layouts.put(page, definition.layout());
                translations.put(page, new UiTexts(definition.texts()));
            }
            packs.put(language, new Pack<>(Map.copyOf(layouts), Map.copyOf(translations)));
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
        if (!page.matches("[a-z0-9][a-z0-9_.-]{0,63}") || page.contains("..") || page.equals(THEME)) { throw new ConfigException("ui", page, "无效的页面 ID"); }
        List<String> written = new ArrayList<>();
        for (String kind : List.of("chest", "dialog")) {
            String file = "ui/" + kind + "/" + page + ".yml";
            String template = kind.equals("chest") ? """
                    schema-version: 1
                    size: 9
                    title: "<title>"
                    items:
                      back:
                        type: BACK
                        slot: 4
                        material: ARROW
                        name: "<label>"
                        lore: []
                    texts:
                      ui.back: "返回"
                      ui.close: "关闭"
                    """ : """
                    schema-version: 1
                    type: CUSTOM
                    title: "<title>"
                    layout:
                      columns: 1
                      button-width: 180
                      body-width: 320
                    body:
                      - type: TEXT
                        text: "<player>"
                    buttons:
                      main:
                        type: CUSTOM
                        label: "主菜单"
                        actions:
                          click: "open:main"
                    navigation:
                      back:
                        label: "返回"
                      close:
                        label: "关闭"
                    """;
            if ((kind.equals("chest") ? chest : dialog) && files.export(file, template)) {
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

    public List<String> pageIds() {
        Set<String> ids = new TreeSet<>(chests.get(Locale.ROOT).layouts().keySet());
        ids.addAll(dialogs.get(Locale.ROOT).layouts().keySet());
        ids.remove(DEFAULT);
        return List.copyOf(ids);
    }

    public List<String> variants(String page, Locale locale) {
        var layout = dialog(locale).layouts().get(page);
        var names = new java.util.LinkedHashSet<String>();
        if (layout != null) { names.addAll(layout.variants().keySet()); }
        var box = chest(locale).layouts().get(page);
        if (box != null) { names.addAll(box.variants().keySet()); }
        return List.copyOf(names);
    }

    public List<String> inspect(String page, Locale locale, boolean chest) {
        if (chest) {
            var layout = chest(locale).layouts().get(page);
            return layout == null ? List.of() : List.of("chest/" + page + " · size=" + layout.size() + " · frame=" + layout.frame(),
                    "items: " + String.join(", ", new TreeSet<>(layout.items().keySet())), "list: " + layout.listSlots(),
                    "variants: " + String.join(", ", new TreeSet<>(layout.variants().keySet())));
        }
        var layout = dialog(locale).layouts().get(page);
        if (layout == null) { return List.of(); }
        return List.of("dialog/" + page + " · columns=" + layout.columns() + " · button-width=" + layout.buttonWidth()
                        + " · body-width=" + layout.bodyWidth(),
                "inputs: " + String.join(", ", layout.inputs().keySet()), "buttons: " + String.join(", ", layout.buttons().keySet()),
                "list: " + (layout.list() == null ? "—" : layout.list().pageSize()) + " · navigation: " + String.join(", ", layout.navigation().keySet()),
                "variants: " + String.join(", ", layout.variants().keySet()));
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
