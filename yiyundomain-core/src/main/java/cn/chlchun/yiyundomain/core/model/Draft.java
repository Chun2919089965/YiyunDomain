/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 下线后保留的选区或编辑草稿。
///
/// @param domain      正在编辑的领地；新建选区时为空
/// @param baseVersion 草稿基于的领地版本号，用来发现领地已被别人修改
public record Draft(UUID world, @Nullable DomainId domain, long baseVersion, Cuboid bounds, @Nullable Workspace workspace) {

    public record Parent(@Nullable DomainId id, long version) {
        public static Parent of(@Nullable Domain domain) {
            return domain == null ? new Parent(null, 0) : new Parent(domain.id(), domain.version());
        }
    }

    public record Workspace(DomainShape shape, @Nullable Parent parent) {
        public Workspace { Objects.requireNonNull(shape); }
    }

    public Draft(UUID world, @Nullable DomainId domain, long baseVersion, Cuboid bounds) {
        this(world, domain, baseVersion, bounds, null);
    }

    public Draft {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(bounds, "bounds");
    }
}
