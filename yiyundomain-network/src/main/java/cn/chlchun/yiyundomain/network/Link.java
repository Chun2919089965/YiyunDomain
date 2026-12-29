/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import javax.net.SocketFactory;
import javax.net.ssl.SSLSocket;
import org.jspecify.annotations.Nullable;

/// 一条会自动重连的长连接。连接、读取和发送各用一个虚拟线程，互不阻塞。
abstract class Link implements AutoCloseable {

    static final Duration PING = Duration.ofSeconds(3);
    /// 这么久收不到任何回应就当作断开，改用数据库。对方卡死而连接没有关闭时，只能靠它发现。
    static final int TIMEOUT_MILLIS = 10_000;
    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final long MAX_BACKOFF_MILLIS = 5_000;

    private final System.Logger logger = System.getLogger(getClass().getName());
    private final String label;
    private final Object lock = new Object();
    private volatile boolean closed;
    private volatile @Nullable Socket socket;
    private volatile boolean ready;
    private boolean reconnecting;

    Link(String label) {
        this.label = label;
    }

    /// 建立连接。
    abstract Socket open() throws IOException;

    /// 握手并一直读取，直到出错。握手完成时调用 [#ready()]。
    abstract void serve(Socket socket) throws IOException;

    abstract void onReady();

    /// 连接断开，或没有连上。
    ///
    /// @param wasReady 断开之前是否正常；为假时说明重连也失败了
    abstract void onLost(boolean wasReady);

    static Socket connect(String host, int port, SocketFactory factory) throws IOException {
        Socket socket = factory.createSocket();
        try {
            socket.setTcpNoDelay(true);
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(TIMEOUT_MILLIS);
            if (socket instanceof SSLSocket tls) {
                tls.startHandshake();
            }
            return socket;
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e;
        }
    }

    void start() {
        Thread.ofVirtual().name("yiyundomain-" + label).start(this::run);
    }

    private void run() {
        long backoff = 500;
        while (!closed) {
            try (Socket opened = open()) {
                socket = opened;
                if (closed) {
                    return;
                }
                serve(opened);
            } catch (IOException | RuntimeException e) {
                if (!closed && !reconnecting) {
                    logger.log(System.Logger.Level.WARNING, "{0} 连接{1}：{2}，会自动重连", label, ready ? "断开" : "失败", reason(e));
                    reconnecting = true;
                }
            }
            if (ready) {
                backoff = 500;
            }
            boolean wasReady = ready;
            ready = false;
            onLost(wasReady && !closed);
            synchronized (lock) {
                if (!closed) {
                    try {
                        lock.wait(backoff);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
            backoff = Math.min(MAX_BACKOFF_MILLIS, backoff * 2);
        }
    }

    /// 写进日志的原因。对方正常关闭连接时，异常里没有说明。
    static String reason(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e instanceof EOFException ? "对方关闭了连接" : e.toString();
    }

    void ready() {
        ready = true;
        if (reconnecting) {
            logger.log(System.Logger.Level.INFO, "{0} 连接已恢复", label);
            reconnecting = false;
        } else {
            logger.log(System.Logger.Level.DEBUG, "{0} 已连接", label);
        }
        onReady();
    }

    boolean isReady() {
        return ready;
    }

    /// 断开当前连接，之后自动重连。
    void drop() {
        Socket current = socket;
        if (current != null) {
            try {
                current.close();
            } catch (IOException e) {
                logger.log(System.Logger.Level.DEBUG, "关闭连接失败", e);
            }
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            lock.notifyAll();
        }
        drop();
    }
}
