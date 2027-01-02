/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.paper.text.TextCatalog;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.serialize.SerializationException;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

/// 读取 YAML 文件：不存在时从 jar 释放带注释的默认文件，缺少的项用默认文件补齐。
///
/// 每次加载新建一个：它记着这一次读到的内容和发现的问题。
public final class ConfigFiles {

    static final String MAIN = "config.yml";
    static final String LIMITS = "rules/limitations/default.yml";
    static final String ECONOMY = "economy.yml";
    static final String PERMISSIONS = "rules/flags/settings.yml";
    static final String WORLDS = "rules/worlds/default.yml";
    static final String STORAGE = StorageLayout.FILE;
    static final String ADVANCED = "advanced/system.yml";
    static final String PROTECTION = "advanced/protection.yml";
    static final String ADDONS = "advanced/addons.yml";
    static final String BORDERS = "advanced/borders.yml";
    static final String MAPS = "advanced/maps.yml";
    static final String INTERACTIONS = "advanced/interactions.yml";

    private final Map<String, String> stagedCategories = new LinkedHashMap<>();
    private boolean restoreFlags;
    private List<String> restoredCategories = List.of();

    List<String> categories(String directoryName) throws ConfigException {
        if (restoreFlags) {
            return restoredCategories.stream().filter(name -> name.startsWith(directoryName + "/")).toList();
        }
        Path folder = checkedPath(directoryName);
        if (Files.notExists(folder)) { return List.of(); }
        try (var paths = Files.walk(folder, directoryName.endsWith("addons") ? 2 : 1)) {
            return paths.filter(path -> Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> !path.getFileName().toString().startsWith(".") && path.toString().endsWith(".yml"))
                    .map(path -> directory.relativize(path).toString().replace('\\', '/')).sorted().toList();
        } catch (IOException failure) {
            throw new ConfigException(directoryName, "", "无法列出配置文件：" + failure.getMessage());
        }
    }

    boolean restoringFlags() { return restoreFlags; }

    String categoryText(String file) { return Objects.requireNonNull(loaded.get(file)); }

    void stageCategory(String name, String text) {
        if (!stagedCategories.containsKey(name)) { stagedCategories.put(name, loaded.get(name)); }
        loaded.put(name, text);
    }

    void commitCategories() throws ConfigException {
        for (var entry : stagedCategories.entrySet()) {
            updateCategory(entry.getKey(), entry.getValue(), categoryText(entry.getKey()));
        }
        stagedCategories.clear();
    }

    private void updateCategory(String name, @Nullable String original, String text) throws ConfigException {
        Path file = directory.resolve(name);
        try {
            for (Path current = file; current != null && !current.equals(directory); current = current.getParent()) {
                if (Files.isSymbolicLink(current)) { throw new IOException("配置路径不应使用符号链接"); }
            }
            if (!Objects.equals(original, Files.exists(file) ? Files.readString(file) : null)) {
                throw new IOException("加载期间配置已变化");
            }
            if (original != null) {
                Path backup = directory.resolve("data/backups/config-" + LocalDateTime.now().format(STAMP) + "-" + System.nanoTime()).resolve(name);
                Files.createDirectories(backup.getParent());
                Files.copy(file, backup);
            }
            WorkingCopy.writeAtomically(file, text);
        } catch (IOException failure) {
            throw new ConfigException(name, "", "无法更新权限配置：" + failure.getMessage());
        }
    }

    /// 新版本多出来的选项会加进这些文件。
    private static final List<String> UPDATED = List.of(MAIN, LIMITS, WORLDS, ECONOMY, PERMISSIONS, STORAGE, BORDERS, MAPS, ADVANCED, PROTECTION, ADDONS,
            "ui/chest/theme.yml", "ui/dialog/theme.yml");

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Path directory;
    private final ClassLoader resources;
    private final WorkingCopy copy;
    /// 这次读到的文件，全部能用时存成副本。
    private final Map<String, String> loaded = new LinkedHashMap<>();
    private @Nullable ConfigurationNode main;
    private @Nullable String indexedText;
    private @Nullable ConfigText indexedLines;
    /// 写坏了、改用副本的文件。
    private final Set<String> replaced = new HashSet<>();
    private final ConfigSnapshot.Capture capture = new ConfigSnapshot.Capture();
    public ConfigSnapshot snapshot() { return capture.freeze(); }

    private final List<String> warnings = new ArrayList<>();

    public ConfigFiles(Path directory, ClassLoader resources) {
        this.directory = directory.toAbsolutePath().normalize();
        this.resources = resources;
        this.copy = new WorkingCopy(this.directory);
    }

    List<String> profiles(String standard) throws ConfigException {
        Path folder = Objects.requireNonNull(ensure(standard).getParent());
        try (var stream = Files.list(folder)) {
            return stream.filter(path -> Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .map(path -> path.getFileName().toString())
                    .filter(name -> !name.startsWith(".") && name.endsWith(".yml") && !name.equals("default.yml"))
                    .sorted().map(name -> standard.substring(0, standard.lastIndexOf('/') + 1) + name).toList();
        } catch (IOException error) {
            throw new ConfigException(standard, "", "不能列出档案：" + error.getMessage());
        }
    }

    static String profileName(String file) {
        return file.substring(file.lastIndexOf('/') + 1, file.length() - 4);
    }

    public Path directory() {
        return directory;
    }

    /// 不影响使用、但服主应该知道的问题，例如写错了名称的选项。
    public List<String> warnings() {
        return List.copyOf(warnings);
    }

    /// 释放默认文件（已存在时不动），返回路径。
    public Path ensure(String name) throws ConfigException {
        if (name.equals(STORAGE)) { checkStorageLayout(); }
        Path file = checkedPath(name);
        if (Files.notExists(file)) {
            write(file, name, bundledText(name));
        }
        return file;
    }

    public Path checkedPath(String name) throws ConfigException {
        Path file = directory.resolve(name).normalize();
        if (!file.startsWith(directory) || file.equals(directory)) { throw new ConfigException(name, "", "无效配置路径"); }
        for (Path current = file; !current.equals(directory); current = current.getParent()) {
            if (Files.isSymbolicLink(current)) { throw new ConfigException(name, "", "配置路径包含链接"); }
        }
        return file;
    }

    private void checkStorageLayout() throws ConfigException {
        try {
            StorageLayout.check(directory);
        } catch (IOException failure) {
            throw new ConfigException(STORAGE, "", failure.getMessage());
        }
    }

    /// 写出一个平时只在 jar 里的文件，例如某个页面的布局。
    ///
    /// @param text jar 里没有这个文件时写什么
    /// @return 已经有这个文件时为 `false`，不会覆盖
    public boolean export(String name, String text) throws ConfigException {
        Path file = checkedPath(name);
        if (Files.exists(file)) {
            return false;
        }
        write(file, name, isBundled(name) ? bundledText(name) : text);
        return true;
    }

    private static void write(Path file, String name, String text) throws ConfigException {
        try {
            Files.createDirectories(Objects.requireNonNull(file.getParent()));
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new ConfigException(name, "", "无法写入文件: " + e.getMessage());
        }
    }

    /// jar 里有没有这个默认文件。
    public boolean isBundled(String name) {
        return resources.getResource(name) != null;
    }

    String bundledText(String name) throws ConfigException {
        try (InputStream input = Objects.requireNonNull(resources.getResourceAsStream(name), name)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ConfigException(name, "", String.valueOf(e.getMessage()));
        }
    }

    /// 读取 jar 内的清单文件，每行一项。
    public List<String> bundled(String name) throws ConfigException {
        return bundledText(name).lines().filter(line -> !line.isBlank()).toList();
    }

    /// 读取一个有默认文件的配置，缺少的项用默认值补齐。只能写默认文件里有的选项。
    public ConfigurationNode load(String name) throws ConfigException {
        if (name.equals(MAPS) && replaced.contains(MAPS)) {
            ConfigurationNode defaults = loadBundled(MAPS);
            defaults.node("enabled").raw(false);
            return defaults;
        }
        var keys = KnownKeys.of(loadBundled(name));
        return load(name, name.equals(MAIN) ? keys.with("presentation", KnownKeys.ANY) : keys);
    }

    public ConfigurationNode mainSection(String section) throws ConfigException {
        var current = main;
        return (current == null ? load(MAIN) : current).node(section);
    }

    public void validateSection(ConfigurationNode node, KnownKeys keys) throws ConfigException {
        keys.validateSections(MAIN, node);
        var errors = new ArrayList<String>();
        keys.check(node, (unknown, hint) -> errors.add(path(unknown)));
        if (!errors.isEmpty()) { throw new ConfigException(MAIN, errors.getFirst(), "未知的配置项，请核对名称与缩进"); }
    }

    /// @param keys 可以写哪些选项
    public ConfigurationNode load(String name, KnownKeys keys) throws ConfigException {
        ensure(name);
        return read(name, keys);
    }

    /// 读取一个文件，但不释放：服主没有写时用 jar 里的。jar 里也可以没有，这时服主的文件要自己写全。
    public ConfigurationNode read(String name, KnownKeys keys) throws ConfigException {
        if (Files.exists(directory.resolve(".config-upgrade-pending"), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new ConfigException(name, "schema-version", "配置升级中断，请检查 .config-upgrade-pending 指向的备份，恢复后移除标记");
        }
        Path file = directory.resolve(name);
        String text = stagedCategories.containsKey(name) ? categoryText(name) : replaced.contains(name) ? readCopy(name)
                : Files.notExists(file) && isBundled(name) ? bundledText(name) : readOwn(name);
        ConfigText lines = ConfigText.parse(name, text);
        if (lines.duplicates().contains("schema-version")) {
            throw new ConfigException(name, "schema-version", "重复的版本号").at(lines);
        }
        ConfigurationNode node = parse(name, text);
        if ((name.equals(MAIN) || name.equals(ECONOMY) || name.equals(MAPS) || name.equals(PROTECTION)) && node.childrenMap().isEmpty()) {
            throw new ConfigException(name, "", "配置为空，请检查文件内容").at(lines);
        }
        if (!node.isMap() && node.raw() != null) {
            throw new ConfigException(name, "", "文件最外层应为分行书写的配置项").at(lines);
        }
        try {
            ConfigUpgrade.validate(name, node);
        } catch (ConfigException invalid) {
            throw invalid.at(lines);
        }
        loaded.put(name, text);
        indexedText = text;
        indexedLines = lines;
        for (String duplicate : lines.duplicates()) {
            if (menuPage(name) || name.equals(STORAGE) || name.equals(INTERACTIONS) || name.equals(PROTECTION) || name.equals(MAPS) || name.equals(ECONOMY) || name.equals("rules/access.yml") || name.equals("rules/roles.yml") || name.equals(ADDONS) || name.startsWith("rules/flags/") || isPresentation(name)
                    || name.equals(MAIN) && (duplicate.equals("updates") || duplicate.startsWith("updates.")
                    || duplicate.equals("placeholders") || duplicate.startsWith("placeholders.")
                    || duplicate.matches("(grants|presentation|backup|audit)([.].*)?")
                    || duplicate.equals("bstats") || duplicate.startsWith("bstats."))) {
                throw new ConfigException(name, duplicate, "重复的权限或配置项").at(lines);
            }
        }
        lines.duplicates().forEach(path -> warn(name, lines.line(path), path + " 写了两次，只有后面的有效"));
        if (name.equals("rules/access.yml") || name.equals("rules/roles.yml") || name.equals(ADDONS) || name.equals(MAPS) || name.equals(PROTECTION)) {
            var unknownPaths = new ArrayList<String>();
            keys.with("schema-version", KnownKeys.ANY).check(node, (unknown, hint) -> unknownPaths.add(path(unknown)));
            if (!unknownPaths.isEmpty()) { throw new ConfigException(name, unknownPaths.getFirst(), "未知的配置项，请核对名称与缩进").at(lines); }
        }
        keys.with("schema-version", KnownKeys.ANY).check(node, (unknown, hint) -> warn(name, lines.line(path(unknown)),
                "没有 " + path(unknown) + " 这个选项，已经忽略" + (hint.isEmpty() ? "" : "。" + hint)));
        if ((!name.startsWith("rules/flags/") || name.equals(PERMISSIONS)) && isBundled(name)) {
            var defaults = name.equals(ECONOMY) ? parse(name, EconomyResolver.template(node, bundledText(name))) : loadBundled(name);
            if (name.equals(INTERACTIONS)) { Interactions.expandBatches(node, defaults, lines); }
            if (name.startsWith("ui/") || name.startsWith("lang/")) {
                String section = name.startsWith("ui/") ? "texts" : "messages";
                TextCatalog.checkArguments(node.node(section), defaults.node(section), (key, message) ->
                        warn(name, lines.line(section + "." + key), key + "：" + message));
            }
            if (menuPage(name)) {
                if (!defaults.node("texts").virtual()) { fill(node.node("texts"), defaults.node("texts")); }
                if (!text.equals(bundledText(name))) { TextCatalog.restoreLabels(name, node, defaults); }
            } else if (!name.equals("rules/roles.yml")) {
                if (name.equals("rules/access.yml")) { defaults.node("bypass", "presets").raw(Map.of()); }
                fill(node, defaults);
            }
        }
        if (name.equals(MAIN)) {
            for (String section : List.of("audit", "backup", "grants")) {
                validateSection(node.node(section), keys.named().get(section));
            }
            var greeting = node.node("greetings");
            for (String key : List.of("cooldown", "fade-in", "stay", "fade-out")) {
                var time = greeting.node(key);
                time.raw(Durations.read(MAIN, time, 1, key.equals("stay") ? 1 : 0, 3600000));
            }
        }
        capture.read(name, text, node, lines);
        if (name.equals(MAIN) && replaced.contains(MAIN)) {
            node.node("bstats", "enabled").raw(false);
        }
        if (name.equals(MAIN)) { main = node; }
        return node;
    }

    String readOwn(String name) throws ConfigException {
        try {
            return Files.readString(checkedPath(name));
        } catch (IOException e) {
            // 最常见的是用系统自带的记事本存成了别的编码。
            throw new ConfigException(name, "", "无法读取，请确认文件用 UTF-8 编码保存（" + e.getMessage() + "）");
        }
    }

    private String readCopy(String name) throws ConfigException {
        try {
            return Objects.requireNonNull(copy.read(name), name);
        } catch (IOException e) {
            throw new ConfigException(name, "", String.valueOf(e.getMessage()));
        }
    }

    private void warn(String name, int line, String text) {
        warnings.add(ConfigException.where(name, line) + "：" + text);
    }

    /// 报告一项看不懂的内容。
    public void warn(String name, String path, String text) {
        warn(name, linesOf(loaded.getOrDefault(name, "")).line(path), text);
    }

    private ConfigText linesOf(String text) {
        if (indexedText != text || indexedLines == null) {
            indexedLines = ConfigText.parseQuietly(text);
            indexedText = text;
        }
        return indexedLines;
    }

    /// 给错误补上行号。
    public ConfigException locate(ConfigException problem) {
        String text = loaded.get(problem.file());
        return text == null ? problem : problem.at(linesOf(text));
    }

    /// 一个文件有错误时，改用它上次能用的样子，之后再加载一次。
    ///
    /// @return 没有可以用的副本，或者错在数据库、群组服的设置里时为 `false`：连错数据库比停下来更危险
    public boolean fallBack(ConfigException problem) throws ConfigException {
        if (problem.path().equals("schema-version")) { return false; }
        String name = problem.file();
        if (name.equals(STORAGE) || replaced.contains(name) || problem.path().equals("database")) {
            return false;
        }
        if (name.startsWith("rules/flags/")) {
            if (restoreFlags) { return false; }
            try {
                String manifest = copy.read("rules/flags/snapshot.txt");
                if (manifest == null) { return false; }
                restoredCategories = manifest.lines().filter(line -> line.matches("rules/flags/(privilege|environment|addons)/[^/]+(/[^/]+)?[.]yml")
                        && !line.contains("..") && !line.contains("\\")).toList();
                List<String> available = new ArrayList<>();
                for (String path : restoredCategories) {
                    if (copy.read(path) != null) { available.add(path); }
                    else if (!path.startsWith("rules/flags/addons/")) { return false; }
                }
                restoredCategories = List.copyOf(available);
                if (copy.read(PERMISSIONS) == null) { return false; }
                stagedCategories.clear();
                restoreFlags = true;
                replaced.addAll(restoredCategories);
                replaced.add(PERMISSIONS);
                loaded.keySet().removeIf(key -> key.startsWith("rules/flags/"));
                warnings.clear();
                return true;
            } catch (IOException failure) { return false; }
        }
        if (name.equals(MAPS)) {
            warnings.clear();
            return replaced.add(MAPS);
        }
        try {
            if (copy.read(name) == null) { return false; }
        } catch (IOException _) {
            return false;
        }
        warnings.clear();
        return replaced.add(name);
    }

    private static boolean isPresentation(String name) {
        return name.startsWith("ui/") || name.startsWith("lang/");
    }

    /// 全部配置都能用之后，把这次读到的存成副本。
    public void saveCopy() throws IOException {
        if (!restoreFlags && loaded.containsKey(PERMISSIONS)) {
            loaded.put("rules/flags/snapshot.txt", loaded.keySet().stream().filter(name -> name.startsWith("rules/flags/")
                    && !name.equals(PERMISSIONS) && name.endsWith(".yml")).sorted().collect(Collectors.joining("\n")));
        }
        for (Map.Entry<String, String> file : loaded.entrySet()) {
            if (!replaced.contains(file.getKey()) && !isPresentation(file.getKey()) && !file.getKey().equals(STORAGE)) {
                copy.save(file.getKey(), file.getValue());
            }
        }
    }

    /// 升级之后，把新版本多出来的选项连同注释加进服主的文件。改之前先备份。
    ///
    /// @return 每个改过的文件加了什么
    public List<String> addNewOptions() throws ConfigException, IOException {
        return upgrade(false).apply();
    }

    public ConfigUpgrade upgrade(boolean strict) throws ConfigException {
        checkStorageLayout();
        ConfigUpgrade plan = new ConfigUpgrade(directory);
        List<String> updated = updatedFiles();
        for (String name : managedFiles(updated)) {
            Path file = directory.resolve(name);
            if (Files.notExists(file)) { continue; }
            try {
                plan.plan(name, readOwn(name), updated.contains(name) ? bundledText(name) : null);
            } catch (ConfigException invalid) {
                if (strict) { throw invalid; }
            }
        }
        return plan;
    }

    private static boolean menuPage(String name) {
        return name.startsWith("ui/") && (name.contains("/chest/") || name.contains("/dialog/")) && !name.endsWith("/theme.yml");
    }

    private List<String> updatedFiles() throws ConfigException {
        List<String> updated = new ArrayList<>(UPDATED);
        for (String module : bundled("lang/index.txt")) {
            for (String locale : List.of("zh_CN", "en_US")) { updated.add("lang/" + locale + "/" + module + ".yml"); }
        }
        return updated;
    }

    private Set<String> managedFiles(List<String> updated) throws ConfigException {
        var names = new LinkedHashSet<>(updated);
        names.addAll(List.of("rules/access.yml", "rules/roles.yml", INTERACTIONS));
        for (String folder : List.of("rules/limitations", "rules/worlds", "rules/flags/privilege", "rules/flags/environment",
                "rules/flags/addons", "ui/chest", "ui/dialog")) {
            names.addAll(categories(folder));
        }
        for (String folder : List.of("lang", "ui/locales")) {
            Path root = checkedPath(folder);
            if (Files.notExists(root)) { continue; }
            try (var paths = Files.list(root)) {
                for (Path path : paths.filter(child -> Files.isDirectory(child, java.nio.file.LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                    String locale = path.getFileName().toString();
                    if (!locale.matches("[a-z]{2,3}_[A-Z]{2}")) { continue; }
                    String prefix = folder + "/" + locale + "/";
                    if (folder.equals("lang")) {
                        for (String module : bundled("lang/index.txt")) { names.add(prefix + module + ".yml"); }
                    } else {
                        names.addAll(categories(prefix + "chest"));
                        names.addAll(categories(prefix + "dialog"));
                    }
                }
            } catch (IOException failure) {
                throw new ConfigException(folder, "", "无法列出语言配置：" + failure.getMessage());
            }
        }
        return names;
    }

    public List<String> check(cn.chlchun.yiyundomain.core.flag.FlagTable flags) throws ConfigException, IOException {
        return check(flags, new ConfigUpgrade(directory));
    }

    public ConfigUpgrade restore(String backup) throws IOException, ConfigException {
        if (!backup.matches("config-[0-9a-f-]{36}")) { throw new IOException("无效的配置备份名称"); }
        var path = directory.resolve("data/backups").resolve(backup);
        if (Files.isSymbolicLink(path.getParent()) || !Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("无效的备份目录");
        }
        var plan = new ConfigUpgrade(directory);
        var source = new ConfigFiles(path, resources);
        for (String name : source.managedFiles(updatedFiles())) {
            if (Files.isRegularFile(path.resolve(name), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                String old = source.readOwn(name);
                String current = readOwn(name);
                if (name.equals(STORAGE) && !Objects.equals(parse(name, current).raw(), parse(name, old).raw())) {
                    throw new IOException("请停服后恢复 storage.yml，不能在线更换数据库、跨服节点或凭据");
                }
                plan.replace(name, current, old, backup);
            }
        }
        return plan;
    }

    /// 在隔离副本中检查价格、档案引用与世界分组，不释放或改写线上配置。
    public List<String> checkEconomy() throws ConfigException {
        try {
            return withCopy(List.of(ECONOMY, "rules/limitations", "rules/worlds"), new ConfigUpgrade(directory), staged -> {
                try {
                    EconomyConfig.load(staged, Limits.load(staged, WorldConfig.sources(staged)));
                    return staged.warnings();
                } catch (ConfigException error) {
                    throw staged.locate(error);
                }
            });
        } catch (IOException error) {
            throw new ConfigException(ECONOMY, "", "无法校验经济配置副本：" + error.getMessage());
        }
    }

    @FunctionalInterface
    private interface Check {
        List<String> run(ConfigFiles staged) throws IOException, ConfigException;
    }

    public List<String> check(cn.chlchun.yiyundomain.core.flag.FlagTable flags, ConfigUpgrade plan) throws ConfigException, IOException {
        checkStorageLayout();
        return withCopy(List.of("", "advanced", "rules", "ui", "lang"), plan, staged -> {
            staged.upgrade(true).apply();
            var settings = Settings.load(staged, flags::withOverrides);
            cn.chlchun.yiyundomain.paper.session.AccessSettings.load(staged);
            cn.chlchun.yiyundomain.paper.text.Messages.prepare(settings.language(), staged, null);
            cn.chlchun.yiyundomain.paper.ui.UiConfig.load(staged);
            return staged.warnings();
        });
    }

    public List<String> preview(Settings current, ConfigSnapshot active, cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot domains,
                                java.util.function.Function<java.util.UUID, @Nullable String> profile) throws ConfigException, IOException {
        checkStorageLayout();
        return withCopy(List.of("", "advanced", "rules", "ui", "lang"), new ConfigUpgrade(directory), staged -> {
            var next = Settings.load(staged, current.flags()::withOverrides);
            cn.chlchun.yiyundomain.paper.session.AccessSettings.load(staged);
            cn.chlchun.yiyundomain.paper.text.Messages.prepare(next.language(), staged, null);
            cn.chlchun.yiyundomain.paper.ui.UiConfig.load(staged);
            var result = new ArrayList<>(active.changes(staged.snapshot(), !current.storage().equals(next.storage()),
                    !current.flags().sameDefinitions(next.flags())));
            if (!current.roles().stock().equals(next.roles().stock())) {
                var changed = new java.util.HashSet<cn.chlchun.yiyundomain.core.model.RoleId>();
                current.roles().stock().stream().filter(role -> !next.roles().stock().contains(role)).forEach(role -> changed.add(role.id()));
                next.roles().stock().stream().filter(role -> !current.roles().stock().contains(role)).forEach(role -> changed.add(role.id()));
                long members = domains.localRecords().stream().filter(record -> domains.roles(record.domain().owner()).version() == 0)
                        .flatMap(record -> record.members().values().stream()).filter(member -> changed.contains(member.role())).count();
                result.add(1, "【默认角色】本服有 " + members + " 条成员记录引用了变更的初始角色；已保存的个人角色册不覆盖。");
            }
            if (!current.tiers().equals(next.tiers())) {
                long owners = domains.roleBooks().stream().filter(book -> {
                    String name = profile.apply(book.owner());
                    return next.tier(name).access().exceededBy(book.authority()) && !current.tier(name).access().exceededBy(book.authority());
                }).count();
                result.add(1, "【额度】按最近记录的档案估算，新增 " + owners + " 位领主超过团队、领地分组或授权数量上限。");
            }
            result.addAll(staged.warnings());
            return List.copyOf(result);
        });
    }

    private List<String> withCopy(List<String> folders, ConfigUpgrade plan, Check check) throws ConfigException, IOException {
        Path work = Files.createTempDirectory(directory, ".check-");
        try {
            for (String name : folders) {
                Path root = directory.resolve(name);
                if (Files.notExists(root)) { continue; }
                try (var children = Files.walk(root, name.isEmpty() ? 1 : 6)) {
                    for (Path file : children.toList()) {
                        if (Files.isSymbolicLink(file)) { throw new IOException("请检查配置目录中的符号链接"); }
                        if (Files.isRegularFile(file) && file.toString().endsWith(".yml")) {
                            Path target = work.resolve(directory.relativize(file));
                            Files.createDirectories(target.getParent());
                            Files.copy(file, target);
                        }
                    }
                }
            }
            var staged = new ConfigFiles(work, resources);
            plan.overlay(work);
            return check.run(staged);
        } finally {
            try (var files = Files.walk(work)) {
                for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) { Files.deleteIfExists(file); }
            }
        }
    }

    /// 没有写的项用默认值补齐。Configurate 自带的合并把 `""` 和 `[]` 也当成没写，服主就没办法去掉一项默认值。
    public static void fill(ConfigurationNode node, ConfigurationNode defaults) {
        if (node.isMap() && defaults.isMap()) {
            defaults.childrenMap().forEach((key, value) -> fill(node.node(key), value));
        } else if (!node.isMap() && !node.isList() && node.raw() == null) {
            node.from(defaults);
        }
    }

    /// 只读 jar 内的默认文件，不看插件目录里的。
    public ConfigurationNode loadBundled(String name) throws ConfigException {
        ConfigurationNode defaults = parse(name, bundledText(name));
        switch (name) {
            case "ui/chest/_default.yml" -> emptyList(defaults.node("hidden"));
        }
        return defaults;
    }

    private static void emptyList(ConfigurationNode node) {
        if (node.raw() == null) {
            node.raw(List.of());
        }
    }

    public static String removeFlags(String file, String text, Set<String> removed) throws ConfigException {
        return ConfigText.withoutFlags(file, text, removed);
    }

    public static ConfigurationNode parse(String name, String text) throws ConfigException {
        try {
            return YamlConfigurationLoader.builder().source(() -> new BufferedReader(new StringReader(text))).build().load();
        } catch (ConfigurateException e) {
            if (name.equals(STORAGE)) { throw new ConfigException(name, "", "存储配置格式不对"); }
            // 语法错误已经由 ConfigText 报告过，这里只剩下它不检查的。
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new ConfigException(name, "", "格式不对（" + cause.getMessage() + "）");
        }
    }

    /// 把节点映射为指定的类型，不符时报告具体路径和可以写什么。
    public static <T> T map(String file, ConfigurationNode node, Class<T> type) throws ConfigException {
        try {
            T value = node.get(type);
            if (value == null) {
                throw new ConfigException(file, path(node), "没有填写");
            }
            return value;
        } catch (SerializationException e) {
            throw new ConfigException(file, StreamSupport.stream(e.path().spliterator(), false)
                    .map(String::valueOf).collect(Collectors.joining(".")), expected(e));
        }
    }

    private static String expected(SerializationException e) {
        Type type = e.expectedType();
        if (type instanceof Class<?> wanted) {
            if (wanted.isEnum()) {
                return "只能写 " + Arrays.stream(wanted.getEnumConstants()).map(String::valueOf).collect(Collectors.joining("、"));
            }
            if (wanted == boolean.class || wanted == Boolean.class) {
                return "只能写 true 或 false";
            }
            if (wanted == int.class || wanted == Integer.class || wanted == long.class || wanted == Long.class) {
                return "应当是整数";
            }
            if (wanted == double.class || wanted == Double.class) {
                return "应当是数字";
            }
        }
        return Objects.toString(e.rawMessage());
    }

    public static String path(ConfigurationNode node) {
        return StreamSupport.stream(node.path().spliterator(), false).map(String::valueOf)
                .collect(Collectors.joining("."));
    }
}
