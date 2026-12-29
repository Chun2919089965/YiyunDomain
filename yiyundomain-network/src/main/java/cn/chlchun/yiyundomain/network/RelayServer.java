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
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import javax.net.ssl.SSLContext;
import org.jspecify.annotations.Nullable;

/// 代理端的中转服务：把每台后端服发来的消息转给其他所有后端服。
///
/// 它自己也是总线上的一员：[#send] 发给所有后端服，收到的消息也交给代理。
public final class RelayServer implements Transport {

    /// @param context TLS 使用的证书；为空时不加密
    public record Options(String host, int port, @Nullable SSLContext context) {
    }

    private static final System.Logger LOGGER = System.getLogger(RelayServer.class.getName());
    private static final int MAX_QUEUE = 10_000;
    /// 还没有通过认证的连接最多这么多，避免被大量空连接耗尽资源。
    private static final int MAX_PENDING = 64;
    private static final int HANDSHAKE_TIMEOUT_MILLIS = 5_000;

    private final Options options;
    private final EnvelopeCodec codec;
    private final Map<ServerId, Client> clients = new ConcurrentHashMap<>();
    private final Semaphore pending = new Semaphore(MAX_PENDING);
    private final ServerSocket listener;
    private volatile Consumer<String> received = _ -> { };
    private volatile boolean closed;

    /// 立即占用端口。
    public RelayServer(Options options, EnvelopeCodec codec) throws IOException {
        this.options = options;
        this.codec = codec;
        this.listener = options.context == null ? new ServerSocket() : options.context.getServerSocketFactory().createServerSocket();
        try {
            listener.setReuseAddress(true);
            listener.bind(new InetSocketAddress(options.host, options.port));
        } catch (IOException e) {
            listener.close();
            throw e;
        }
    }

    public int port() {
        return listener.getLocalPort();
    }

    /// 已经连上的后端服。
    public Set<ServerId> clients() {
        return Set.copyOf(clients.keySet());
    }

    @Override
    public String name() {
        return "proxy";
    }

    @Override
    public void start(Consumer<String> received, Runnable connected) {
        this.received = received;
        Thread.ofVirtual().name("yiyundomain-relay-accept").start(this::accept);
        connected.run();
    }

    @Override
    public CompletableFuture<Boolean> send(String text) {
        clients.values().forEach(client -> client.offer(text));
        return CompletableFuture.completedFuture(!clients.isEmpty());
    }

    @Override
    public boolean isConnected() {
        return !closed;
    }

    @Override
    public void close() {
        closed = true;
        try {
            listener.close();
        } catch (IOException e) {
            LOGGER.log(System.Logger.Level.DEBUG, "关闭中转端口失败", e);
        }
        clients.values().forEach(Client::drop);
    }

    private void accept() {
        while (!closed) {
            try {
                Socket socket = listener.accept();
                if (!pending.tryAcquire()) {
                    socket.close();
                    continue;
                }
                Thread.ofVirtual().name("yiyundomain-relay-client").start(() -> serve(socket));
            } catch (IOException e) {
                if (!closed) {
                    LOGGER.log(System.Logger.Level.WARNING, "接受中转连接失败: {0}", e.getMessage());
                    LockSupport.parkNanos(Duration.ofMillis(200).toNanos());
                }
            }
        }
    }

    private void serve(Socket socket) {
        Client client = null;
        boolean waiting = true;
        try (socket) {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(HANDSHAKE_TIMEOUT_MILLIS);
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            ServerId server = authenticate(in, out);
            pending.release();
            waiting = false;
            socket.setSoTimeout(Link.TIMEOUT_MILLIS);
            client = new Client(server, socket, out);
            Client previous = clients.put(server, client);
            if (previous != null) {
                previous.drop();
            }
            Client self = client;
            Thread.ofVirtual().name("yiyundomain-relay-send").start(self::pump);
            LOGGER.log(System.Logger.Level.DEBUG, "{0} 已连接到中转服务", server);
            while (true) {
                Frames.Frame frame = Frames.read(in, Frames.MAX_DATA);
                if (frame.type() == Frames.DATA) {
                    clients.values().stream().filter(other -> other != self).forEach(other -> other.offer(frame.text()));
                    client.acknowledge();
                    received.accept(frame.text());
                }
            }
        } catch (IOException | RuntimeException e) {
            if (!closed) {
                LOGGER.log(client == null ? System.Logger.Level.WARNING : System.Logger.Level.INFO, "{0} 的中转连接结束: {1}",
                        client == null ? socket.getRemoteSocketAddress() : client.server,
                        Link.reason(e));
            }
        } finally {
            if (waiting) {
                pending.release();
            }
            if (client != null) {
                clients.remove(client.server, client);
                client.stop();
            }
        }
    }

    private ServerId authenticate(DataInputStream in, DataOutputStream out) throws IOException {
        String nonce = Frames.nonce();
        Frames.write(out, Frames.HELLO, new Frames.Hello(EnvelopeCodec.PROTOCOL, null, nonce, null, null).encode());
        Frames.Hello hello = Frames.Hello.decode(Frames.read(in, Frames.MAX_HELLO));
        ServerId server = hello.server();
        String error = hello.protocol() != EnvelopeCodec.PROTOCOL ? "协议版本不同，请把插件更新到同一个版本"
                : server == null || Envelope.isProxy(server) || hello.proof() == null
                || !codec.verify(Frames.challenge("server", server, nonce, hello.nonce()), hello.proof())
                ? "认证失败，请检查 secret 是否相同" : null;
        if (error != null || server == null) {
            Frames.write(out, Frames.HELLO, new Frames.Hello(EnvelopeCodec.PROTOCOL, null, nonce, null, error).encode());
            throw new IOException(error);
        }
        Frames.write(out, Frames.HELLO, new Frames.Hello(EnvelopeCodec.PROTOCOL, null, nonce,
                codec.sign(Frames.challenge("proxy", server, nonce, hello.nonce())), null).encode());
        return server;
    }

    /// 一台后端服。发送有自己的队列，一台服变慢不影响其他服。
    private static final class Client {

        private final ServerId server;
        private final Socket socket;
        private final DataOutputStream out;
        private final BlockingQueue<Frames.Frame> queue = new LinkedBlockingQueue<>(MAX_QUEUE);
        private volatile boolean stopped;

        Client(ServerId server, Socket socket, DataOutputStream out) {
            this.server = server;
            this.socket = socket;
            this.out = out;
        }

        void offer(String text) {
            offer(new Frames.Frame(Frames.DATA, text));
        }

        void acknowledge() {
            offer(new Frames.Frame(Frames.ACK, ""));
        }

        private void offer(Frames.Frame frame) {
            // 队列满说明这台服已经跟不上，断开后它会自己重连并补上缺失的内容。
            if (!queue.offer(frame)) {
                drop();
            }
        }

        void pump() {
            try {
                while (!stopped) {
                    Frames.Frame next = queue.poll(Link.PING.toMillis(), TimeUnit.MILLISECONDS);
                    if (next == null) {
                        Frames.write(out, Frames.PING, "");
                    } else {
                        Frames.write(out, next.type(), next.text());
                    }
                }
            } catch (InterruptedException | IOException e) {
                drop();
            }
        }

        void stop() {
            stopped = true;
            queue.clear();
            acknowledge();
        }

        void drop() {
            try {
                socket.close();
            } catch (IOException e) {
                LOGGER.log(System.Logger.Level.DEBUG, "关闭连接失败", e);
            }
        }
    }
}
