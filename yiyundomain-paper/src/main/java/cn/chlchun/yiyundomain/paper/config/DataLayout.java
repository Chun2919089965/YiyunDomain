package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.Baseline;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;

public final class DataLayout {
    private static final List<String> ROOT_CONFLICTS = List.of("baseline.txt", "operations", "cache", "backups", "exports",
            "reports", "import", "flags", "limitations", "worlds", "roles.yml", "maps.yml", "borders.yml", "access.yml",
            "backup.yml", "presentation.yml", "updates.yml", "data.db", "data.db-wal", "data.db-shm", "data.db-journal");

    private DataLayout() { }

    public static void prepare(Path root, ClassLoader resources) throws IOException, ConfigException {
        Files.createDirectories(root);
        Path data = root.resolve("data");
        if (exists(root.resolve(".layout-pending")) || exists(root.resolve(".config-upgrade-pending"))) {
            throw new IOException("上次升级中断，请停服核对升级标记与备份，不要手动补写基线");
        }
        for (String name : List.of("data", "advanced", "rules", "data/cache", "data/backups", "data/recovery", "data/logs",
                "data/data.db", "data/data.db-wal", "data/data.db-shm", "data/data.db-journal")) {
            if (Files.isSymbolicLink(root.resolve(name))) { throw new IOException("数据路径不能是链接：" + name); }
        }
        if (!exists(data.resolve("baseline.txt"))) {
            try (var files = Files.list(root)) {
                if (files.findAny().isPresent()) {
                    throw new IOException("非空目录缺少 data/baseline.txt，不支持旧版配置。请停服完整备份，使用全新目录；不要补写标识");
                }
            }
            Baseline.verify(data);
            return;
        }
        Baseline.verify(data);
        for (String name : ROOT_CONFLICTS) {
            if (exists(root.resolve(name))) { throw new IOException("检测到新旧目录混用，请停服备份并核对：" + name); }
        }
        StorageLayout.check(root);
        Path database = data.resolve("data.db");
        if (Files.isRegularFile(database) && Files.size(database) > 0) { return; }
        try (var files = Files.list(data)) {
            if (files.allMatch(path -> path.getFileName().toString().equals("baseline.txt"))) { return; }
        }
        var files = new ConfigFiles(root, resources);
        if (!exists(root.resolve(ConfigFiles.STORAGE)) || files.read(ConfigFiles.STORAGE, KnownKeys.ANY)
                .node("database", "type").getString("").equalsIgnoreCase("SQLITE")) {
            throw new IOException("已有安装的 data/data.db 缺失或为空，拒绝创建空库。请停服核对 storage.yml 和数据库备份");
        }
    }

    private static boolean exists(Path path) { return !Files.notExists(path, LinkOption.NOFOLLOW_LINKS); }
}
