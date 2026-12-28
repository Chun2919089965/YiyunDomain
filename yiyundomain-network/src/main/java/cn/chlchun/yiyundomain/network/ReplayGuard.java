/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.UUID;

/// 拒绝重复的消息和时间相差太多的消息。
///
/// 记住标识的时间比允许的时间差更长，所以截获的消息在任何时候重发都没有用。
final class ReplayGuard {

    /// 服务器之间的时钟最多差这么多。
    static final Duration WINDOW = Duration.ofMinutes(5);
    private static final Duration MEMORY = WINDOW.multipliedBy(2).plusMinutes(1);

    private final Clock clock;
    private final LinkedHashMap<UUID, Instant> seen = new LinkedHashMap<>();

    ReplayGuard(Clock clock) {
        this.clock = clock;
    }

    boolean isTimely(Envelope envelope) {
        return Duration.between(envelope.at(), clock.instant()).abs().compareTo(WINDOW) <= 0;
    }

    /// @return 是否第一次收到
    synchronized boolean accept(UUID id) {
        Instant now = clock.instant();
        while (!seen.isEmpty() && seen.firstEntry().getValue().plus(MEMORY).isBefore(now)) {
            seen.pollFirstEntry();
        }
        return seen.putIfAbsent(id, now) == null;
    }
}
