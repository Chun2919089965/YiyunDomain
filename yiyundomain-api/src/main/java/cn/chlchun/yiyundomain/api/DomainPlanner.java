/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.result.Failure;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/// 不修改任何数据的预先检查。
public interface DomainPlanner {

    boolean isFlatWorld(UUID world);

    /// 检查能不能在这里创建领地。
    Preview preflight(UUID owner, UUID world, Cuboid bounds);

    ShapePreview preflight(UUID owner, UUID world, DomainShape shape);

    record ShapePreview(DomainShape shape, BigDecimal price, List<DomainId> conflicts, List<Failure> failures) {
        public ShapePreview {
            conflicts = List.copyOf(conflicts);
            failures = List.copyOf(failures);
        }
        public boolean isAllowed() { return failures.isEmpty(); }
    }

    /// 以某个方块为中心，在期望尺寸以内找出最大的可行范围。
    ///
    /// @param desired 期望的范围，必须包含中心
    /// @return 中心已经在别人的领地里、或者放不下最小尺寸时为空
    Optional<Fit> fit(UUID owner, UUID world, int x, int y, int z, Cuboid desired);

    /// @param price     价格；没有经济插件时为 0
    /// @param conflicts 冲突的领地
    /// @param failures  不能创建的全部原因；为空表示可以创建
    record Preview(Cuboid bounds, boolean flat, BigDecimal price, List<DomainId> conflicts, List<Failure> failures) {
        public Preview {
            conflicts = List.copyOf(conflicts);
            failures = List.copyOf(failures);
        }

        public boolean isAllowed() {
            return failures.isEmpty();
        }
    }

    /// @param limited 没有达到期望尺寸的方向
    record Fit(DomainShape shape, Set<Face> limited) {
        public Cuboid bounds() { return shape.envelope(); }

        public Fit {
            limited = Set.copyOf(limited);
        }
    }
}
