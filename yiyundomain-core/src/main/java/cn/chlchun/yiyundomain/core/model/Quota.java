/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.util.Objects;
import java.util.UUID;

/// 管理员单独给一名玩家的额度，加在限额档案之上，全网有效。负数表示减少。
///
/// @param domains 增加的领地数量
/// @param area    增加的面积预算
public record Quota(UUID player, int domains, long area) {

    public Quota {
        Objects.requireNonNull(player, "player");
    }

    public static Quota none(UUID player) {
        return new Quota(player, 0, 0);
    }

    public boolean isEmpty() {
        return domains == 0 && area == 0;
    }
}
