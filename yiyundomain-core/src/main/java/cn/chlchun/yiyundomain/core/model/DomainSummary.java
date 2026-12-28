/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import java.util.UUID;

/// 查找和列表用到的那部分领地信息。[Domain] 有完整数据；代理端的网络目录里只有这些。
public interface DomainSummary {

    String name();

    UUID owner();

    ServerId server();

    UUID world();

    DomainShape shape();

    default Cuboid bounds() { return shape().envelope(); }

    DomainState state();

    boolean isTopLevel();
}
