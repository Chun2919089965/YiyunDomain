/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.velocity;

import cn.chlchun.yiyundomain.core.config.BlockYaml;
import cn.chlchun.yiyundomain.core.console.StartupBanner;
import cn.chlchun.yiyundomain.network.EnvelopeCodec;
import cn.chlchun.yiyundomain.network.RedisTransport;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

/// 代理端的 `config.yml`。
///
/// @param relay 中转方式的监听地址；使用 Redis 时为空
/// @param redis 使用 Redis 时的连接；中转时为空
/// @param tls   中转连接是否加密
record ProxyConfig(String secret, @Nullable InetSocketAddress relay, RedisTransport.@Nullable Options redis, boolean tls, Locale language,
                   Duration offlineAfter, java.util.Set<String> guardedServers, boolean allowReadOnly,
                   StartupBanner.Mode startup, boolean ascii, boolean colors) {

    /// 读取配置；第一次启动时生成，并写入随机密钥。
    static ProxyConfig load(Path directory) throws IOException {
        Path file = directory.resolve("config.yml");
        if (Files.isSymbolicLink(file)) { throw new IOException("配置文件不能是链接"); }
        if (Files.notExists(file)) {
            Files.createDirectories(directory);
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            try (InputStream template = Objects.requireNonNull(ProxyConfig.class.getResourceAsStream("/velocity/config.yml"))) {
                Files.writeString(file, new String(template.readAllBytes(), StandardCharsets.UTF_8)
                        .replace("{secret}", HexFormat.of().formatHex(random)));
            }
            restrict(file);
        }
        String original = Files.readString(file);
        ConfigurationNode root;
        try {
            root = YamlConfigurationLoader.builder().source(() -> new java.io.BufferedReader(new java.io.StringReader(original))).build().load();
        } catch (org.spongepowered.configurate.ConfigurateException invalid) {
            throw new IOException("config.yml: YAML 格式不正确，请检查缩进和引号");
        }
        var field = root.node("schema-version");
        String version = field.virtual() ? "1" : field.getString("");
        String expanded = BlockYaml.expand(original);
        var key = java.util.regex.Pattern.compile("(?m)^(?:['\"]?schema-version['\"]?)[ \\t]*:");
        if (key.matcher(expanded).results().count() != (field.virtual() ? 0 : 1) || !version.equals("1")) {
            throw new IOException("config.yml: schema-version 无效、重复或来自更新版本");
        }
        ProxyConfig config = read(root.copy());
        boolean unversioned = field.virtual();
        if (unversioned || !expanded.equals(original)) {
            String newline = original.contains("\r\n") ? "\r\n" : "\n";
            String updated = unversioned ? "schema-version: 1" + newline + expanded : expanded;
            var verified = YamlConfigurationLoader.builder().source(() -> new java.io.BufferedReader(new java.io.StringReader(updated))).build().load();
            if (unversioned) { field.raw(1); }
            if (!Objects.equals(root.raw(), verified.raw()) || !config.equals(read(verified)) || verified.node("schema-version").getInt() != 1) {
                throw new IOException("升级校验失败");
            }
            replace(file, original, updated, unversioned ? "config-unversioned-" : "config-format-");
        }
        return config;
    }

    static void replace(Path file, String original, String updated, String prefix) throws IOException {
        Path backup = Files.createTempFile(file.getParent(), prefix, ".bak");
        Path pending = Files.createTempFile(file.getParent(), prefix, ".tmp");
        try {
            restrict(backup);
            restrict(pending);
            Files.writeString(backup, original);
            Files.writeString(pending, updated);
            if (!original.equals(Files.readString(backup)) || !updated.equals(Files.readString(pending))) { throw new IOException("升级校验失败"); }
            if (Files.isSymbolicLink(file) || !original.equals(Files.readString(file))) { throw new IOException("配置文件已改变"); }
            Files.move(pending, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(pending); }
    }

    /// 文件里有密钥，只让运行代理的用户读取。不支持这种权限的系统（Windows）上不处理。
    private static void restrict(Path file) throws IOException {
        if (Files.getFileStore(file).supportsFileAttributeView(PosixFileAttributeView.class)) {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        }
    }

    private static ProxyConfig read(ConfigurationNode root) throws IOException {
        String secret = credential(root, "secret", "secret-env");
        if (secret.length() < EnvelopeCodec.MIN_SECRET) {
            throw new IOException("config.yml: secret 至少 " + EnvelopeCodec.MIN_SECRET + " 个字符");
        }
        String transport = root.node("transport").getString("PROXY").toUpperCase(Locale.ROOT);
        ConfigurationNode proxy = root.node("proxy");
        ConfigurationNode redis = root.node("redis");
        String password = credential(redis, "password", "redis.password-env");
        if (!transport.equals("PROXY") && !transport.equals("REDIS")) {
            throw new IOException("config.yml: transport 只能是 PROXY 或 REDIS，现在是 " + transport);
        }
        boolean relayed = transport.equals("PROXY");
        var guard = root.node("guarded-servers");
        var allowReadOnly = root.node("guard-allow-read-only");
        if (!allowReadOnly.virtual() && !(allowReadOnly.rawScalar() instanceof Boolean)) {
            throw new IOException("guard-allow-read-only 必须为 true 或 false");
        }
        if (!guard.virtual() && !guard.isList()) { throw new IOException("guarded-servers 必须为列表"); }
        var servers = new java.util.HashSet<String>();
        for (var value : guard.childrenList()) {
            String name = value.getString("");
            if (!name.matches("[a-zA-Z0-9_.-]{1,64}")) { throw new IOException("guarded-servers 中的服务器名无效"); }
            servers.add(name.toLowerCase(Locale.ROOT));
        }
        var logging = root.node("logging");
        if (!logging.virtual() && !logging.isMap()) { throw new IOException("config.yml: logging 应为配置节"); }
        return new ProxyConfig(secret,
                relayed ? new InetSocketAddress(proxy.node("host").getString("127.0.0.1"), port(proxy, 25580)) : null,
                relayed ? null : new RedisTransport.Options(redis.node("host").getString("localhost"), port(redis, 6379),
                        redis.node("tls").getBoolean(), blankToNull(redis.node("username")), password.isBlank() ? null : password,
                        redis.node("channel").getString("yiyundomain")),
                proxy.node("tls").getBoolean(),
                root.node("language").getString("zh_CN").startsWith("zh") ? Locale.SIMPLIFIED_CHINESE : Locale.US,
                Duration.ofSeconds(Math.clamp(root.node("offline-seconds").getInt(45), 5, 3600)), java.util.Set.copyOf(servers),
                allowReadOnly.getBoolean(false),
                logging.node("startup").get(StartupBanner.Mode.class, StartupBanner.Mode.STANDARD),
                logging.node("ascii").get(Boolean.class, true), logging.node("colors").get(Boolean.class, true));
    }

    private static String credential(ConfigurationNode section, String key, String path) throws IOException {
        var literal = section.node(key);
        var variable = section.node(key + "-env");
        if (literal.isList() || literal.isMap() || variable.isList() || variable.isMap()) {
            throw new IOException("config.yml: " + path + " 凭据和环境变量名必须为文本");
        }
        try {
            return cn.chlchun.yiyundomain.network.Credential.resolve(literal.getString(""), variable.getString(""));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("config.yml: " + path + " " + invalid.getMessage());
        }
    }

    private static int port(ConfigurationNode section, int fallback) throws IOException {
        int port = section.node("port").getInt(fallback);
        if (port < 1 || port > 65535) {
            throw new IOException("config.yml: " + section.key() + ".port 必须在 1 到 65535 之间");
        }
        return port;
    }

    private static @Nullable String blankToNull(ConfigurationNode node) {
        String value = node.getString("");
        return value.isBlank() ? null : value;
    }

    /// 不输出密钥。
    @Override
    public String toString() {
        return "ProxyConfig[relay=" + relay + ", redis=" + (redis != null) + ", tls=" + tls + "]";
    }
}
