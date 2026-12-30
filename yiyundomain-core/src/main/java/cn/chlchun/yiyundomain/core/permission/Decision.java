/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.model.RoleId;
import org.jspecify.annotations.Nullable;

/// 一次判定的结果和原因：是哪一层、哪块领地、哪个 flag 做出的决定。
///
/// 只在需要说明原因时计算（例如拒绝提示、`/yd debug`），热路径上的判定不付出这份成本。
///
/// @param domain             做出决定的领地；来自世界默认或 flag 默认值时为空
/// @param decidingFlag       明确设置了值的 flag（可能是被检查 flag 在 flag 树上的祖先）
/// @param role               原因为身份的权限时，是哪个身份
/// @param landlordRestricted 玩家是这块（或上级）出租单位的出租人，因此按访客判定
public record Decision(
        boolean allowed,
        Reason reason,
        @Nullable DomainId domain,
        @Nullable FlagKey decidingFlag,
        @Nullable RoleId role,
        boolean landlordRestricted,
        java.util.List<String> sources) {

    public Decision(boolean allowed, Reason reason, @Nullable DomainId domain, @Nullable FlagKey decidingFlag,
                    @Nullable RoleId role, boolean landlordRestricted) {
        this(allowed, reason, domain, decidingFlag, role, landlordRestricted, java.util.List.of());
    }

    public Decision { sources = java.util.List.copyOf(sources); }

    /// 权限判定命中的规则来源，可用于向玩家说明授权或拒绝的原因。
    public enum Reason {
        /// flag 未注册：不做保护，放行。
        UNKNOWN_FLAG,
        /// 全服禁用，普通行为放行，能力不授予。
        FLAG_DISABLED,
        FORCED,
        /// 荒野未配置规则，普通行为放行，能力不授予。
        WILDERNESS,
        OWNER,
        MANAGER,
        MEMBER_OVERRIDE,
        ROLE_RULE, PERSONAL, TEAM, EXTERNAL,
        GUEST_RULE,
        ENVIRONMENT_RULE,
        WORLD_DEFAULT,
        FLAG_DEFAULT
    }

    static Decision of(boolean allowed, Reason reason) {
        return new Decision(allowed, reason, null, null, null, false);
    }
}
