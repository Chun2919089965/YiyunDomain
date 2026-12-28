/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.edit;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.math.BigDecimal;

/// 一个面推到这里就停住的原因。
public sealed interface FaceStop {

    /// 碰到邻居领地（`distance` 是要求的最小间距，0 表示紧贴）。
    record Neighbor(DomainId domain, int distance) implements FaceStop {}

    /// 到达父领地边界。
    record Parent(DomainId domain) implements FaceStop {}

    /// 缩小时碰到子领地。
    record Child(DomainId domain) implements FaceStop {}

    /// 达到尺寸上限。
    record MaxSize(Axis axis, int max) implements FaceStop {}

    /// 达到尺寸下限。
    record MinSize(Axis axis, int min) implements FaceStop {}

    /// 达到允许的最低或最高高度。
    record Height(int y) implements FaceStop {}

    /// 面积预算用完。
    record AreaBudget(long max) implements FaceStop {}

    /// 余额不够继续扩展。`price` 是再往外一格需要的差价。
    record Balance(BigDecimal price, BigDecimal balance) implements FaceStop {}

    /// 附属插件的约束。`reasonKey` 是附属提供的翻译键。
    record Constraint(String namespace, String reasonKey) implements FaceStop {}
}
