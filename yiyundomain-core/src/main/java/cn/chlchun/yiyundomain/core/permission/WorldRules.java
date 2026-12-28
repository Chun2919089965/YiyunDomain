/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.core.model.RuleSet;
import java.util.Objects;

/// 一个世界的规则，来自 `flags/` 和 `worlds/`。
///
/// @param wilderness 荒野（没有领地的地方）：没有明确拒绝就放行
/// @param domains    领地里：判定顺序中"世界默认"那一层，在 flag 默认值之前
public record WorldRules(RuleSet wilderness, RuleSet domains) {

    public static final WorldRules NONE = new WorldRules(RuleSet.EMPTY, RuleSet.EMPTY);

    public WorldRules {
        Objects.requireNonNull(wilderness, "wilderness");
        Objects.requireNonNull(domains, "domains");
    }

    /// 荒野里有没有要检查的规则。没有时可以跳过荒野里的全部检查。
    public boolean restrictsWilderness() {
        return !wilderness.isEmpty();
    }
}
