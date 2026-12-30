/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.network;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.NetworkStore;
import cn.chlchun.yiyundomain.core.network.WorldRecord;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.network.Message;
import cn.chlchun.yiyundomain.network.NetworkHandler;
import cn.chlchun.yiyundomain.network.NetworkNode;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.jspecify.annotations.Nullable;

/// 群组服在平台层的入口。没有加入群组服时，所有领地都是本服的，其他方法什么也不做。
public final class Network implements NetworkHandler {

    private final YiyunDomainPlatform platform;
    private final @Nullable NetworkNode node;
    private final Crossings crossings;
    /// 服务器的显示名，随心跳更新。
    private volatile Map<ServerId, Peer> peers = Map.of();

    public Network(YiyunDomainPlatform platform, @Nullable NetworkNode node, NetworkStore store) {
        this.platform = platform;
        this.node = node;
        this.crossings = new Crossings(platform, this, store);
    }

    /// 在写线程启动之后调用。
    public void start() throws StoreException {
        if (node == null) {
            return;
        }
        node.start(platform.writer(), platform.services(), this);
        registryChanged();
        registerWorlds();
        crossings.start();
        Set<ServerId> known = peers.keySet();
        platform.snapshot().records().stream().map(record -> record.domain().server()).filter(server -> !known.contains(server))
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting())).forEach((server, count) ->
                        platform.plugin().getSLF4JLogger().warn("有 {} 块领地属于没有登记过的服务器 {}，现在没有服务器保护它们。"
                                + "如果是改了 server-id，请在这台服上执行 /yd admin migrate {}", count, server, server));
    }

    public void registerWorlds() {
        if (node != null) {
            node.worlds(Bukkit.getWorlds().stream().map(world -> new WorldRecord(node.server(), world.getUID(), world.getName(),
                    new WorldBounds(world.getMinHeight(), world.getMaxHeight() - 1))).toList());
        }
    }

    /// 在写线程停止之后调用。
    public void stop() {
        if (node != null) {
            node.close();
        }
    }

    public Crossings crossings() {
        return crossings;
    }

    // ———————————————————————— 查询 ————————————————————————

    public boolean isEnabled() {
        return node != null;
    }

    public @Nullable NetworkNode node() {
        return node;
    }

    public ServerId self() {
        return platform.settings().server();
    }

    /// 这块领地是否在其他服务器上。
    public boolean isRemote(Domain domain) {
        return !platform.snapshot().isLocal(domain);
    }

    public boolean isOnline(ServerId server) {
        return node == null || node.isOnline(server);
    }

    public List<Peer> peers() {
        return node == null ? List.of() : node.peers();
    }

    public String displayName(ServerId server) {
        Peer peer = peers.get(server);
        return peer == null ? server.value() : peer.displayName();
    }

    /// 页面上的标注，例如"远程：生存2（在线）"；本服的领地为空。
    ///
    /// @param steward 查看者能否在它离线时代管
    public @Nullable Component label(Domain domain, boolean steward) {
        if (!isRemote(domain)) {
            return null;
        }
        return text(isOnline(domain.server()) ? "network.remote.online" : steward ? "network.remote.steward"
                : "network.remote.offline", arg("server", displayName(domain.server())));
    }

    /// 世界名；其他服务器的世界从登记里查。都没有时为空。
    public @Nullable String worldName(UUID world) {
        World loaded = Bukkit.getWorld(world);
        WorldRecord remote = loaded != null || node == null ? null : node.world(world);
        return loaded != null ? loaded.getName() : remote == null ? null : remote.name();
    }

    /// 世界的高度范围；哪里都没有这个世界时为空。
    public @Nullable WorldBounds height(Domain domain) {
        World loaded = isRemote(domain) ? null : Bukkit.getWorld(domain.world());
        WorldRecord remote = node == null ? null : node.world(domain.world());
        return loaded != null ? new WorldBounds(loaded.getMinHeight(), loaded.getMaxHeight() - 1)
                : remote == null ? null : remote.height();
    }

    // ———————————————————————— 玩家 ————————————————————————

    public void broadcast(Message message) {
        if (node != null) {
            node.send(null, message);
        }
    }

    @Override
    public Message.Health health() {
        return platform.ready() ? Message.Health.valueOf(platform.health()) : Message.Health.STARTING;
    }

    @Override
    public int players() {
        return Bukkit.getOnlinePlayers().size();
    }

    @Override
    public java.util.concurrent.CompletionStage<String> addon(ServerId sender, UUID id, Message.AddonRequest request) {
        var incoming = new cn.chlchun.yiyundomain.api.DomainNetwork.Request(id, sender.value(), request.channel(),
                request.version(), request.payload());
        return platform.extensions().receive(incoming);
    }

    @Override
    public void playerSeen(ServerId server, Message.PlayerSeen seen) {
        platform.sessions().seenElsewhere(server, seen);
        if (seen.online()) {
            platform.services().inactivity().returned(seen.player());
        }
    }

    @Override
    public void preferences(Message.PreferencesChanged changed) {
        platform.sessions().preferencesElsewhere(changed.player(), changed.preferences());
    }

    @Override
    public void ticketClosed(Message.TicketClosed closed) {
        crossings.closed(closed);
    }

    @Override
    public Map<UUID, String> names(Set<UUID> players) {
        Map<UUID, String> names = new HashMap<>();
        players.stream().filter(platform.names()::isKnown).forEach(player -> names.put(player, platform.names().name(player)));
        return names;
    }

    @Override
    public CompletableFuture<List<String>> console(Message.ConsoleRequest request) {
        return platform.adminCommands().remote(request.actor(), request.line(), Locale.forLanguageTag(request.locale()));
    }

    @Override
    public void registryChanged() {
        Map<ServerId, Peer> updated = new HashMap<>();
        peers().forEach(peer -> updated.put(peer.id(), peer));
        peers = Map.copyOf(updated);
    }
}
