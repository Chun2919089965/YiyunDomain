/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.lifecycle;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.List;
import java.util.Objects;

/// 删除的规划结果。
///
/// @param deleted 要删除的领地（目标及同主人的子领地）
/// @param moved   被挂到上一级的其他人的子领地，以及因此受影响的领地
public record DeletePlan(List<Domain> deleted, List<Domain> moved) {

    public DeletePlan {
        deleted = List.copyOf(deleted);
        moved = List.copyOf(moved);
    }

    /// 生成可以一次提交的修改。
    public ChangeSet changes(DomainSnapshot snapshot) {
        ChangeSet.Builder builder = ChangeSet.builder();
        deleted.forEach(domain -> builder.remove(domain.id()));
        for (Domain domain : moved) {
            DomainRecord record = Objects.requireNonNull(snapshot.record(domain.id()));
            builder.upsert(record.withDomain(domain));
        }
        return builder.build();
    }
}
