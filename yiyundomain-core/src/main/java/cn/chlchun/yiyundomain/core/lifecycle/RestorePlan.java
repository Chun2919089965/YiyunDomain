/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.lifecycle;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.List;

/// 恢复的规划结果。
///
/// @param restored 恢复为正常状态的领地
/// @param moved    重新挂回的原子领地，以及因此调整了深度的后代
public record RestorePlan(List<Domain> restored, List<Domain> moved) {

    public RestorePlan {
        restored = List.copyOf(restored);
        moved = List.copyOf(moved);
    }

    /// 生成可以一次提交的修改。
    public ChangeSet changes(DomainSnapshot snapshot) {
        return Plans.changes(snapshot, restored, moved);
    }
}
