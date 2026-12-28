/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.id;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/// UUIDv7 生成器（RFC 9562）：高 48 位是毫秒时间戳，其余是随机数。
///
/// 按时间有序，插入 B 树索引时局部性好；每毫秒有 74 位随机数，多台服务器各自生成也不会冲突。
public final class UuidV7 {

    private static final long TIMESTAMP_MASK = 0xFFFF_FFFF_FFFFL;

    private UuidV7() {
    }

    public static UUID next() {
        return create(System.currentTimeMillis(), ThreadLocalRandom.current());
    }

    public static UUID create(long epochMillis, RandomGenerator random) {
        long msb = ((epochMillis & TIMESTAMP_MASK) << 16) | 0x7000L | (random.nextLong() & 0x0FFFL);
        long lsb = (random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(msb, lsb);
    }

    /// 取出 UUIDv7 中的毫秒时间戳。
    ///
    /// @throws IllegalArgumentException 不是 UUIDv7
    public static long timestamp(UUID uuid) {
        if (uuid.version() != 7) {
            throw new IllegalArgumentException("不是 UUIDv7: " + uuid);
        }
        return uuid.getMostSignificantBits() >>> 16;
    }
}
