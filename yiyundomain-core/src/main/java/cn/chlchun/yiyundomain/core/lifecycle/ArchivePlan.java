/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.lifecycle;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.List;

/// 归档的规划结果。
///
/// @param archived    变为归档状态的领地（目标及同主人的子领地）
/// @param moved       被挂到上一级的其他人的子领地，以及因此调整了深度的后代
/// @param endedLeases 因归档而终止的租约所在的领地；退款由经济模块处理
public record ArchivePlan(List<Domain> archived, List<Domain> moved, List<DomainId> endedLeases) {

    public ArchivePlan {
        archived = List.copyOf(archived);
        moved = List.copyOf(moved);
        endedLeases = List.copyOf(endedLeases);
    }

    /// 生成可以一次提交的修改。
    public ChangeSet changes(DomainSnapshot snapshot) {
        return Plans.changes(snapshot, archived, moved);
    }
}
