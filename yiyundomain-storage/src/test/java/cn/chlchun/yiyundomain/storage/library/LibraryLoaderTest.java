/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryLoaderTest {

    private static final byte[] JAR = "jar".getBytes(StandardCharsets.UTF_8);

    /// 和 Maven 仓库一样的位置，Paper 替其他插件下载的也在这里。
    private static final String PLACE = "org/x/lib/1.0/lib-1.0.jar";

    @TempDir
    private Path directory;
    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final List<String> messages = new ArrayList<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/good/org/x/lib/1.0/lib-1.0.jar", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, JAR.length);
            exchange.getResponseBody().write(JAR);
            exchange.close();
        });
        server.createContext("/evil/", exchange -> {
            exchange.sendResponseHeaders(200, 4);
            exchange.getResponseBody().write("evil".getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private LibraryLoader loader(String... repositories) {
        String base = "http://localhost:" + server.getAddress().getPort() + "/";
        return new LibraryLoader(LibraryLoader.parse("common org.x:lib:1.0 " + LibraryLoader.sha256(JAR)
                + "\nmysql org.x:other:1.0 00\n"), directory,
                List.of(repositories).stream().map(r -> base + r).toList(), messages::add);
    }

    @Test
    void fallsBackToTheNextMirrorAndDownloadsOnlyOnce() throws IOException {
        LibraryLoader loader = loader("missing", "evil", "good");
        List<Path> files = loader.load(Set.of("common"));
        assertEquals(List.of(directory.resolve(PLACE)), files, "没有选用的分组不下载");
        assertEquals("jar", Files.readString(files.getFirst()));
        loader.load(Set.of("common"));
        assertEquals(1, requests.get());
        assertEquals(List.of("正在下载并校验 1 个运行依赖…"), messages);
    }

    @Test
    void refusesTamperedFiles() {
        assertThrows(IOException.class, () -> loader("evil").load(Set.of("common")));
        assertTrue(Files.notExists(directory.resolve(PLACE)));
    }

    @Test
    void worksOfflineWithManuallyPlacedFilesAndReplacesCorruptOnes() throws IOException {
        Files.createDirectories(directory.resolve(PLACE).getParent());
        Files.write(directory.resolve(PLACE), JAR);
        assertEquals(1, loader("missing").load(Set.of("common")).size());
        assertTrue(messages.isEmpty());
        Files.writeString(directory.resolve(PLACE), "broken");
        loader("good").load(Set.of("common"));
        assertEquals("jar", Files.readString(directory.resolve(PLACE)));
        try (var files = Files.list(directory.resolve(PLACE).getParent())) {
            assertEquals(1, files.count(), "不留下临时文件");
        }
    }

    @Test
    void theBundledManifestCoversEveryDatabase() throws IOException {
        try (var input = LibraryLoader.class.getClassLoader().getResourceAsStream(LibraryLoader.MANIFEST)) {
            String text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            Set<String> sets = Set.copyOf(LibraryLoader.parse(text).stream().map(LibraryLoader.Library::set).toList());
            assertEquals(Set.of("configurate", "common", "sqlite", "mysql", "mariadb", "postgresql"), sets);
        }
    }
}
