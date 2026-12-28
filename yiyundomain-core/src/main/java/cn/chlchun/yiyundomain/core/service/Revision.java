/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一块领地在某个时刻的内容，用来恢复到某次修改之前。
///
/// 只包含玩家自己设置的东西。主人、状态、出租、出售和维护费牵涉别人和钱，不随内容恢复。
public record Revision(
        String name,
        @Nullable String displayName,
        DomainShape shape,
        Appearance appearance,
        @Nullable Position teleport,
        DomainSettings settings,
        RuleSet envRules,
        RuleSet guestRules,
        Map<UUID, Member> members) {

    public Cuboid bounds() { return shape.envelope(); }

    public Revision {
        members = Map.copyOf(members);
    }

    public static Revision of(DomainRecord record) {
        Domain domain = record.domain();
        return new Revision(domain.name(), domain.displayName(), domain.shape(), domain.appearance(), domain.teleport(),
                domain.settings(), domain.envRules(), domain.guestRules(), record.members());
    }
}
