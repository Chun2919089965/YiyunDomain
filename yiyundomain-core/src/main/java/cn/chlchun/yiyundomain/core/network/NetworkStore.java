/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.network;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 群组服共用的数据：服务器登记、发件箱、票据。所有方法都会访问数据库。
public interface NetworkStore {

    // ———————————————————————— 服务器 ————————————————————————

    List<ServerRecord> servers() throws StoreException;

    /// 写入自己的登记和心跳。
    boolean heartbeat(ServerRecord self, @Nullable ServerRecord expected) throws StoreException;

    /// 正常停止。只清除自己这次启动留下的心跳。
    void leave(ServerId server, UUID instance) throws StoreException;

    /// 删除一台不再使用的服务器的登记。
    void forget(ServerId server) throws StoreException;

    List<WorldRecord> worlds() throws StoreException;

    /// 用现在的世界替换这台服务器登记的世界。
    void worlds(ServerId server, List<WorldRecord> worlds) throws StoreException;

    // ———————————————————————— 发件箱 ————————————————————————

    /// 单独写入一条消息，用在总线断开时。已经写过的不重复写。
    void enqueue(OutboxMessage message) throws StoreException;

    /// 某个时间之后的消息，旧的在前。
    List<OutboxMessage> outbox(Instant since) throws StoreException;

    /// 这台服务器还没有推送的消息，旧的在前。
    List<OutboxMessage> unpublished(ServerId origin) throws StoreException;

    void published(Collection<UUID> ids, Instant at) throws StoreException;

    /// 删除这个时间之前的消息。
    void purge(Instant before) throws StoreException;

    // ———————————————————————— 对账 ————————————————————————

    record Delta(Map<ServerId, Long> heads, List<OutboxMessage> messages, boolean gap) {
    }

    Delta delta(ServerId consumer, int limit) throws StoreException;

    void acknowledge(ServerId consumer, Map<ServerId, Long> heads) throws StoreException;

    /// 全部领地的版本号。
    Map<DomainId, Long> versions() throws StoreException;

    /// 改过身份的玩家和身份的版本号。
    Map<UUID, Long> roleVersions() throws StoreException;

    // ———————————————————————— 票据 ————————————————————————

    /// 写入票据，替换这名玩家原来的。
    void offer(Ticket ticket) throws StoreException;

    /// 取走发往这台服务器的票据。只有一方能取到。
    @Nullable Ticket take(UUID player, ServerId target) throws StoreException;

    /// 作废票据。
    ///
    /// @return 是否由这次调用作废；已经被取走或作废时为 `false`
    boolean cancel(UUID ticket) throws StoreException;
}
