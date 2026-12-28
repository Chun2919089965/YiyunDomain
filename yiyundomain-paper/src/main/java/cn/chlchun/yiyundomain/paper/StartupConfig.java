/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import cn.chlchun.yiyundomain.paper.config.StorageLayout;
import cn.chlchun.yiyundomain.storage.Dialect;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/// 下载依赖之前就要知道的两项配置。只用服务端一直自带的 SnakeYAML，其余配置之后由 `ConfigFiles` 读取和校验。
///
/// @param dialect      数据库类型，决定要下载哪个驱动
/// @param repositories 从哪些地址下载
record StartupConfig(Dialect dialect, List<String> repositories) {

    private static final String ADVANCED = "advanced/settings.yml";

    /// 服主没有写的项使用 jar 内的默认值。
    static StartupConfig read(Path directory, ClassLoader resources) throws IOException {
        StorageLayout.check(directory);
        Path storage = directory.resolve(StorageLayout.FILE);
        Object root;
        try {
            if (Files.notExists(storage)) {
                for (String name : List.of("config.yml", ADVANCED)) {
                    Path file = directory.resolve(name);
                    if (Files.isRegularFile(file) && parse(Files.readString(file)) instanceof Map<?, ?> config && config.containsKey("database")) {
                        throw new IOException(name + " 中的 database 已移至 storage.yml，请先备份并手动迁移设置");
                    }
                }
                root = bundled(StorageLayout.FILE, resources);
            } else {
                root = parse(Files.readString(storage));
            }
        } catch (YAMLException invalid) {
            throw new IOException("无法核对存储配置，请检查 storage.yml 和旧配置文件的 YAML 格式");
        }
        Object type = find(root, "database", "type");
        Object repositories = find(advanced(directory), "downloads", "repositories") instanceof List<?> list ? list
                : find(bundled(ADVANCED, resources), "downloads", "repositories");
        try {
            return new StartupConfig(Dialect.valueOf(String.valueOf(type).toUpperCase(Locale.ROOT)),
                    ((List<?>) Objects.requireNonNull(repositories)).stream().map(String::valueOf).toList());
        } catch (IllegalArgumentException invalid) {
            throw new IOException("storage.yml 必须指定 database.type，只能写 SQLITE、MYSQL、MARIADB 或 POSTGRESQL");
        }
    }

    /// 只影响从哪里下载，写坏了就用默认的地址。
    private static @Nullable Object advanced(Path directory) {
        try {
            Path file = directory.resolve(ADVANCED);
            return Files.exists(file) ? parse(Files.readString(file)) : null;
        } catch (YAMLException | IOException _) {
            return null;
        }
    }

    private static @Nullable Object bundled(String name, ClassLoader resources) throws IOException {
        try (InputStream input = Objects.requireNonNull(resources.getResourceAsStream(name), name)) {
            return parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static @Nullable Object parse(String text) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        return new Yaml(new SafeConstructor(options)).load(text);
    }

    private static @Nullable Object find(@Nullable Object root, String section, String key) {
        return root instanceof Map<?, ?> map && map.get(section) instanceof Map<?, ?> values ? values.get(key) : null;
    }
}
