/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.NetworkStore;
import cn.chlchun.yiyundomain.network.Envelope;
import cn.chlchun.yiyundomain.network.EnvelopeCodec;
import cn.chlchun.yiyundomain.network.NetworkNode;
import cn.chlchun.yiyundomain.network.RedisTransport;
import cn.chlchun.yiyundomain.network.RelayTransport;
import cn.chlchun.yiyundomain.network.Transport;
import cn.chlchun.yiyundomain.storage.Dialect;
import java.time.Clock;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

public record NetworkConfig(
        ServerId server,
        String displayName,
        boolean enabled,
        Kind transport,
        String secret,
        RedisTransport.Options redis,
        RelayTransport.Options proxy,
        Duration poll,
        Duration heartbeat,
        Duration offlineAfter,
        Duration teleportTimeout) {

    /// 怎样传递消息。
    public enum Kind {
        REDIS,
        PROXY,
        DATABASE
    }

    private static final String FILE = ConfigFiles.STORAGE;
    /// 对账的间隔。
    private static final Duration RECONCILE = Duration.ofMinutes(1);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    public static NetworkConfig load(ConfigurationNode root, Dialect database) throws ConfigException {
        ServerId server;
        try {
            server = new ServerId(root.node("server-id").getString(""));
        } catch (IllegalArgumentException e) {
            throw new ConfigException(FILE, "network.server-id", e.getMessage());
        }
        boolean enabled = ConfigFiles.map(FILE, root.node("enabled"), Boolean.class);
        Kind transport = ConfigFiles.map(FILE, root.node("transport"), Kind.class);
        String secret = root.node("secret").getString("");
        String name = root.node("display-name").getString("");
        ConfigurationNode redis = root.node("redis");
        ConfigurationNode proxy = root.node("proxy");
        ConfigurationNode timing = root.node("timing");
        NetworkConfig config = new NetworkConfig(server, name.isBlank() ? server.value() : name, enabled, transport, secret,
                new RedisTransport.Options(redis.node("host").getString("localhost"), port(redis.node("port")),
                        ConfigFiles.map(FILE, redis.node("tls"), Boolean.class), blankToNull(redis.node("username")), blankToNull(redis.node("password")),
                        redis.node("channel").getString("yiyundomain")),
                new RelayTransport.Options(proxy.node("host").getString("localhost"), port(proxy.node("port")),
                        blankToNull(proxy.node("fingerprint"))),
                seconds(timing.node("poll-seconds")), seconds(timing.node("heartbeat-seconds")), seconds(timing.node("offline-seconds")),
                seconds(timing.node("teleport-seconds")));
        if (enabled) {
            Settings.require(!server.value().startsWith(Envelope.PROXY_PREFIX), FILE, "network.server-id", "这个名字留给代理使用");
            Settings.require(config.displayName.length() <= 64, FILE, "network.display-name", "最多 64 个字符");
            Settings.require(database != Dialect.SQLITE, FILE, "network.enabled",
                    "群组服需要共用数据库，SQLite 只能单服使用。请将 database.type 改为 MYSQL、MARIADB 或 POSTGRESQL");
            Settings.require(!secret.isBlank() && secret.length() >= EnvelopeCodec.MIN_SECRET, FILE, "network.secret",
                    "至少 " + EnvelopeCodec.MIN_SECRET + " 个字符，并且所有服务器相同");
            Settings.require(config.offlineAfter.compareTo(config.heartbeat.multipliedBy(2)) >= 0, FILE,
                    "network.timing.offline-seconds", "至少是 heartbeat-seconds 的 2 倍");
        }
        return config;
    }

    @Override public String toString() {
        return "NetworkConfig[server=" + server + ", enabled=" + enabled + ", transport=" + transport + "]";
    }

    /// 本服的节点；没有加入群组服时为空。
    public @Nullable NetworkNode node(NetworkStore store) {
        if (!enabled) {
            return null;
        }
        EnvelopeCodec codec = new EnvelopeCodec(secret);
        Transport bus = switch (transport) {
            case REDIS -> new RedisTransport(redis);
            case PROXY -> new RelayTransport(proxy, server, codec);
            case DATABASE -> Transport.NONE;
        };
        return new NetworkNode(new NetworkNode.Options(server, displayName, heartbeat, offlineAfter, poll, RECONCILE,
                REQUEST_TIMEOUT), store, codec, bus, Clock.systemUTC());
    }

    private static @Nullable String blankToNull(ConfigurationNode node) {
        String value = node.getString("");
        return value.isBlank() ? null : value;
    }

    private static int port(ConfigurationNode node) throws ConfigException {
        int port = ConfigFiles.map(FILE, node, Integer.class);
        Settings.require(port >= 1 && port <= 65535, FILE, ConfigFiles.path(node), "必须在 1 到 65535 之间");
        return port;
    }

    private static Duration seconds(ConfigurationNode node) throws ConfigException {
        int seconds = ConfigFiles.map(FILE, node, Integer.class);
        Settings.require(seconds >= 1 && seconds <= 3600, FILE, ConfigFiles.path(node), "必须在 1 到 3600 之间");
        return Duration.ofSeconds(seconds);
    }
}
