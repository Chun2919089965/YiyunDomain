package cn.chlchun.yiyundomain.paper.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

public final class StorageLayout {
    public static final String FILE = "storage.yml";

    private StorageLayout() { }

    public static void check(Path directory) throws IOException {
        if (Files.exists(directory.resolve("network.yml"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("检测到旧版 network.yml，请停服备份，将跨服设置移到 storage.yml 的 network 下，再移走旧文件");
        }
        for (String legacy : java.util.List.of("advanced/settings.yml", "advanced/access.yml")) {
            if (Files.exists(directory.resolve(legacy), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("检测到旧配置 " + legacy + "。beta.9 为新的 V1 基线，不能混用旧版或早期预览目录，请停服备份后使用全新目录与数据库");
            }
        }
        Path storage = directory.resolve(FILE);
        if (Files.isSymbolicLink(storage)) { throw new IOException("storage.yml 不能是符号链接"); }
        if (Files.notExists(storage) && (Files.exists(directory.resolve("data.db"))
                || Files.exists(directory.resolve("cache/config/config.yml")))) {
            throw new IOException("已有数据或配置副本，但缺少 storage.yml。请恢复文件并核对数据库，不能自动切换到 SQLite");
        }
    }
}
