/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/// 在服务器之间传递文本的通道。不保证送达，丢失的消息由发件箱和对账补上。
public interface Transport extends AutoCloseable {

    /// 用在日志和管理界面里的名字。
    String name();

    /// 开始连接，断开后自动重连。
    ///
    /// @param received  收到文本，包括自己发出的
    /// @param connected 每次连上之后调用
    void start(Consumer<String> received, Runnable connected);

    /// 不会阻塞。结果为 `true` 时对方服务（Redis 或代理）已经确认收到。
    CompletableFuture<Boolean> send(String text);

    boolean isConnected();

    @Override
    void close();

    /// 没有总线，只靠数据库轮询。
    Transport NONE = new Transport() {
        @Override
        public String name() {
            return "database";
        }

        @Override
        public void start(Consumer<String> received, Runnable connected) {
        }

        @Override
        public CompletableFuture<Boolean> send(String text) {
            return CompletableFuture.completedFuture(false);
        }

        @Override
        public boolean isConnected() {
            return false;
        }

        @Override
        public void close() {
        }
    };
}
