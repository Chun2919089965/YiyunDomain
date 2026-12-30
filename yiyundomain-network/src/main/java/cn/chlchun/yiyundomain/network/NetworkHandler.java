/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.Ticket;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/// 平台处理跨服消息的方法。都可能在网络线程上调用，不能阻塞，也不能直接访问世界和玩家。
public interface NetworkHandler {

    default java.util.concurrent.CompletionStage<String> addon(ServerId sender, UUID id, Message.AddonRequest request) {
        return CompletableFuture.failedStage(new IllegalStateException("附属频道未注册"));
    }

    default Message.Health health() { return Message.Health.UNKNOWN; }

    /// 本服的在线人数。
    default int players() {
        return 0;
    }

    default void playerSeen(ServerId server, Message.PlayerSeen seen) {
    }

    default void preferences(Message.PreferencesChanged changed) {
    }

    default void ticketOffered(Ticket ticket) {
    }

    default void ticketClosed(Message.TicketClosed closed) {
    }

    /// 执行代理发来的管理命令。
    ///
    /// @return 要显示的内容，每行一个 JSON 文本组件
    default CompletableFuture<List<String>> console(Message.ConsoleRequest request) {
        return CompletableFuture.completedFuture(List.of());
    }

    /// 玩家名称，没有记录的不返回。
    default Map<UUID, String> names(Set<UUID> players) {
        return Map.of();
    }

    /// 服务器列表或世界列表可能有变化。
    default void registryChanged() {
    }
}
