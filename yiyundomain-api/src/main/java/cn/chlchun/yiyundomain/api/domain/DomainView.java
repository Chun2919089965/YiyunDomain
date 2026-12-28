/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.domain;

import cn.chlchun.yiyundomain.api.DomainEditor;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/// 领地的不可变只读视图。变更通过服务接口提交，提交后重新查询以获取最新状态。
///
/// 视图来自不可变快照，可以在任何线程上读取。
public interface DomainView {

    Instant createdAt();

    Instant updatedAt();

    Instant ownerSince();

    String serverId();

    Optional<String> display();

    Optional<DomainEditor.Spot> teleportPoint();

    DomainEditor.Decoration decoration();

    DomainEditor.Inheritance inheritance();

    Map<FlagKey, TriState> guestPermissions();

    Map<FlagKey, TriState> environmentPermissions();

    Map<String, String> data(String namespace);

    boolean isTopLevel();

    DomainId id();

    /// 标识名，全网唯一（不区分大小写）。
    String name();

    UUID owner();

    /// 所在世界的 UID。
    UUID world();

    /// 领地的真实范围，包含全部区域。位置归属、体积和投影面积应使用此形状计算。
    DomainShape shape();

    default boolean isFlat() { return shape().flat(); }

    default boolean containsXZ(int east, int south) { return shape().containsXZ(east, south); }

    default boolean contains(int east, int height, int south) { return shape().contains(east, height, south); }

    /// 所有区域的包围盒；可能覆盖空洞或区域之间不属于领地的方块。
    default Cuboid bounds() { return shape().envelope(); }

    /// 父领地；顶层领地为空。
    Optional<DomainId> parent();

    /// 嵌套深度，顶层领地为 0。
    int depth();

    DomainState state();

    /// 冻结原因；状态为正常时为空集合。
    Set<FreezeReason> freezeReasons();

    /// 每次修改加 1，用于缓存失效和跨服幂等。
    long version();
}
