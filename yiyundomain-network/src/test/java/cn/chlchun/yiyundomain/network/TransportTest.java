/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.model.ServerId;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Socket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;
import org.testcontainers.containers.GenericContainer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// 真实的 Redis 和代理中转。
class TransportTest {

    private static final String SECRET = "0123456789abcdef";
    private final List<Transport> open = new ArrayList<>();
    private final EnvelopeCodec codec = new EnvelopeCodec(SECRET);

    @AfterEach
    void close() {
        open.forEach(Transport::close);
    }

    private record Endpoint(Transport transport, BlockingQueue<String> received, AtomicInteger connections) {

        void awaitConnected() throws InterruptedException {
            await(transport::isConnected);
        }

        void expect(String text) throws InterruptedException {
            assertEquals(text, received.poll(10, TimeUnit.SECONDS));
        }
    }

    static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "等待超时");
            Thread.sleep(5);
        }
    }

    private Endpoint start(Transport transport) {
        open.add(transport);
        Endpoint endpoint = new Endpoint(transport, new LinkedBlockingQueue<>(), new AtomicInteger());
        transport.start(endpoint.received::add, endpoint.connections::incrementAndGet);
        return endpoint;
    }

    private Endpoint relayClient(String server, int port, String secret, @Nullable String fingerprint) {
        return start(new RelayTransport(new RelayTransport.Options("127.0.0.1", port, fingerprint), new ServerId(server),
                new EnvelopeCodec(secret)));
    }

    @Test
    void redisDeliversToEveryoneAndReconnects() throws Exception {
        try (GenericContainer<?> redis = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379)
                .withCommand("redis-server", "--requirepass", "pass word")) {
            redis.start();
            RedisTransport.Options options = new RedisTransport.Options(redis.getHost(), redis.getMappedPort(6379), false, null,
                    "pass word", "test");
            Endpoint a = start(new RedisTransport(options));
            Endpoint b = start(new RedisTransport(options));
            a.awaitConnected();
            b.awaitConnected();
            String large = "数据😀".repeat(100_000);
            for (String text : List.of("one", large, "three")) {
                assertTrue(a.transport.send(text).get(10, TimeUnit.SECONDS));
                b.expect(text);
                a.expect(text);
            }
            // Redis 断开全部连接后自动重连，断开期间的发送报告失败而不是假装成功。
            redis.execInContainer("redis-cli", "-a", "pass word", "CLIENT", "KILL", "TYPE", "pubsub");
            redis.execInContainer("redis-cli", "-a", "pass word", "CLIENT", "KILL", "TYPE", "normal");
            await(() -> a.connections.get() >= 2 && b.connections.get() >= 2 && a.transport.isConnected() && b.transport.isConnected());
            assertTrue(a.transport.send("again").get(10, TimeUnit.SECONDS));
            b.expect("again");
            assertFalse(start(new RedisTransport(new RedisTransport.Options(options.host(), options.port(), false, null, "wrong",
                    "test"))).transport.send("x").get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void relayForwardsBetweenServersAndReconnects() throws Exception {
        // 不能用系统分配的临时端口：重启期间，正在重连的客户端可能恰好从这个端口发起连接，占住它。
        RelayServer relay = null;
        for (int candidate = 21_000 + (int) (ProcessHandle.current().pid() % 1000); relay == null; candidate++) {
            try {
                relay = new RelayServer(new RelayServer.Options("127.0.0.1", candidate, null), codec);
            } catch (java.net.BindException e) {
                assertTrue(candidate < 30_000, "没有空闲端口");
            }
        }
        RelayServer first = relay;
        Endpoint proxy = start(relay);
        Endpoint a = relayClient("a", relay.port(), SECRET, null);
        Endpoint b = relayClient("b", relay.port(), SECRET, null);
        a.awaitConnected();
        b.awaitConnected();
        await(() -> first.clients().size() == 2);
        for (int i = 0; i < 500; i++) {
            assertTrue(a.transport.send("m" + i).get(10, TimeUnit.SECONDS));
        }
        for (int i = 0; i < 500; i++) {
            b.expect("m" + i);
            proxy.expect("m" + i);
        }
        assertTrue(a.received.isEmpty());
        relay.send("from proxy");
        a.expect("from proxy");
        b.expect("from proxy");
        int port = relay.port();
        relay.close();
        await(() -> !a.transport.isConnected());
        assertFalse(a.transport.send("lost").get(10, TimeUnit.SECONDS));
        RelayServer restarted = new RelayServer(new RelayServer.Options("127.0.0.1", port, null), codec);
        start(restarted);
        await(() -> restarted.clients().size() == 2);
        a.awaitConnected();
        assertTrue(a.transport.send("back").get(10, TimeUnit.SECONDS));
        b.expect("back");
    }

    @Test
    void relayRejectsPreviousHandshakesEvenWithTheSameSecret() throws Exception {
        RelayServer relay = new RelayServer(new RelayServer.Options("127.0.0.1", 0, null), codec);
        start(relay);
        for (String prefix : java.util.List.of("", "yiyundomain\n1\n", "yiyundomain\n2\n")) {
            try (Socket socket = new Socket("127.0.0.1", relay.port())) {
                socket.setSoTimeout(5000);
                var input = new DataInputStream(socket.getInputStream());
                var proxy = Frames.Hello.decode(Frames.read(input, Frames.MAX_HELLO));
                assertEquals(EnvelopeCodec.PROTOCOL, proxy.protocol());
                String nonce = Frames.nonce();
                String proof = codec.sign(prefix + String.join("\n", "relay", "server", "old", proxy.nonce(), nonce));
                var request = new Frames.Hello(prefix.endsWith("2\n") ? 2 : 1, new ServerId("old"), nonce, proof, null);
                Frames.write(new DataOutputStream(socket.getOutputStream()), Frames.HELLO, request.encode());
                assertTrue(Frames.Hello.decode(Frames.read(input, Frames.MAX_HELLO)).error() != null);
            }
        }
        assertTrue(relay.clients().isEmpty());
    }

    @Test
    void relayRefusesStrangers() throws Exception {
        RelayServer relay = new RelayServer(new RelayServer.Options("127.0.0.1", 0, null), codec);
        start(relay);
        Endpoint wrong = relayClient("a", relay.port(), "another secret 1234", null);
        // 超大的长度在认证之前就要被拒绝，不能先分配内存。
        try (Socket socket = new Socket("127.0.0.1", relay.port())) {
            socket.setSoTimeout(5_000);
            socket.getOutputStream().write(new byte[] {0x7f, -1, -1, -1, 3});
            socket.getInputStream().readAllBytes();
        }
        Thread.sleep(300);
        assertFalse(wrong.transport.isConnected());
        assertTrue(relay.clients().isEmpty());
    }

    @Test
    void relayCanBeEncryptedWithAPinnedCertificate(@TempDir Path directory) throws Exception {
        Tls.Identity identity = Tls.identity(directory.resolve("relay.p12"));
        assertEquals(identity.fingerprint(), Tls.identity(directory.resolve("relay.p12")).fingerprint());
        RelayServer relay = new RelayServer(new RelayServer.Options("127.0.0.1", 0, identity.context()), codec);
        start(relay);
        Endpoint a = relayClient("a", relay.port(), SECRET, identity.fingerprint());
        Endpoint b = relayClient("b", relay.port(), SECRET, identity.fingerprint().toUpperCase(Locale.ROOT));
        Endpoint fooled = relayClient("c", relay.port(), SECRET, "00".repeat(32));
        a.awaitConnected();
        b.awaitConnected();
        await(() -> relay.clients().size() == 2);
        assertTrue(a.transport.send("secret").get(10, TimeUnit.SECONDS));
        b.expect("secret");
        assertFalse(fooled.transport.isConnected());
    }
}
