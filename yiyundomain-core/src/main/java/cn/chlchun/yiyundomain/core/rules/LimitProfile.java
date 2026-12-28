/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

import cn.chlchun.yiyundomain.core.model.Quota;
import java.util.Objects;

/// 限额档案。由平台层按权限匹配出玩家适用的档案。
///
/// @param sizeX                  X 方向尺寸上下限（闭区间，方块数）
/// @param sizeY                  Y 方向尺寸上下限
/// @param sizeZ                  Z 方向尺寸上下限
/// @param minY                   允许的最低方块 Y（还要同时满足世界边界）
/// @param maxY                   允许的最高方块 Y
/// @param maxDepth               子领地最大嵌套深度；0 表示不允许子领地
/// @param maxSubdomainsPerDomain 每块领地的直接子领地数量上限
/// @param maxDomains             领地数量上限
/// @param maxDomainsInWorld      在这个世界里的领地数量上限，和总数上限同时生效
/// @param countScope             领地数量和面积的统计范围。`WORLD` 只影响数量，面积仍按本服统计
/// @param countSubdomains        统计数量时是否计入子领地
/// @param areaBudget             所有顶层领地的底面积总和上限
/// @param minTopLevelDistance    与其他人的顶层领地之间的最小水平间距（方块数）
/// @param maxMembersPerDomain    每块领地的成员上限
/// @param maxRoles               每名玩家的身份上限，包括自带的
public record LimitProfile(
        Range sizeX,
        Range sizeY,
        Range sizeZ,
        int minY,
        int maxY,
        int maxDepth,
        int maxSubdomainsPerDomain,
        int maxDomains,
        int maxDomainsInWorld,
        CountScope countScope,
        boolean countSubdomains,
        long areaBudget,
        int minTopLevelDistance,
        int maxMembersPerDomain,
        int maxRoles) {

    /// 不做任何限制的档案（管理员、测试）。
    public static final LimitProfile UNLIMITED = new LimitProfile(
            Range.ANY, Range.ANY, Range.ANY, Integer.MIN_VALUE, Integer.MAX_VALUE,
            Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, CountScope.SERVER, false,
            Long.MAX_VALUE, 0, Integer.MAX_VALUE, Integer.MAX_VALUE);

    public LimitProfile {
        Objects.requireNonNull(sizeX, "sizeX");
        Objects.requireNonNull(sizeY, "sizeY");
        Objects.requireNonNull(sizeZ, "sizeZ");
        Objects.requireNonNull(countScope, "countScope");
        if (minY > maxY) {
            throw new IllegalArgumentException("minY 不能大于 maxY");
        }
        if (maxDepth < 0 || maxSubdomainsPerDomain < 0 || maxDomains < 0 || maxDomainsInWorld < 0 || areaBudget < 0
                || minTopLevelDistance < 0 || maxMembersPerDomain < 0 || maxRoles < 0) {
            throw new IllegalArgumentException("限额不能为负数");
        }
    }

    /// 去掉尺寸和面积的限制，其他限制不变。
    public LimitProfile withoutSize() {
        return new LimitProfile(Range.ANY, Range.ANY, Range.ANY, Integer.MIN_VALUE, Integer.MAX_VALUE, maxDepth, maxSubdomainsPerDomain,
                maxDomains, maxDomainsInWorld, countScope, countSubdomains, Long.MAX_VALUE, minTopLevelDistance, maxMembersPerDomain, maxRoles);
    }

    /// 加上管理员单独给玩家的额度。原来不限的仍然不限，单独给某个世界设的数量上限不变。
    public LimitProfile plus(Quota extra) {
        if (extra.isEmpty()) {
            return this;
        }
        int domains = maxDomains == Integer.MAX_VALUE ? maxDomains
                : Math.clamp((long) maxDomains + extra.domains(), 0, Integer.MAX_VALUE);
        long area = areaBudget == Long.MAX_VALUE || extra.area() > Long.MAX_VALUE - areaBudget
                ? Long.MAX_VALUE : Math.max(0, areaBudget + extra.area());
        return new LimitProfile(sizeX, sizeY, sizeZ, minY, maxY, maxDepth, maxSubdomainsPerDomain, domains,
                maxDomainsInWorld, countScope, countSubdomains, area, minTopLevelDistance, maxMembersPerDomain, maxRoles);
    }

    /// 闭区间 `[min, max]`。
    public record Range(int min, int max) {
        public static final Range ANY = new Range(1, Integer.MAX_VALUE);

        public Range {
            if (min < 1 || min > max) {
                throw new IllegalArgumentException("非法的尺寸范围: " + min + ".." + max);
            }
        }

        public boolean contains(int value) {
            return value >= min && value <= max;
        }
    }

    /// 领地数量的统计范围。
    public enum CountScope {
        /// 只统计本服的领地。
        SERVER,
        /// 统计全网的领地。没有开启群组服时与 SERVER 相同。
        NETWORK,
        /// 只统计同一个世界的领地。
        WORLD
    }
}
