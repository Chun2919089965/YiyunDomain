/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 创建领地的提议。
///
/// @param parent 父领地；创建顶层领地时为空
public record CreateProposal(String name, UUID owner, UUID world, DomainShape shape, @Nullable DomainId parent) {

    public CreateProposal(String name, UUID owner, UUID world, Cuboid bounds, @Nullable DomainId parent) {
        this(name, owner, world, DomainShape.of(bounds), parent);
    }

    public CreateProposal {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(shape, "shape");
    }
}
