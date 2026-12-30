/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.query.DomainSearch;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// 代理端的目录。后端服用一个直接给出回答的假总线代替。
class ProxyNodeTest {

    private static final ServerId SURVIVAL = new ServerId("survival");
    private static final ServerId LOBBY = new ServerId("lobby");

    private final EnvelopeCodec codec = new EnvelopeCodec("0123456789abcdef");
    private final List<Envelope> sent = new CopyOnWriteArrayList<>();
    private final List<String> discovered = new CopyOnWriteArrayList<>();
    private volatile Consumer<String> receiver = _ -> { };
    private ServerId proxy = SURVIVAL;
    private ProxyNode node;

    private final class Bus implements Transport {
        @Override
        public String name() {
            return "test";
        }

        @Override
        public void start(Consumer<String> received, Runnable connected) {
            receiver = received;
            connected.run();
        }

        @Override
        public CompletableFuture<Boolean> send(String text) {
            try {
                Envelope envelope = codec.decode(text, SURVIVAL);
                if (envelope == null) { envelope = Objects.requireNonNull(codec.decode(text, LOBBY)); }
                proxy = envelope.from();
                sent.add(envelope);
            } catch (EnvelopeCodec.RejectedException e) {
                throw new AssertionError(e);
            }
            return CompletableFuture.completedFuture(true);
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public void close() {
        }
    }

    @BeforeEach
    void start() {
        node = new ProxyNode(codec, new Bus(), Clock.systemUTC(), Duration.ofSeconds(30), Duration.ofMillis(500),
                backend -> discovered.add(backend.displayName()));
        node.start();
        say(null, new Message.Heartbeat(UUID.randomUUID(), "Survival", EnvelopeCodec.PROTOCOL, 3, false));
    }

    @AfterEach
    void stop() {
        node.close();
    }

    private void say(ServerId to, Message message) {
        receiver.accept(codec.encode(new Envelope(UUID.randomUUID(), SURVIVAL, to, Instant.now(), message)));
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "等待超时");
            LockSupport.parkNanos(5_000_000);
        }
    }

    @Test
    void lateHealthyHeartbeatCannotReopenAnObservedServer() {
        await(() -> !node.backends().isEmpty());
        UUID instance = UUID.randomUUID();
        var stamp = Instant.now();
        var observed = new Message.Heartbeat(instance, "Survival", EnvelopeCodec.PROTOCOL, 3, false, Message.Health.OBSERVE_ONLY);
        var ready = new Message.Heartbeat(instance, "Survival", EnvelopeCodec.PROTOCOL, 3, false, Message.Health.RUNNING);
        receiver.accept(codec.encode(new Envelope(UUID.randomUUID(), SURVIVAL, null, stamp, observed)));
        receiver.accept(codec.encode(new Envelope(UUID.randomUUID(), SURVIVAL, null, stamp.minusSeconds(1), ready)));
        receiver.accept(codec.encode(new Envelope(UUID.randomUUID(), LOBBY, null, stamp, ready)));
        await(() -> node.admits(LOBBY.value(), false));
        assertFalse(node.admits(SURVIVAL.value(), true));
    }

    @Test
    void protectionHealthGatesConnectionsWithoutHidingOnlineServers() {
        await(() -> !node.backends().isEmpty());
        assertFalse(node.admits(SURVIVAL.value(), true));
        UUID instance = UUID.randomUUID();
        for (var health : Message.Health.values()) {
            say(null, new Message.Heartbeat(instance, "Survival", EnvelopeCodec.PROTOCOL, 3, false, health));
            await(() -> node.backends().getFirst().health() == health);
            boolean active = health == Message.Health.RUNNING || health == Message.Health.DEGRADED;
            assertEquals(active, node.admits(SURVIVAL.value(), false));
            assertEquals(active || health == Message.Health.READ_ONLY, node.admits(SURVIVAL.value(), true));
        }
        assertFalse(node.admits("missing", true));
    }

    private Envelope directoryRequest() {
        await(() -> sent.stream().anyMatch(envelope -> envelope.body() instanceof Message.DirectoryRequest));
        return sent.stream().filter(envelope -> envelope.body() instanceof Message.DirectoryRequest).findFirst().orElseThrow();
    }

    @Test
    void theDirectoryIsLoadedInPagesAndFollowsChanges() throws DomainSearch.InvalidTermException {
        Domain town = top("Town", ALICE, column(0, 0, 9, 9));
        Domain farm = top("Farm", BOB, column(100, 0, 109, 9));
        Domain gone = top("Gone", BOB, column(200, 0, 209, 9));
        Envelope request = directoryRequest();
        say(proxy, new Message.DirectoryPage(request.id(), 0, 2, List.of(Message.Listing.of(town), Message.Listing.of(gone)),
                Map.of(ALICE, "Alice"), Map.of(WORLD, "world")));
        // 目录传到一半时删除的领地不能再出现。
        say(null, new Message.Changed(List.of(), Map.of(gone.id(), 1L), List.of(), SideEffects.NONE));
        assertFalse(node.isReady());
        say(proxy, new Message.DirectoryPage(request.id(), 1, 2, List.of(Message.Listing.of(farm)), Map.of(BOB, "Bob"), Map.of()));
        await(node::isReady);
        assertEquals(List.of("Survival"), discovered);
        assertEquals(List.of("Farm", "Town"), node.search(DomainSearch.parse("", node, Instant.now())).stream()
                .map(Message.Listing::name).toList());
        assertEquals(List.of("Farm"), node.search(DomainSearch.parse("owner:bob world:world", node, Instant.now())).stream()
                .map(Message.Listing::name).toList());

        say(null, new Message.Changed(List.of(DomainRecord.of(town.update(Instant.now(), editor -> editor.name("City")))), Map.of(farm.id(), 2L), List.of(), SideEffects.NONE));
        await(() -> node.find("city") != null && node.find("farm") == null);
        // 迟到的旧版本不覆盖新的。
        say(null, new Message.Changed(List.of(DomainRecord.of(town)), Map.of(), List.of(), SideEffects.NONE));
        say(null, new Message.PlayerSeen(BOB, "Bobby", "en_us", null, Instant.now(), true));
        await(() -> node.name(BOB).equals("Bobby"));
        assertNull(node.find("Town"));
    }

    @Test
    void unknownWorldChangesShareOneDirectoryRefresh() throws Exception {
        Envelope initial = directoryRequest();
        say(proxy, new Message.DirectoryPage(initial.id(), 0, 1, List.of(), Map.of(), Map.of()));
        await(node::isReady);
        sent.clear();
        Domain town = top("Town", ALICE, column(0, 0, 9, 9));
        for (int repeat = 0; repeat < 10; repeat++) {
            say(null, new Message.Changed(List.of(DomainRecord.of(town)), Map.of(), List.of(), SideEffects.NONE));
        }
        Envelope refresh = directoryRequest();
        say(proxy, new Message.DirectoryPage(refresh.id(), 0, 1, List.of(Message.Listing.of(town)),
                Map.of(ALICE, "Alice"), Map.of(WORLD, "world")));
        await(() -> node.world(WORLD) != null);
        assertEquals(1, sent.size());
        assertEquals(1, node.search(DomainSearch.parse("world:world", node, Instant.now())).size());
    }

    @Test
    void aLateBackendSuppliesItsWorldDirectory() {
        Envelope initial = directoryRequest();
        say(proxy, new Message.DirectoryPage(initial.id(), 0, 1, List.of(), Map.of(), Map.of()));
        await(node::isReady);
        sent.clear();
        receiver.accept(codec.encode(new Envelope(UUID.randomUUID(), LOBBY, null, Instant.now(),
                new Message.Heartbeat(UUID.randomUUID(), "Lobby", EnvelopeCodec.PROTOCOL, 0, false))));
        Envelope refresh = directoryRequest();
        assertEquals(LOBBY, refresh.to());
        receiver.accept(codec.encode(new Envelope(UUID.randomUUID(), LOBBY, proxy, Instant.now(),
                new Message.DirectoryPage(refresh.id(), 0, 1, List.of(), Map.of(), Map.of(WORLD, "lobby_world")))));
        await(() -> "lobby_world".equals(node.world(WORLD)));
        assertEquals(1, sent.size());
    }

    @Test
    void commandsGoToTheHomeServerAndMayTimeOut() {
        await(() -> node.isOnline(SURVIVAL));
        CompletableFuture<Optional<List<String>>> answered = node.command(Actor.console("proxy"), "Town info", "zh-CN");
        await(() -> sent.stream().anyMatch(envelope -> envelope.body() instanceof Message.ConsoleRequest));
        Envelope request = sent.stream().filter(envelope -> envelope.body() instanceof Message.ConsoleRequest).findFirst().orElseThrow();
        assertEquals(SURVIVAL, request.to());
        say(proxy, new Message.ConsoleReply(request.id(), List.of("{}")));
        assertEquals(Optional.of(List.of("{}")), answered.join());
        assertEquals(Optional.empty(), node.command(Actor.console("proxy"), "Town info", "zh-CN").join());

        say(null, new Message.Heartbeat(UUID.randomUUID(), "Survival", EnvelopeCodec.PROTOCOL, 0, true));
        await(() -> !node.isOnline(SURVIVAL));
        assertEquals(Optional.empty(), node.command(Actor.console("proxy"), "Town info", "zh-CN").join());
    }
}
