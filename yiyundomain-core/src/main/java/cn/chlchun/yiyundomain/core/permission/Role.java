/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import java.util.List;
import java.util.UUID;

/// 玩家在一块领地里的身份，决定能做哪些**管理操作**。
/// 和保护检查使用同一条成员链。
public enum Role {
    GUEST,
    MEMBER,
    MANAGER,
    OWNER;

    public boolean atLeast(Role other) {
        return compareTo(other) >= 0;
    }

    /// 出租中的领地，它的主人仍然是 [#OWNER]（管理操作由"出租中不能修改"拦截），只是保护检查按访客处理。
    public static Role of(DomainGraph graph, Domain domain, UUID player) {
        Chain chain = Chain.of(domain, graph);
        if (domain.owner().equals(player) || chain.ownedLevel(player) != null) {
            return OWNER;
        }
        List<Member> records = chain.memberRecords(player, graph);
        if (records.stream().anyMatch(Member::manager)) {
            return MANAGER;
        }
        return records.isEmpty() ? GUEST : MEMBER;
    }
}
