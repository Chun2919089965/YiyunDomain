package cn.chlchun.yiyundomain.paper.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

public final class ConfigUpgrade {
    private static final int SCHEMA = 1;

    private record Change(String name, @Nullable String original, String updated, List<String> keys) { }

    private final Path directory;
    private final List<Change> changes = new ArrayList<>();

    ConfigUpgrade(Path directory) { this.directory = directory; }

    static void validate(String name, ConfigurationNode node) throws ConfigException {
        var field = node.node("schema-version");
        if (!field.virtual()) {
            String value = field.getString();
            if (value == null || !value.matches("[1-9][0-9]{0,8}")) {
                throw new ConfigException(name, "schema-version", "应为正整数");
            }
            if (Integer.parseInt(value) > SCHEMA) {
                throw new ConfigException(name, "schema-version", "文件来自更新的版本（" + value + "），请升级插件");
            }
        }
        if ((name.equals(ConfigFiles.MAIN) || name.equals(ConfigFiles.ADVANCED)) && node.childrenMap().containsKey("database")) {
            throw new ConfigException(name, "database", "数据库和连接池已移至 storage.yml，请停服备份并手动迁移设置，再移除旧节");
        }
        if (name.equals(ConfigFiles.STORAGE)) {
            for (String key : List.of("enabled", "server-id", "display-name", "transport", "secret", "proxy", "redis", "timing")) {
                if (node.childrenMap().containsKey(key)) {
                    throw new ConfigException(name, key, "跨服选项必须写在 network 下，请改为 network." + key);
                }
            }
            if (node.node("database", "type").getString("").isBlank()) {
                throw new ConfigException(name, "database.type", "必须明确指定数据库类型，不能自动切换到 SQLite");
            }
            if (!node.node("network").virtual() && !node.node("network").isMap()) {
                throw new ConfigException(name, "network", "跨服设置应为配置节");
            }
        }
        if (name.equals(ConfigFiles.MAIN)) {
            var placeholders = node.node("placeholders");
            if (!placeholders.virtual() && !placeholders.isMap()) {
                throw new ConfigException(name, "placeholders", "占位符设置应为配置节");
            }
            var bstats = node.node("bstats");
            if (!bstats.virtual() && !bstats.isMap()) {
                throw new ConfigException(name, "bstats", "bStats 设置应为配置节");
            }
            var enabled = bstats.node("enabled");
            if (!enabled.virtual() && !(enabled.rawScalar() instanceof Boolean)) {
                throw new ConfigException(name, "bstats.enabled", "必须填写 true 或 false");
            }
            var updates = node.node("updates");
            if (!updates.virtual()) { UpdateConfig.validateSection(name, updates, "updates."); }
            var claim = node.node("claim");
            if (!claim.node("flat").virtual() || !claim.node("wand").virtual()) {
                throw new ConfigException(name, "schema-version", "不支持开发版配置，请使用新配置并核对 claim.mode 和 claim.tool");
            }
        }
    }

    void plan(String name, String original, String defaults) throws ConfigException {
        var lines = ConfigText.parse(name, original);
        if (!lines.duplicates().isEmpty()) { throw new ConfigException(name, lines.duplicates().getFirst(), "重复的配置项"); }
        var keys = new ArrayList<String>();
        var node = ConfigFiles.parse(name, original);
        if (!node.isMap() || node.childrenMap().isEmpty()) { throw new ConfigException(name, "", "空文件或非映射配置不能自动升级"); }
        validate(name, node);
        String text = original;
        if (node.node("schema-version").virtual()) {
            text = "schema-version: " + SCHEMA + (original.contains("\r\n") ? "\r\n" : "\n") + text;
            keys.add("schema-version");
        }
        ConfigText.Update update = ConfigText.addMissing(text, name.equals(ConfigFiles.ECONOMY) ? EconomyResolver.template(node, defaults) : defaults);
        if (update != null) {
            keys.addAll(update.added());
            text = update.text();
        }
        if (!text.equals(original)) {
            var updated = ConfigFiles.parse(name, text);
            validate(name, updated);
            if (updated.node("schema-version").getInt() != SCHEMA || !ConfigText.parse(name, text).duplicates().isEmpty()) {
                throw new ConfigException(name, "schema-version", "升级后的配置结构不正确");
            }
            changes.add(new Change(name, original, text, List.copyOf(keys)));
        }
    }

    public List<String> summary() {
        return changes.stream().map(change -> change.name() + "：" + String.join("、", change.keys())).toList();
    }

    void overlay(Path work) throws IOException {
        for (Change change : changes) { WorkingCopy.writeAtomically(work.resolve(change.name()), change.updated()); }
    }

    boolean contains(String name) {
        return changes.stream().anyMatch(change -> change.name().equals(name));
    }

    void replace(String name, @Nullable String original, String updated, String reason) throws ConfigException {
        if (!ConfigText.parse(name, updated).duplicates().isEmpty()) { throw new ConfigException(name, "", "重复的配置项"); }
        var node = ConfigFiles.parse(name, updated);
        validate(name, node);
        if (!updated.equals(original)) { changes.add(new Change(name, original, updated, List.of(reason))); }
    }

    public boolean matches(ConfigUpgrade other) {
        return directory.equals(other.directory) && changes.equals(other.changes);
    }

    private Path check(Change change) throws IOException {
        Path file = directory.resolve(change.name());
        for (Path current = file; !current.equals(directory); current = current.getParent()) {
            if (Files.isSymbolicLink(current)) { throw new IOException("配置路径包含链接"); }
        }
        if (change.original() == null ? !Files.notExists(file) : !change.original().equals(Files.readString(file))) {
            throw new IOException("预览后文件发生变化：" + change.name());
        }
        return file;
    }

    public List<String> apply() throws IOException {
        synchronized (ConfigUpgrade.class) { return applyLocked(); }
    }

    private List<String> applyLocked() throws IOException {
        if (changes.isEmpty()) { return List.of(); }
        Path backup = directory.resolve("backups").resolve("config-" + UUID.randomUUID());
        if (Files.isSymbolicLink(backup.getParent())) { throw new IOException("备份目录不能是链接"); }
        for (Change change : changes) {
            check(change);
            if (change.original() != null) {
                Path copy = backup.resolve(change.name());
                WorkingCopy.writeAtomically(copy, change.original());
                if (!change.original().equals(Files.readString(copy))) { throw new IOException("配置备份校验失败：" + change.name()); }
            }
        }
        Path marker = directory.resolve(".config-upgrade-pending");
        Files.writeString(marker, backup.getFileName().toString(), java.nio.file.StandardOpenOption.CREATE_NEW);
        List<Change> done = new ArrayList<>();
        try {
            for (Change change : changes) {
                Path file = check(change);
                if (change.original() == null) { Files.writeString(file, change.updated(), java.nio.file.StandardOpenOption.CREATE_NEW); }
                else { WorkingCopy.writeAtomically(file, change.updated()); }
                done.add(change);
                if (!change.updated().equals(Files.readString(file))) { throw new IOException("配置写入校验失败：" + change.name()); }
            }
            Files.delete(marker);
        } catch (IOException failure) {
            Collections.reverse(done);
            for (Change change : done) {
                try {
                    Path file = directory.resolve(change.name());
                    if (!Files.readString(file).equals(change.updated())) { throw new IOException("回滚时文件已改变"); }
                    if (change.original() == null) { Files.delete(file); }
                    else { WorkingCopy.writeAtomically(file, change.original()); }
                } catch (IOException recovery) { failure.addSuppressed(recovery); }
            }
            if (failure.getSuppressed().length == 0) {
                try { Files.deleteIfExists(marker); } catch (IOException recovery) { failure.addSuppressed(recovery); }
            }
            throw failure;
        }
        return summary();
    }
}
