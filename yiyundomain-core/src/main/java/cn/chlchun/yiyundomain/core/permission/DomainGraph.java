/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import java.util.Collection;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 权限计算需要读取的领地数据。快照实现它；测试里可以用简单的映射实现。
public interface DomainGraph {

    @Nullable Domain domain(DomainId id);

    default cn.chlchun.yiyundomain.core.model.@Nullable RoleBook book(UUID owner) { return null; }

    /// 这块领地自己的、现在生效的成员（不含从父领地继承的）。租约期间是租户和他的朋友。
    Collection<Member> members(DomainId domain);

    @Nullable Member member(DomainId domain, UUID player);

    /// 成员现在的身份，从领地主人的身份里查找；没有身份或身份已经删除时返回 `null`。
    @Nullable MemberRole role(Member member);

    /// 这块领地是否有进行中的租约。
    boolean isLeased(DomainId domain);
}
