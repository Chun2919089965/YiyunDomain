/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.model.Domain;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/// 附属注册的领地约束，参与创建和扩缩的校验。
///
/// 例如领地核心附属要求"核心必须留在领地内"。在写线程上调用，必须快速，不能访问世界。
@FunctionalInterface
public interface DomainConstraint {

    /// @param before   修改前的领地；创建时为 `null`
    /// @param proposed 提议的新范围
    /// @return 不满足时返回失败原因，通常是 [Failure.ConstraintViolated]
    Optional<Failure> check(@Nullable Domain before, Cuboid proposed);

    default Optional<Failure> shape(@Nullable Domain before, DomainShape proposed) {
        for (var part : proposed.regions()) {
            Optional<Failure> failure = check(before, part.bounds());
            if (failure.isPresent()) { return failure; }
        }
        return Optional.empty();
    }
}
