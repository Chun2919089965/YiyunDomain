/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DominionFilesTest {

    @TempDir
    private Path directory;

    private void write(String name, String text) throws IOException {
        Path file = directory.resolve("Dominion").resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private DominionFiles load() throws ConfigException {
        return DominionFiles.load(directory.resolve("Dominion"));
    }

    @Test
    void readsDatabaseAndServer() throws Exception {
        write("config.yml", "database:\n  type: mysql\n  host: db\n  port: '3307'\n  database: claims\n  username: u\n  password: p\n"
                + "multi-server:\n  enable: true\n  server-id: 4\n");
        assertEquals("jdbc:mysql://db:3307/claims", load().database().jdbcUrl());
        assertEquals(4, load().serverId());
        write("config.yml", "database:\n  type: sqlite\nmulti-server:\n  enable: false\n  server-id: 4\n");
        assertTrue(load().database().jdbcUrl().replace('\\', '/').endsWith("Dominion/dominion.db"));
        assertNull(load().serverId());
        write("config.yml", "database:\n  type: oracle\n");
        assertThrows(ConfigException.class, () -> load().database());
    }

    @Test
    void ignoresRulesAndRejectsMissingMultiServerId() throws Exception {
        write("config.yml", "database: {type: sqlite}\nmulti-server: {enable: true}\n");
        write("flags.yml", "invalid: [");
        write("rules/limitations/default.yml", "invalid: [");
        assertTrue(load().database().jdbcUrl().endsWith("dominion.db"));
        assertThrows(ConfigException.class, () -> load().serverId());
    }
}
