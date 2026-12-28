/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.net.SocketFactory;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.jspecify.annotations.Nullable;

/// Redis 发布订阅。自己实现了用到的几条命令，不需要额外下载客户端。
///
/// 订阅之后的连接不能再执行其他命令，所以订阅和发布各用一条连接。
public final class RedisTransport implements Transport {

    /// @param username 使用 ACL 时的用户名
    /// @param channel  同一个 Redis 上有多个群组服时用不同的频道
    public record Options(String host, int port, boolean tls, @Nullable String username, @Nullable String password,
                          String channel) {

        @Override
        public String toString() {
            return host + ":" + port + "/" + channel;
        }
    }

    private static final int MAX_QUEUE = 10_000;
    private static final int MAX_REPLY = 16 * 1024 * 1024;

    private record Outgoing(String text, CompletableFuture<Boolean> result) {
    }

    private final Options options;
    private final BlockingQueue<Outgoing> queue = new LinkedBlockingQueue<>(MAX_QUEUE);
    private final Subscriber subscriber = new Subscriber();
    private final Publisher publisher = new Publisher();
    private volatile Consumer<String> received = _ -> { };
    private volatile Runnable connected = () -> { };

    public RedisTransport(Options options) {
        this.options = options;
    }

    @Override
    public String name() {
        return "redis";
    }

    @Override
    public void start(Consumer<String> received, Runnable connected) {
        this.received = received;
        this.connected = connected;
        subscriber.start();
        publisher.start();
    }

    @Override
    public CompletableFuture<Boolean> send(String text) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        if (!isConnected() || !queue.offer(new Outgoing(text, result))) {
            result.complete(false);
        }
        return result;
    }

    @Override
    public boolean isConnected() {
        return subscriber.isReady() && publisher.isReady();
    }

    @Override
    public void close() {
        subscriber.close();
        publisher.close();
    }

    private void bothReady() {
        if (isConnected()) {
            connected.run();
        }
    }

    private Socket open() throws IOException {
        SocketFactory factory = options.tls ? SSLSocketFactory.getDefault() : SocketFactory.getDefault();
        if (!options.tls) {
            return Link.connect(options.host, options.port, factory);
        }
        Socket plain = Link.connect(options.host, options.port, SocketFactory.getDefault());
        try {
            SSLSocket socket = (SSLSocket) ((SSLSocketFactory) factory).createSocket(plain, options.host, options.port, true);
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parameters);
            socket.startHandshake();
            return socket;
        } catch (IOException | RuntimeException e) {
            plain.close();
            throw e;
        }
    }

    // ———————————————————————— RESP 协议 ————————————————————————

    private static void write(OutputStream out, String... command) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        buffer.writeBytes(("*" + command.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
        for (String part : command) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            buffer.writeBytes(("$" + bytes.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
            buffer.writeBytes(bytes);
            buffer.writeBytes(new byte[] {'\r', '\n'});
        }
        buffer.writeTo(out);
        out.flush();
    }

    private static @Nullable Object read(DataInputStream in) throws IOException {
        int type = in.read();
        if (type < 0) {
            throw new EOFException("Redis 关闭了连接");
        }
        String line = line(in);
        return switch (type) {
            case '+' -> line;
            case ':' -> Long.parseLong(line);
            case '-' -> throw new IOException("Redis: " + line);
            case '$' -> {
                int length = length(line);
                if (length < 0) {
                    yield null;
                }
                byte[] bytes = in.readNBytes(length);
                if (bytes.length < length || in.read() != '\r' || in.read() != '\n') {
                    throw new EOFException("Redis 的回复不完整");
                }
                yield new String(bytes, StandardCharsets.UTF_8);
            }
            case '*' -> {
                int length = length(line);
                List<Object> items = new ArrayList<>();
                for (int i = 0; i < length; i++) {
                    items.add(Objects.requireNonNullElse(read(in), ""));
                }
                yield items;
            }
            default -> throw new IOException("对方不是 Redis");
        };
    }

    private static int length(String line) throws IOException {
        int length = Integer.parseInt(line);
        if (length > MAX_REPLY) {
            throw new IOException("Redis 的回复过大");
        }
        return length;
    }

    private static String line(DataInputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int c = in.read(); c != '\r'; c = in.read()) {
            if (c < 0 || line.length() > 1024) {
                throw new EOFException("Redis 的回复不完整");
            }
            line.append((char) c);
        }
        in.read();
        return line.toString();
    }

    private void login(DataInputStream in, OutputStream out) throws IOException {
        if (options.password != null) {
            if (options.username != null) {
                write(out, "AUTH", options.username, options.password);
            } else {
                write(out, "AUTH", options.password);
            }
            read(in);
        }
    }

    // ———————————————————————— 两条连接 ————————————————————————

    private final class Subscriber extends Link {

        Subscriber() {
            super("redis-subscribe");
        }

        @Override
        Socket open() throws IOException {
            return RedisTransport.this.open();
        }

        @Override
        void serve(Socket socket) throws IOException {
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            OutputStream out = socket.getOutputStream();
            login(in, out);
            write(out, "SUBSCRIBE", options.channel);
            read(in);
            Thread pinger = Thread.ofVirtual().name("yiyundomain-redis-ping").start(() -> {
                try {
                    while (true) {
                        Thread.sleep(PING);
                        write(out, "PING");
                    }
                } catch (InterruptedException | IOException e) {
                    // 连接已经结束，读取的一方会处理。
                }
            });
            try {
                ready();
                while (true) {
                    if (read(in) instanceof List<?> reply && reply.size() == 3 && "message".equals(reply.getFirst())) {
                        received.accept((String) reply.get(2));
                    }
                }
            } finally {
                pinger.interrupt();
            }
        }

        @Override
        void onReady() {
            bothReady();
        }

        @Override
        void onLost(boolean wasReady) {
        }
    }

    private final class Publisher extends Link {

        /// 上一条连接断开时没有得到确认的消息。空闲的连接断开后，要到下一次发送才会发现，所以换一条连接再试一次。
        private @Nullable Outgoing unconfirmed;

        Publisher() {
            super("redis-publish");
        }

        @Override
        Socket open() throws IOException {
            return RedisTransport.this.open();
        }

        @Override
        void serve(Socket socket) throws IOException {
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            OutputStream out = socket.getOutputStream();
            login(in, out);
            write(out, "PING");
            read(in);
            ready();
            while (true) {
                Outgoing retry = unconfirmed;
                Outgoing next;
                try {
                    next = retry != null ? retry : queue.poll(PING.toMillis(), TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                if (next == null) {
                    write(out, "PING");
                    read(in);
                    continue;
                }
                try {
                    write(out, "PUBLISH", options.channel, next.text);
                    read(in);
                } catch (IOException e) {
                    if (retry == null) {
                        unconfirmed = next;
                    } else {
                        unconfirmed = null;
                        next.result.complete(false);
                    }
                    throw e;
                }
                unconfirmed = null;
                next.result.complete(true);
            }
        }

        @Override
        void onReady() {
            bothReady();
        }

        @Override
        void onLost(boolean wasReady) {
            if (wasReady) {
                return;
            }
            if (unconfirmed != null) {
                unconfirmed.result.complete(false);
                unconfirmed = null;
            }
            for (Outgoing next = queue.poll(); next != null; next = queue.poll()) {
                next.result.complete(false);
            }
        }
    }
}
