/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.domain;

import java.util.EnumSet;
import java.util.Set;

/// 冻结原因。一块领地可以同时有多个原因，所有原因都解除后才自动解冻。
public enum FreezeReason {
    /// 维护费欠费，补缴后解除。
    UPKEEP(1),
    /// 主人长期没有在任何一台服上线，主人上线后解除。
    INACTIVE(2),
    /// 管理员手动冻结，管理员解冻后解除。
    ADMIN(4);

    private final int bit;

    FreezeReason(int bit) {
        this.bit = bit;
    }

    /// 数据库中位集的取值（`freeze_reasons` 列）。
    public int bit() {
        return bit;
    }

    public static int toBits(Set<FreezeReason> reasons) {
        int bits = 0;
        for (FreezeReason reason : reasons) {
            bits |= reason.bit;
        }
        return bits;
    }

    public static Set<FreezeReason> fromBits(int bits) {
        EnumSet<FreezeReason> set = EnumSet.noneOf(FreezeReason.class);
        for (FreezeReason reason : values()) {
            if ((bits & reason.bit) != 0) {
                set.add(reason);
            }
        }
        return Set.copyOf(set);
    }
}
