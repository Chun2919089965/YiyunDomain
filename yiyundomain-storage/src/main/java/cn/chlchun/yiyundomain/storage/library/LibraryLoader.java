/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage.library;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/// 按 jar 内置清单准备第三方库：放在服务端的 `libraries/` 下，缺少时从镜像下载，SHA-256 不符时拒绝使用。
///
/// 目录结构和 Maven 仓库一样，服务端和其他插件的依赖也在那里，已经有的同一个文件直接用。
/// 离线服务器可以把清单里的 jar 手动放进去。只依赖 JDK，子服和代理共用。
public final class LibraryLoader {

    static final String MANIFEST = "cn/chlchun/yiyundomain/libs/libraries.txt";

    private final List<Library> manifest;
    private final Path directory;
    private final List<String> repositories;
    private final Consumer<String> log;

    /// @param directory    按 Maven 仓库的结构存放依赖的目录
    /// @param repositories Maven 仓库地址，按顺序尝试
    public LibraryLoader(ClassLoader resources, Path directory, List<String> repositories, Consumer<String> log)
            throws IOException {
        this(readManifest(resources), directory, repositories, log);
    }

    LibraryLoader(List<Library> manifest, Path directory, List<String> repositories, Consumer<String> log) {
        this.manifest = manifest;
        this.directory = directory;
        this.repositories = repositories.stream().map(r -> r.endsWith("/") ? r : r + "/").toList();
        this.log = log;
    }

    record Library(String set, String group, String artifact, String version, String sha256) {
        String fileName() {
            return artifact + "-" + version + ".jar";
        }

        String path() {
            return group.replace('.', '/') + "/" + artifact + "/" + version + "/" + fileName();
        }
    }

    /// 准备好这些分组的全部库，返回本地路径。
    public List<Path> load(Collection<String> sets) throws IOException {
        Map<String, Library> needed = new LinkedHashMap<>();
        manifest.stream().filter(library -> sets.contains(library.set()))
                .forEach(library -> needed.putIfAbsent(library.path(), library));
        List<Path> files = new ArrayList<>();
        List<Library> missing = new ArrayList<>();
        for (Library library : needed.values()) {
            Path file = directory.resolve(library.path());
            if (!Files.isRegularFile(file) || !sha256(Files.readAllBytes(file)).equals(library.sha256())) {
                missing.add(library);
            }
            files.add(file);
        }
        if (missing.isEmpty()) { return files; }
        log.accept("正在下载并校验 " + missing.size() + " 个运行依赖…");
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build()) {
            for (Library library : missing) {
                download(client, library, directory.resolve(library.path()));
            }
        }
        return files;
    }

    private void download(HttpClient client, Library library, Path target) throws IOException {
        IOException failure = new IOException("无法下载 " + library.fileName() + "。可以在 advanced/settings.yml 的 downloads.repositories"
                + " 中更换镜像，或手动把它放到 " + target + "（SHA-256: " + library.sha256() + "）");
        Files.createDirectories(target.getParent());
        for (String repository : repositories) {
            URI uri = URI.create(repository + library.path());
            try {
                HttpResponse<byte[]> response = client.send(
                        HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(2)).build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() != 200) {
                    throw new IOException(uri + " 返回 " + response.statusCode());
                }
                String actual = sha256(response.body());
                if (!actual.equals(library.sha256())) {
                    throw new IOException(uri + " 校验失败: " + actual);
                }
                Path temporary = Files.createTempFile(target.getParent(), library.artifact(), ".tmp");
                try {
                    Files.write(temporary, response.body());
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(temporary);
                }
                return;
            } catch (IOException e) {
                failure.addSuppressed(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("下载被中断", e);
            }
        }
        throw failure;
    }

    private static List<Library> readManifest(ClassLoader loader) throws IOException {
        try (InputStream input = loader.getResourceAsStream(MANIFEST)) {
            if (input == null) {
                throw new IOException("jar 中缺少依赖清单 " + MANIFEST);
            }
            return parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    static List<Library> parse(String text) {
        return text.lines().filter(line -> !line.isBlank()).map(line -> {
            String[] fields = line.split(" ");
            String[] module = fields[1].split(":");
            return new Library(fields[0], module[0], module[1], module[2], fields[2]);
        }).toList();
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
