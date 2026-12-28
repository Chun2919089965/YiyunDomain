/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

/// 某个玩家在某块领地里预先算好的权限：要么完全放行（主人、管理者），要么是一份最终结果位集。
final class Access {

    static final Access FULL = new Access(true, new long[0]);

    final boolean full;
    final long[] bits;
    private final long expires;
    private final @org.jspecify.annotations.Nullable Access fallback;

    private Access(boolean full, long[] bits) {
        this(full, bits, Long.MAX_VALUE, null);
    }

    private Access(boolean full, long[] bits, long expires, @org.jspecify.annotations.Nullable Access fallback) {
        this.full = full;
        this.bits = bits;
        this.expires = expires;
        this.fallback = fallback;
    }

    Access until(long deadline, Access next) {
        return new Access(full, bits, deadline, next);
    }

    Access current() {
        if (fallback == null) { return this; }
        long now = System.currentTimeMillis();
        Access current = this;
        while (current.fallback != null && now >= current.expires) { current = current.fallback; }
        return current;
    }

    static Access of(long[] bits) {
        return new Access(false, bits);
    }
}
