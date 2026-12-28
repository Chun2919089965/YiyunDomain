/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.edit;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import org.jspecify.annotations.Nullable;

/// 编辑范围时的附加限制，例如余额能支付的范围、附属插件的约束。
///
/// 面向外推时越远越难满足、向内收时越近越难满足，所以可以用二分查找找到停住的位置。
@FunctionalInterface
public interface EditLimit {

    /// @return 这个范围不可接受的原因；可以接受时为 `null`
    @Nullable FaceStop check(Cuboid proposed);
}
