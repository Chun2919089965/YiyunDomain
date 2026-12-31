/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.storage.Dialect;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StartupConfigTest {

    @TempDir
    private Path directory;

    private StartupConfig read() throws IOException {
        return StartupConfig.read(directory, getClass().getClassLoader());
    }

    private void write(String name, String text) throws IOException {
        Path file = directory.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @Test
    void missingEntriesUseTheDefaults() throws IOException {
        StartupConfig defaults = read();
        assertEquals(Dialect.SQLITE, defaults.dialect());
        assertTrue(defaults.repositories().size() > 1);
        write("config.yml", "");
        assertEquals(defaults, read());
        write("storage.yml", "database:\n  type: postgresql\n");
        assertEquals(new StartupConfig(Dialect.POSTGRESQL, defaults.repositories()), read());
        write("advanced/system.yml", "downloads:\n  repositories: ['https://example.org/']\n");
        assertEquals(List.of("https://example.org/"), read().repositories());
        write("advanced/system.yml", "downloads: [\n");
        assertEquals(defaults.repositories(), read().repositories(), "写坏了不影响启动");
    }

    @Test
    void mistakesAreReported() throws IOException {
        write("storage.yml", "database:\n  type: oracle\n");
        assertTrue(assertThrows(IOException.class, this::read).getMessage().contains("database.type"));
        write("storage.yml", "database: [\n");
        assertTrue(assertThrows(IOException.class, this::read).getMessage().contains("storage.yml"));
    }

    /// 要下载哪个驱动，和之后加载时用的数据库必须一致。
    @Test
    void brokenOrMissingStorageNeverUsesAnOldDriverOrWorkingCopy() throws IOException {
        write("data/cache/config/config.yml", "language: zh_CN\n");
        write("data/cache/config/storage.yml", "database:\n  type: MARIADB\n");
        assertThrows(IOException.class, this::read);
        for (String content : List.of("", "database: {}", "database: [", "database:\n  type: MYSQL\n  type: SQLITE\n")) {
            write("storage.yml", content);
            assertThrows(IOException.class, this::read);
        }
        Files.write(directory.resolve("storage.yml"), "# 说明\ndatabase:\n  type: MARIADB\n".getBytes(Charset.forName("GBK")));
        assertThrows(IOException.class, this::read);
    }

    @Test
    void legacyConnectionsDoNotStartAnEmptySqliteDatabase() throws IOException {
        write("config.yml", "database: { type: MARIADB }\n");
        assertTrue(assertThrows(IOException.class, this::read).getMessage().contains("storage.yml"));
        write("config.yml", "language: en_US\n");
        write("advanced/system.yml", "database: { pool-size: 10 }\n");
        assertThrows(IOException.class, this::read);
        write("network.yml", "enabled: true\n");
        write("storage.yml", "database: { type: MYSQL }\n");
        assertTrue(assertThrows(IOException.class, this::read).getMessage().contains("network.yml"));
    }
}
