package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.service.FlagCleanup.Review;
import cn.chlchun.yiyundomain.network.RecordCodec;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

record FlagFiles(Path root, Map<Config, String> configs) {
    record Config(Path path, Set<FlagKey> removed, String updated) {
        Path directory() { return path.getParent(); }
    }

    Set<FlagKey> keys() {
        return configs.keySet().stream().flatMap(config -> config.removed().stream()).collect(Collectors.toUnmodifiableSet());
    }

    private static boolean safeDirectory(Path root, Path directory) {
        Path current = root;
        for (Path segment : directory) {
            current = current.resolve(segment);
            if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) { return false; }
        }
        return true;
    }

    static FlagFiles read(Path root, FlagTable flags, @Nullable String namespace) throws IOException {
        Map<Config, String> configs = new HashMap<>();
        read(root, Path.of("rules/flags/addons"), flags, namespace, configs);
        read(root, Path.of("data/cache/config/rules/flags/addons"), flags, namespace, configs);
        return new FlagFiles(root, Map.copyOf(configs));
    }

    private static void read(Path root, Path directory, FlagTable flags, @Nullable String namespace,
                             Map<Config, String> configs) throws IOException {
        if (!safeDirectory(root, directory)) { return; }
        try (var files = Files.walk(root.resolve(directory), 2)) {
            for (Path file : files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).toList()) {
                Path path = root.relativize(file);
                if (!path.getFileName().toString().matches("(privilege|environment)-[a-z0-9_-]+[.]yml")
                        || !path.getParent().getParent().equals(directory)) { continue; }
                String owner = path.getParent().getFileName().toString();
                if (owner.equals(FlagKey.BUILTIN_NAMESPACE) || owner.equals("custom") || namespace != null && !namespace.equals(owner)) { continue; }
                String text = Files.readString(file);
                try {
                    var document = ConfigFiles.parse(path.toString(), text);
                    var entries = document.node("flags").childrenMap();
                    Set<FlagKey> removed = new java.util.HashSet<>();
                    for (Object raw : entries.keySet()) {
                        FlagKey key = FlagKey.parse(raw.toString());
                        if (owner.equals(key.namespace()) && flags.id(key) < 0) { removed.add(key); }
                    }
                    if (removed.isEmpty()) { continue; }
                    String updated = ConfigFiles.removeFlags(path.toString(), text,
                            removed.stream().map(FlagKey::asString).collect(Collectors.toSet()));
                    if (entries.size() == removed.size() && document.node("include").virtual()) { updated = ""; }
                    configs.put(new Config(path, Set.copyOf(removed), updated), text);
                } catch (ConfigException | IllegalArgumentException invalid) {
                    continue;
                }
            }
        }
    }

    Path backup(Review review) throws IOException {
        Path backups = Files.createDirectories(root.resolve("data/backups"));
        if (!Files.isDirectory(backups, LinkOption.NOFOLLOW_LINKS)) { throw new IOException(backups.toString()); }
        Path directory = Files.createTempDirectory(backups, "flags-" + review.namespace() + "-");
        try (var json = new JsonWriter(Files.newBufferedWriter(directory.resolve("rules.json"), StandardOpenOption.CREATE_NEW))) {
            json.beginObject().name("namespace").value(review.namespace());
            write(json, "flags", review.flags());
            write(json, "domains", review.domains());
            write(json, "roles", review.roles());
            write(json, "templates", review.templates());
            write(json, "requests", review.requests());
            json.endObject();
        }
        for (var entry : configs.entrySet()) {
            Files.createDirectories(directory.resolve(entry.getKey().directory()));
            Files.writeString(directory.resolve(entry.getKey().path()), entry.getValue(), StandardOpenOption.CREATE_NEW);
        }
        return directory;
    }

    private static void write(JsonWriter json, String name, Map<?, ?> values) throws IOException {
        json.name(name).beginObject();
        for (var entry : values.entrySet()) {
            Object key = entry.getKey();
            Object value = entry.getValue();
            json.name(RecordCodec.encode(key, key.getClass()).getAsString());
            json.jsonValue(RecordCodec.encode(value, value.getClass()).toString());
        }
        json.endObject();
    }

    int removeUnchanged() {
        int retained = 0;
        for (var entry : configs.entrySet()) {
            Path file = root.resolve(entry.getKey().path());
            try {
                if (safeDirectory(root, entry.getKey().directory()) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        && Files.readString(file).equals(entry.getValue())) {
                    if (entry.getKey().updated().isEmpty()) { Files.delete(file); }
                    else { Files.writeString(file, entry.getKey().updated()); }
                } else {
                    retained++;
                }
            } catch (IOException | SecurityException failure) {
                retained++;
            }
        }
        return retained;
    }
}
