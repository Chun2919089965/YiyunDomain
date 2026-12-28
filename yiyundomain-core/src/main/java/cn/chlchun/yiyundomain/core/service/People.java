/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/// 查找一块领地的管理人员，用来发送通知。
public final class People {

    private People() {
    }

    /// 主人和管理者。继承成员的子领地包括上级领地的管理者。
    public static Set<UUID> managers(DomainSnapshot snapshot, Domain domain) {
        Set<UUID> people = new LinkedHashSet<>();
        for (Domain level = domain; level != null; ) {
            people.add(level.owner());
            DomainRecord record = Objects.requireNonNull(snapshot.record(level.id()));
            for (Member member : record.members().values()) {
                if (member.manager()) {
                    people.add(member.player());
                }
            }
            level = level.parentId() == null || !level.settings().inheritMembers()
                    ? null : snapshot.domain(level.parentId());
        }
        return people;
    }
}
