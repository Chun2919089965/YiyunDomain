/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.core.flag.Bits;
import java.util.Map;
import java.util.UUID;

/// 一块领地预先编译好的最终权限。不可变，任何线程都可以读取。
///
/// 热路径上的一次检查是：查玩家表 → 取位集 → 测一位，不分配任何对象。
public final class CompiledAccess {

    private final long[] guest;
    private final long[] environment;
    private final Map<UUID, Access> players;

    CompiledAccess(long[] guest, long[] environment, Map<UUID, Access> players) {
        this.guest = guest;
        this.environment = environment;
        this.players = players;
    }

    /// 权限类 flag 的最终结果。不在玩家表中的人（包括被锁定的出租人）按访客判定。
    public boolean privilege(UUID player, int flagId) {
        Access access = players.get(player);
        if (access == null) {
            return Bits.test(guest, flagId);
        }
        Access current = access.current();
        return current.full || Bits.test(current.bits, flagId);
    }

    public boolean guest(int flagId) {
        return Bits.test(guest, flagId);
    }

    /// 环境类 flag 的最终结果。
    public boolean environment(int flagId) {
        return Bits.test(environment, flagId);
    }

    /// 玩家表的大小：主人、管理者和成员（含继承来的），供内存统计使用。
    public int playerEntries() {
        return players.size();
    }
}
