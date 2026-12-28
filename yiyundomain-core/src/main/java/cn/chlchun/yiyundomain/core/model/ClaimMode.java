/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;

/// 圈地方式。怎么圈就怎么算钱：圈地价格、扩缩的差价、退款和维护费都按 [#measure]。
public enum ClaimMode {
    /// 三维：高度由点的两个角决定，按体积算。
    CUBOID,
    /// 平面：只看水平范围，高度自动拉满，按面积算。
    FLAT;

    /// 计价的格数。
    public long measure(DomainShape shape) {
        return this == CUBOID && !shape.flat() ? shape.volume() : shape.footprintArea();
    }

    public long measure(Cuboid bounds) {
        return this == CUBOID ? bounds.volume() : bounds.area();
    }
}
