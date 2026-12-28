/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一块领地向上的继承链，由编译器和解释器共用，保证两者的语义完全一致。
///
/// - **成员链**：从本领地开始，只要当前领地开启了"继承父领地成员"，就把父领地加进来。
///   链上领地的主人、管理者、成员在本领地都生效。
/// - **规则链**：同理，按"继承父领地规则"决定。链上领地的访客规则和环境规则依次生效。
/// - **被锁定的出租人**：链上任何一块有进行中租约的领地，它的主人在本领地按访客处理。
record Chain(Domain target, List<Domain> memberLevels, List<Domain> ruleLevels, Set<UUID> lockedOwners) {

    static Chain of(Domain target, DomainGraph graph) {
        List<Domain> ancestry = new ArrayList<>();
        for (Domain current = target; current != null; current = parentOf(current, graph)) {
            ancestry.add(current);
        }
        Set<UUID> locked = new HashSet<>();
        for (Domain level : ancestry) {
            if (graph.isLeased(level.id())) {
                locked.add(level.owner());
            }
        }
        return new Chain(target, prefix(ancestry, true), prefix(ancestry, false), Set.copyOf(locked));
    }

    private static @Nullable Domain parentOf(Domain domain, DomainGraph graph) {
        if (domain.parentId() == null) {
            return null;
        }
        Domain parent = graph.domain(domain.parentId());
        if (parent == null) {
            throw new IllegalStateException("领地 " + domain.id() + " 的父领地不存在: " + domain.parentId());
        }
        return parent;
    }

    private static List<Domain> prefix(List<Domain> ancestry, boolean members) {
        List<Domain> levels = new ArrayList<>();
        for (Domain level : ancestry) {
            levels.add(level);
            boolean inherits = members ? level.settings().inheritMembers() : level.settings().inheritRules();
            if (!inherits) {
                break;
            }
        }
        return List.copyOf(levels);
    }

    /// 玩家在成员链上的成员记录，最近的在前。被锁定的出租人返回空列表。
    List<Member> memberRecords(UUID player, DomainGraph graph) {
        if (lockedOwners.contains(player)) {
            return List.of();
        }
        List<Member> records = new ArrayList<>();
        for (Domain level : memberLevels) {
            Member member = graph.member(level.id(), player);
            if (member != null && (member.expiresAt() == null || member.expiresAt().toEpochMilli() > System.currentTimeMillis())) {
                records.add(member);
            }
        }
        return records;
    }

    /// 成员链上第一个以该玩家为主人的领地；被锁定的出租人返回 `null`。
    @Nullable Domain ownedLevel(UUID player) {
        if (lockedOwners.contains(player)) {
            return null;
        }
        for (Domain level : memberLevels) {
            if (level.owner().equals(player)) {
                return level;
            }
        }
        return null;
    }
}
