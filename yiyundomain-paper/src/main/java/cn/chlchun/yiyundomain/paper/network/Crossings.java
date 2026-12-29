/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.network;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.DomainOperations.TeleportResult;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.NetworkStore;
import cn.chlchun.yiyundomain.core.network.Ticket;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.network.Message;
import cn.chlchun.yiyundomain.network.NetworkNode;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.text.Texts;
import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/// 跨服传送：先取票，再在玩家线程核对目标服权限。
///
/// 费用由出发的服务器收取。没有到达，或者到达后被拒绝，都由出发的服务器退还。
public final class Crossings implements Listener {

    /// Velocity 和 BungeeCord 都支持的插件消息通道。
    private static final String CHANNEL = "BungeeCord";
    /// 出发的服务器崩溃时没有人作废票据，过期这么久之后不再使用。
    private static final Duration GRACE = Duration.ofMinutes(1);

    private record Departure(UUID player, String name, DomainId domain, Money cost) {
    }

    private final YiyunDomainPlatform platform;
    private final Network network;
    private final NetworkStore store;
    private final Map<UUID, Departure> departures = new ConcurrentHashMap<>();
    private final Map<UUID, Ticket> arrivals = new ConcurrentHashMap<>();

    Crossings(YiyunDomainPlatform platform, Network network, NetworkStore store) {
        this.platform = platform;
        this.network = network;
        this.store = store;
    }

    void start() {
        platform.plugin().getServer().getMessenger().registerOutgoingPluginChannel(platform.plugin(), CHANNEL);
        platform.plugin().getServer().getPluginManager().registerEvents(this, platform.plugin());
    }

    // ———————————————————————— 出发 ————————————————————————

    /// 已经通过权限、冷却和余额检查。在玩家线程上调用。
    public void depart(Player player, Domain domain, Ticket.Action action, boolean bypass, Money cost, UUID operation, int request) {
        ServerId target = domain.server();
        if (!network.isOnline(target)) {
            platform.messages().send(player, "tp.server_offline", arg("server", network.displayName(target)));
            platform.extensions().events().teleport(operation, player.getUniqueId(), domain.id(), network.self().value(),
                    target.value(), TeleportResult.SERVER_OFFLINE);
            return;
        }
        UUID id = player.getUniqueId();
        String name = player.getName();
        Duration timeout = platform.settings().network().teleportTimeout();
        platform.service().charge(id, name, domain.id(), "teleport", cost).whenComplete((paid, failure) -> {
            if (failure != null || !paid.isOk()) {
                platform.extensions().events().teleport(operation, id, domain.id(), network.self().value(),
                        target.value(), TeleportResult.PAYMENT_FAILED);
                if (failure != null) {
                    platform.plugin().getSLF4JLogger().error("跨服传送扣款失败: {}", operation, failure);
                    platform.schedulers().entity(player, () -> platform.messages().send(player, "tp.failed"));
                } else {
                    platform.schedulers().entity(player, () -> platform.messages().fail(player, platform.failures(paid.error())));
                }
                return;
            }
            Ticket ticket = new Ticket(operation, id, domain.id(), network.self(), target, action, bypass, cost,
                    Instant.now().plus(timeout).truncatedTo(ChronoUnit.MILLIS));
            departures.put(ticket.id(), new Departure(id, name, domain.id(), cost));
            platform.schedulers().entity(player, () -> {
                if (!validDeparture(player, domain, ticket, request)) {
                    refund(ticket.id());
                    report(ticket, TeleportResult.DENIED);
                    platform.messages().fail(player, text("denied.teleport", arg("domain", Texts.domain(domain))));
                    return;
                }
                platform.schedulers().io("写入传送票据", () -> offer(player, domain, ticket, request, timeout));
            }, () -> {
                refund(ticket.id());
                report(ticket, TeleportResult.OFFLINE);
            });
        });
    }

    private boolean validDeparture(Player player, Domain domain, Ticket ticket, int request) {
        return ticket.expiresAt().isAfter(Instant.now()) && network.isOnline(ticket.target())
                && platform.teleports().validDeparture(player, domain, ticket.bypass(), ticket.cost(), request);
    }

    private void offer(Player player, Domain domain, Ticket ticket, int request, Duration timeout) throws StoreException {
        try {
            store.offer(ticket);
        } catch (StoreException failure) {
            refund(ticket.id());
            report(ticket, TeleportResult.STORAGE_FAILED);
            platform.schedulers().entity(player, () -> platform.messages().send(player, "failure.storage"));
            throw failure;
        }
        platform.schedulers().entity(player, () -> {
            if (!validDeparture(player, domain, ticket, request)) {
                cancel(ticket, TeleportResult.DENIED);
                platform.messages().fail(player, text("denied.teleport", arg("domain", Texts.domain(domain))));
                return;
            }
            platform.messages().actionBar(player, text("tp.crossing", arg("server", network.displayName(ticket.target()))));
            player.sendPluginMessage(platform.plugin(), CHANNEL, connect(ticket.target()));
        }, () -> cancel(ticket, TeleportResult.OFFLINE));
        platform.schedulers().asyncLater(timeout, () -> platform.schedulers().io("作废传送票据", () -> expire(player, ticket)));
    }

    private void cancel(Ticket ticket, TeleportResult result) {
        platform.schedulers().io("取消失效传送", () -> {
            if (store.cancel(ticket.id())) {
                refund(ticket.id());
                report(ticket, result);
            }
        });
    }

    private static byte[] connect(ServerId server) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeUTF("Connect");
            out.writeUTF(server.value());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    /// 票据还在，说明玩家没有到达。
    private void expire(Player player, Ticket ticket) throws StoreException {
        if (!store.cancel(ticket.id())) {
            // 已经被取走。目标服会告诉我们结果；没有收到就当作成功。
            platform.schedulers().asyncLater(GRACE, () -> departures.remove(ticket.id()));
            return;
        }
        // 钱真的退回去了才说已经退款。
        refund(ticket.id()).thenAccept(refunded -> platform.schedulers().entity(player, () -> platform.messages().send(player,
                refunded ? "tp.no_arrival_refunded" : "tp.no_arrival", arg("server", network.displayName(ticket.target())))));
        report(ticket, TeleportResult.TIMED_OUT);
    }

    /// @return 退款成功时为 `true`；不用退，或者没有退成时为 `false`
    private CompletableFuture<Boolean> refund(UUID ticket) {
        Departure departure = departures.remove(ticket);
        if (departure == null || departure.cost().isZero()) {
            return CompletableFuture.completedFuture(false);
        }
        return platform.service().refund(departure.player(), departure.name(), departure.domain(), "teleport", departure.cost())
                .handle((result, error) -> {
                    boolean refunded = error == null && result.isOk();
                    if (!refunded) {
                        platform.plugin().getSLF4JLogger().error("传送没有成功，但是没能把 {} 退给 {}: {}", departure.cost(), departure.name(),
                                error == null ? result.error() : error);
                    }
                    return refunded;
                });
    }

    void closed(Message.TicketClosed closed) {
        if (closed.reason() == null) {
            departures.remove(closed.ticket());
        } else {
            refund(closed.ticket());
        }
    }

    // ———————————————————————— 到达 ————————————————————————

    /// 进入世界之前调用，不在主线程上，可以访问数据库。
    @EventHandler(priority = EventPriority.HIGH)
    void onSpawn(AsyncPlayerSpawnLocationEvent event) {
        UUID player = event.getConnection().getProfile().getId();
        if (player == null) {
            return;
        }
        try {
            Ticket ticket = store.take(player, network.self());
            Ticket previous = arrivals.remove(player);
            if (previous != null) { finish(previous, TeleportResult.SUPERSEDED); }
            if (ticket == null) { return; }
            arrivals.put(player, ticket);
            platform.schedulers().asyncLater(GRACE, () -> {
                if (arrivals.remove(player, ticket)) { finish(ticket, TeleportResult.TIMED_OUT); }
            });
        } catch (StoreException e) {
            platform.plugin().getSLF4JLogger().error("读取传送票据失败", e);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Ticket ticket = arrivals.remove(player.getUniqueId());
        if (ticket == null) { return; }
        platform.schedulers().entityLater(player, 1, () -> {
            var snapshot = platform.snapshot();
            Domain domain = snapshot.domain(ticket.domain());
            if (domain == null || !snapshot.isLocal(domain) || !ticket.expiresAt().isAfter(Instant.now())) {
                finish(ticket, domain == null || !snapshot.isLocal(domain) ? TeleportResult.UNAVAILABLE : TeleportResult.TIMED_OUT);
                platform.messages().fail(player, text("failure.not_found"));
                return;
            }
            if (!platform.teleports().stillAllowed(player, domain, ticket.bypass(), true)) {
                finish(ticket, TeleportResult.DENIED);
                platform.messages().fail(player, text("denied.teleport", arg("domain", Texts.domain(domain))));
                return;
            }
            platform.teleports().arrive(player, domain, ticket, result -> {
                finish(ticket, result);
                if (result == TeleportResult.ARRIVED || result == TeleportResult.FAILED || result == TeleportResult.DENIED
                        || result == TeleportResult.TIMED_OUT) {
                    platform.schedulers().entity(player, () -> {
                        if (result != TeleportResult.ARRIVED) {
                            platform.messages().send(player, "tp.failed", arg("domain", Texts.domain(domain)));
                            return;
                        }
                        platform.messages().send(player, "tp.done", arg("domain", Texts.domain(domain)));
                        if (platform.teleports().stillAllowed(player, domain, ticket.bypass(), true)) { act(player, domain, ticket); }
                    });
                }
            });
        }, () -> finish(ticket, TeleportResult.OFFLINE));
    }

    private void finish(Ticket ticket, TeleportResult result) {
        NetworkNode node = network.node();
        if (node != null) {
            node.send(ticket.origin(), new Message.TicketClosed(ticket.id(), ticket.player(),
                    result == TeleportResult.ARRIVED ? null : result.name()));
        }
        report(ticket, result);
    }

    private void report(Ticket ticket, TeleportResult result) {
        platform.extensions().events().teleport(ticket.id(), ticket.player(), ticket.domain(),
                ticket.origin().value(), ticket.target().value(), result);
    }

    private void act(Player player, Domain domain, Ticket ticket) {
        switch (ticket.action()) {
            case NONE -> { }
            case BORDER -> platform.editor().inspect(player, domain);
            case RESIZE -> {
                if (platform.editor().beginArrival(player, domain, ticket.bypass())) { platform.editor().panel(player); }
            }
        }
    }
}
