/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/// 查询领地。结果是不可变的快照。
public interface DomainQuery {

    List<DomainView> ancestors(DomainId id);

    List<DomainView> descendants(DomainId id);

    default Optional<DomainView> root(DomainId id) {
        List<DomainView> chain = ancestors(id);
        return chain.isEmpty() ? byId(id) : Optional.of(chain.getLast());
    }

    default Optional<DomainView> parent(DomainId id) {
        return byId(id).flatMap(DomainView::parent).flatMap(this::byId);
    }

    DomainSearch search();

    record Statistics(int count, long area, long members, long frozen, long listings) {}

    default Statistics statistics(UUID owner) { throw new UnsupportedOperationException(); }

    /// 某个方块所在的、最深一层的领地；荒野为空。
    Optional<DomainView> at(UUID world, int x, int y, int z);

    Optional<DomainView> byId(DomainId id);

    Optional<DomainView> byName(String name);

    List<DomainView> ownedBy(UUID player);

    /// 直接下级的子领地。
    List<DomainView> children(DomainId id);

    /// 玩家在某个位置有没有这项权限，包含世界默认规则。
    ///
    /// @throws IllegalArgumentException 没有注册这个 flag
    boolean check(UUID player, UUID world, int x, int y, int z, FlagKey flag);

    /// 某个位置允不允许这种环境行为，例如爆炸、流体。包含世界默认规则。
    ///
    /// @throws IllegalArgumentException 没有注册这个 flag
    boolean checkEnvironment(UUID world, int x, int y, int z, FlagKey flag);

    /// 说明是哪条规则决定了玩家的权限。比 [#check] 慢，只在需要向玩家解释时使用。
    ///
    /// @throws IllegalArgumentException 没有注册这个 flag
    Explanation explain(UUID player, UUID world, int x, int y, int z, FlagKey flag);

    /// @param reason 决定结果的一层，例如 `OWNER`、`ROLE_RULE`、`GUEST_RULE`、`WORLD_DEFAULT`
    /// @param domain 做出决定的领地；来自世界默认或 flag 默认值时为空
    record Explanation(boolean allowed, String reason, Optional<DomainId> domain) {
    }
}
