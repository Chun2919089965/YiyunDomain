/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.ServerRecord;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/// 群组里有哪些服务器、是否在线。
///
/// 判断在线看的是"心跳有没有变化"，而不是拿对方写的时间和本地时钟比较，所以两台机器时钟不准也不会误判。
/// 只有第一次看到一台服务器时没有变化可看，才参考它写的时间。
final class Registry {

    private record Entry(String displayName, long beat, UUID instance, @Nullable Instant lastSeen, boolean connected,
                         int protocol, int players) {
    }

    private final Duration offlineAfter;
    private final Clock clock;
    private final Map<ServerId, Entry> entries = new ConcurrentHashMap<>();

    Registry(Duration offlineAfter, Clock clock) {
        this.offlineAfter = offlineAfter;
        this.clock = clock;
    }

    /// 用数据库里的登记更新。
    void refresh(List<ServerRecord> records) {
        Instant now = clock.instant();
        Set<ServerId> known = new HashSet<>();
        for (ServerRecord record : records) {
            known.add(record.id());
            entries.compute(record.id(), (_, old) -> {
                long beat = record.heartbeat().toEpochMilli();
                Instant seen = beat == 0 ? null
                        : old == null ? (record.heartbeat().isAfter(now) ? now : record.heartbeat())
                        : old.beat != beat ? now : old.lastSeen;
                boolean restarted = old != null && !old.instance.equals(record.instance());
                return new Entry(record.displayName(), beat, record.instance(), seen, record.connected(), record.protocol(),
                        old == null || restarted ? -1 : old.players);
            });
        }
        entries.keySet().retainAll(known);
    }

    /// 总线上收到心跳。数据库里还没有登记的先不管，下一次刷新就会有。
    void heartbeat(ServerId server, Message.Heartbeat beat) {
        entries.computeIfPresent(server, (_, old) -> new Entry(beat.displayName(), old.beat, beat.instance(),
                beat.stopping() ? null : clock.instant(), !beat.stopping(), beat.protocol(), beat.players()));
    }

    void forget(ServerId server) {
        entries.remove(server);
    }

    boolean isOnline(ServerId server) {
        Entry entry = entries.get(server);
        return entry != null && isOnline(entry);
    }

    private boolean isOnline(Entry entry) {
        return entry.lastSeen != null && entry.lastSeen.plus(offlineAfter).isAfter(clock.instant());
    }

    boolean isConnected(ServerId server) {
        Entry entry = entries.get(server);
        return entry != null && entry.connected;
    }

    List<Peer> peers(ServerId self, boolean connected, int players) {
        return entries.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(ServerId::value)))
                .map(item -> {
                    Entry entry = item.getValue();
                    boolean own = item.getKey().equals(self);
                    return new Peer(item.getKey(), entry.displayName, own || isOnline(entry), entry.lastSeen,
                            own ? connected : entry.connected, entry.protocol, own ? players : entry.players, own);
                }).toList();
    }

    /// 是否有在线的服务器没有连着总线，需要通过数据库给它留言。
    boolean anyCutOff(ServerId self) {
        return entries.entrySet().stream().anyMatch(item -> !item.getKey().equals(self) && isOnline(item.getValue())
                && !item.getValue().connected);
    }
}
