/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.lifecycle;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.List;
import java.util.Objects;

/// 把规划出的领地变化转换为 `ChangeSet`：保留每块领地原有的成员和出租信息。
final class Plans {

    private Plans() {
    }

    static ChangeSet changes(DomainSnapshot snapshot, List<Domain> first, List<Domain> second) {
        ChangeSet.Builder builder = ChangeSet.builder();
        add(snapshot, first, builder);
        add(snapshot, second, builder);
        return builder.build();
    }

    private static void add(DomainSnapshot snapshot, List<Domain> domains, ChangeSet.Builder builder) {
        for (Domain domain : domains) {
            DomainRecord record = Objects.requireNonNull(snapshot.record(domain.id()), "领地不存在: " + domain.id());
            // 冻结或归档的领地不能继续挂牌出售；归档时租约终止。
            if (domain.state() != DomainState.ACTIVE) {
                record = record.withSale(null);
            }
            Rental rental = record.rental();
            if (domain.state() == DomainState.ARCHIVED && rental != null) {
                record = record.withRental(null);
            }
            if (domain.state() == DomainState.ARCHIVED) {
                record = record.withUpkeep(null);
            }
            builder.upsert(record.withDomain(domain));
        }
    }
}
