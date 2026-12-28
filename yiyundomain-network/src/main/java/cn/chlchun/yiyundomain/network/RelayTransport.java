/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.net.SocketFactory;
import org.jspecify.annotations.Nullable;

/// 通过代理中转：每台后端服用一条经过认证的 TCP 连接连到 Velocity 上的 [RelayServer]。
public final class RelayTransport implements Transport {

    /// @param fingerprint 代理证书的 SHA-256 指纹；为空时不使用 TLS
    public record Options(String host, int port, @Nullable String fingerprint) {
    }

    private static final int MAX_WAITING = 10_000;

    private final Options options;
    private final ServerId server;
    private final EnvelopeCodec codec;
    private final Connection connection = new Connection();
    private volatile Consumer<String> received = _ -> { };
    private volatile Runnable connected = () -> { };

    private record Outgoing(String text, CompletableFuture<Boolean> result) {
    }

    public RelayTransport(Options options, ServerId server, EnvelopeCodec codec) {
        this.options = options;
        this.server = server;
        this.codec = codec;
    }

    @Override
    public String name() {
        return "proxy";
    }

    @Override
    public void start(Consumer<String> received, Runnable connected) {
        this.received = received;
        this.connected = connected;
        connection.start();
    }

    @Override
    public CompletableFuture<Boolean> send(String text) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        if (!isConnected() || !connection.queue.offer(new Outgoing(text, result))) {
            result.complete(false);
        }
        return result;
    }

    @Override
    public boolean isConnected() {
        return connection.isReady();
    }

    @Override
    public void close() {
        connection.close();
    }

    private final class Connection extends Link {

        private final BlockingQueue<Outgoing> queue = new LinkedBlockingQueue<>(MAX_WAITING);
        /// 已经发出、还没有得到确认的，按发送顺序。
        private final Queue<Outgoing> waiting = new ConcurrentLinkedQueue<>();

        Connection() {
            super("proxy-relay");
        }

        @Override
        Socket open() throws IOException {
            return connect(options.host, options.port, options.fingerprint == null ? SocketFactory.getDefault()
                    : Tls.pinned(options.fingerprint));
        }

        @Override
        void serve(Socket socket) throws IOException {
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            shake(in, out);
            ready();
            Thread sender = Thread.ofVirtual().name("yiyundomain-relay-send").start(() -> pump(out));
            try {
                while (true) {
                    Frames.Frame frame = Frames.read(in, Frames.MAX_DATA);
                    if (frame.type() == Frames.DATA) {
                        received.accept(frame.text());
                    } else if (frame.type() == Frames.ACK) {
                        Outgoing acknowledged = waiting.poll();
                        if (acknowledged != null) {
                            acknowledged.result.complete(true);
                        }
                    }
                }
            } finally {
                sender.interrupt();
                try {
                    sender.join();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        private void shake(DataInputStream in, DataOutputStream out) throws IOException {
            Frames.Hello proxy = Frames.Hello.decode(Frames.read(in, Frames.MAX_HELLO));
            if (proxy.protocol() != EnvelopeCodec.PROTOCOL) {
                throw new IOException("代理的跨服协议版本是 " + proxy.protocol() + "，本服是 " + EnvelopeCodec.PROTOCOL
                        + "，请把插件更新到同一个版本");
            }
            String nonce = Frames.nonce();
            Frames.write(out, Frames.HELLO, new Frames.Hello(EnvelopeCodec.PROTOCOL, server, nonce,
                    codec.sign(Frames.challenge("server", server, proxy.nonce(), nonce)), null).encode());
            Frames.Hello answer = Frames.Hello.decode(Frames.read(in, Frames.MAX_HELLO));
            if (answer.protocol() != EnvelopeCodec.PROTOCOL) {
                throw new IOException("代理握手期间跨服协议版本不一致");
            }
            if (answer.error() != null || answer.proof() == null) {
                throw new IOException("代理拒绝连接: " + answer.error());
            }
            if (!codec.verify(Frames.challenge("proxy", server, proxy.nonce(), nonce), answer.proof())) {
                throw new IOException("代理的身份不正确，请检查 secret 是否相同");
            }
        }

        private void pump(DataOutputStream out) {
            try {
                while (true) {
                    Outgoing next = queue.poll(PING.toMillis(), TimeUnit.MILLISECONDS);
                    if (next == null) {
                        Frames.write(out, Frames.PING, "");
                    } else {
                        waiting.add(next);
                        Frames.write(out, Frames.DATA, next.text);
                    }
                }
            } catch (InterruptedException e) {
                // 连接已经结束。
            } catch (IOException e) {
                drop();
            }
        }

        @Override
        void onReady() {
            connected.run();
        }

        @Override
        void onLost(boolean wasReady) {
            for (Queue<Outgoing> lost : List.of(waiting, queue)) {
                for (Outgoing next = lost.poll(); next != null; next = lost.poll()) {
                    next.result.complete(false);
                }
            }
        }
    }
}
