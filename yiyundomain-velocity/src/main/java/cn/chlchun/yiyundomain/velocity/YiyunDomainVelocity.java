/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.velocity;

import cn.chlchun.yiyundomain.core.console.StartupBanner;
import cn.chlchun.yiyundomain.network.EnvelopeCodec;
import cn.chlchun.yiyundomain.network.ProxyNode;
import cn.chlchun.yiyundomain.network.RedisTransport;
import cn.chlchun.yiyundomain.network.RelayServer;
import cn.chlchun.yiyundomain.network.Tls;
import cn.chlchun.yiyundomain.network.Transport;
import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/// Velocity 端入口（和子服部分打进同一个通用 jar）：中转后端服之间的消息，提供全网搜索和管理命令。
@Plugin(
        id = "yiyundomain",
        name = "YiyunDomain",
        version = BuildConstants.VERSION,
        description = "YiyunDomain 的 Velocity 端：消息中转、全网搜索、全网管理",
        authors = {"CHL_chun"})
public final class YiyunDomainVelocity {

    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(10);

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path directory;
    private volatile @Nullable ProxyNode node;
    private volatile java.util.Set<String> guardedServers = java.util.Set.of();
    private volatile boolean allowReadOnly;
    private @Nullable ProxyTexts texts;

    @Inject
    public YiyunDomainVelocity(ProxyServer proxy, Logger logger, @DataDirectory Path directory) {
        this.proxy = proxy;
        this.logger = logger;
        this.directory = directory;
    }

    @Subscribe
    void onProxyInitialize(ProxyInitializeEvent event) {
        long started = System.nanoTime();
        try {
            cn.chlchun.yiyundomain.core.Baseline.verify(directory);
            ProxyConfig config = ProxyConfig.load(directory);
            guardedServers = config.guardedServers();
            allowReadOnly = config.allowReadOnly();
            EnvelopeCodec codec = new EnvelopeCodec(config.secret());
            texts = new ProxyTexts(config.language(), directory);
            Transport transport = transport(config, codec);
            node = new ProxyNode(codec, transport, Clock.systemUTC(), config.offlineAfter(), COMMAND_TIMEOUT, this::discovered);
            node.start();
            proxy.getCommandManager().register(proxy.getCommandManager().metaBuilder("ydnet").plugin(this).build(),
                    new NetworkCommand(node, texts).create());
            startup(config, transport, Duration.ofNanos(System.nanoTime() - started).toMillis());
        } catch (IOException | IllegalArgumentException e) {
            logger.error("YiyunDomain 没有启用：{}。后端服会改用数据库同步，不影响领地保护", e.getMessage());
        }
    }

    private void startup(ProxyConfig config, Transport transport, long millis) {
        var version = proxy.getVersion();
        var banner = startupBanner(config, transport, version.getName() + " " + version.getVersion(), millis);
        banner.write(logger::info, parts -> {
            var message = Component.text();
            parts.forEach(part -> message.append(Component.text(part.text(), TextColor.color(part.rgb()))));
            ComponentLogger.logger(logger.getName()).info(message.build());
        });
    }

    static StartupBanner startupBanner(ProxyConfig config, Transport transport, String platform, long millis) {
        var banner = new StartupBanner(config.startup(), config.ascii(), config.colors(), config.language(),
                BuildConstants.VERSION, platform);
        String channel;
        if (transport instanceof RelayServer relay) {
            channel = config.tls() ? "TCP / TLS" : "TCP";
            banner.row(banner.local("中转", "Relay"), channel + "  ·  " + Objects.requireNonNull(config.relay()).getHostString() + ":" + relay.port());
        } else {
            channel = Objects.requireNonNull(config.redis()).tls() ? "Redis / TLS" : "Redis";
            banner.row(banner.local("通信", "Transport"), channel);
        }
        if (config.startup() == StartupBanner.Mode.DETAILED) {
            banner.row(banner.local("守卫", "Guarded servers"), String.valueOf(config.guardedServers().size()));
            banner.row(banner.local("离线判定", "Offline timeout"), config.offlineAfter().toSeconds() + " s");
        }
        boolean connected = transport.isConnected();
        String status = connected ? banner.local("跨服中转已就绪", "Relay ready")
                : banner.local("代理已启动，正在连接 Redis", "Proxy started, connecting to Redis");
        if (config.startup() == StartupBanner.Mode.MINIMAL) { status = channel + "  ·  " + status; }
        banner.finish(status, connected ? StartupBanner.Status.READY : StartupBanner.Status.CONNECTING, millis);
        return banner;
    }

    @Subscribe(priority = -100)
    void onConnect(com.velocitypowered.api.event.player.ServerPreConnectEvent event) {
        if (guardedServers.isEmpty()) { return; }
        event.getResult().getServer().ifPresent(server -> {
            String name = server.getServerInfo().getName().toLowerCase(java.util.Locale.ROOT);
            if (!guardedServers.contains(name)) { return; }
            var current = node;
            if (current == null || !current.admits(name, allowReadOnly)) {
                event.setResult(com.velocitypowered.api.event.player.ServerPreConnectEvent.ServerResult.denied());
            }
        });
    }

    private Transport transport(ProxyConfig config, EnvelopeCodec codec) throws IOException {
        if (config.redis() != null) {
            return new RedisTransport(config.redis());
        }
        Tls.Identity identity = config.tls() ? Tls.identity(directory.resolve("relay.p12")) : null;
        InetSocketAddress address = Objects.requireNonNull(config.relay());
        RelayServer relay = new RelayServer(new RelayServer.Options(address.getHostString(), address.getPort(),
                identity == null ? null : identity.context()), codec);
        if (identity != null) {
            logger.info("已开启加密。请把证书指纹填进每台后端服的 storage.yml（network.proxy.fingerprint）：{}", identity.fingerprint());
        }
        return relay;
    }

    /// 跨服传送按标识让代理切换服务器，所以标识必须和 Velocity 配置里的名字一致。
    private void discovered(ProxyNode.Backend backend) {
        if (proxy.getServer(backend.id().value()).isEmpty()) {
            logger.warn("后端服的标识 {} 不在 velocity.toml 的服务器列表里，不能跨服传送到它。请把它的 network.server-id 改成列表里的名字", backend.id());
        } else {
            logger.info("后端服 {}（{}）已加入", backend.displayName(), backend.id());
        }
    }

    @Subscribe
    void onProxyShutdown(ProxyShutdownEvent event) {
        if (node != null) {
            node.close();
        }
        if (texts != null) {
            texts.close();
        }
    }
}
