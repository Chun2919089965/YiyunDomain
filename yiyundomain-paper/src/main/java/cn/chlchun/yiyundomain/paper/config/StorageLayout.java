package cn.chlchun.yiyundomain.paper.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

public final class StorageLayout {
    public static final String FILE = "storage.yml";

    private StorageLayout() { }

    public static void check(Path directory) throws IOException {
        for (String legacy : java.util.List.of("network.yml", "advanced/settings.yml", "advanced/access.yml")) {
            if (Files.exists(directory.resolve(legacy), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("检测到旧配置 " + legacy + "。不支持旧版配置，请停服完整备份后使用全新目录");
            }
        }
        Path storage = directory.resolve(FILE);
        if (Files.isSymbolicLink(storage)) { throw new IOException("storage.yml 不能是符号链接"); }
        if (Files.notExists(storage) && (Files.exists(directory.resolve("data.db"))
                || Files.exists(directory.resolve("data/data.db")) || Files.exists(directory.resolve("data/cache/config/config.yml"))
                || Files.exists(directory.resolve("cache/config/config.yml")))) {
            throw new IOException("已有数据或配置副本，但缺少 storage.yml。请恢复文件并核对数据库，不能自动切换到 SQLite");
        }
    }
}
