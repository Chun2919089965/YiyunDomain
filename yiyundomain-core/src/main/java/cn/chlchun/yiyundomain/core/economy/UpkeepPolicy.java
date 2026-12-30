/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.economy;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.ClaimModes;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 维护费的规则。
///
/// @param modes       每个世界按体积还是按面积算，和圈地价格一样
/// @param time        扣费的钟点
/// @param weekday     每周扣费时是星期几；为空表示每天扣
/// @param grace       欠费多久之后归档
/// @param reminder    扣费前多久提醒
/// @param chargeMissed 停服期间错过的周期是否补扣
public record UpkeepPolicy(
        boolean enabled,
        ClaimModes modes,
        BigDecimal unitPrice,
        Map<UUID, BigDecimal> worldPrices,
        ZoneId zone,
        LocalTime time,
        @Nullable DayOfWeek weekday,
        Duration grace,
        Duration reminder,
        boolean chargeMissed, BigDecimal flatPrice) {

    public UpkeepPolicy(boolean enabled, ClaimModes modes, BigDecimal unitPrice, Map<UUID, BigDecimal> worldPrices,
                        ZoneId zone, LocalTime time, @Nullable DayOfWeek weekday, Duration grace, Duration reminder, boolean chargeMissed) {
        this(enabled, modes, unitPrice, worldPrices, zone, time, weekday, grace, reminder, chargeMissed, unitPrice);
    }

    public BigDecimal unit(UUID world, boolean flat) { return worldPrices.getOrDefault(world, flat ? flatPrice : unitPrice); }

    public static final UpkeepPolicy DISABLED = new UpkeepPolicy(false, ClaimModes.CUBOID, BigDecimal.ZERO,
            Map.of(), ZoneId.of("UTC"), LocalTime.of(4, 0), null, Duration.ofDays(7), Duration.ofHours(24), false);

    public UpkeepPolicy {
        worldPrices = Map.copyOf(worldPrices);
    }

    /// 严格晚于 `after` 的下一个扣费时间。
    public Instant next(Instant after) {
        ZonedDateTime candidate = after.atZone(zone).with(time);
        if (weekday != null) {
            candidate = candidate.with(TemporalAdjusters.nextOrSame(weekday)).with(time);
        }
        while (!candidate.toInstant().isAfter(after)) {
            candidate = weekday == null ? candidate.plusDays(1) : candidate.plusWeeks(1);
        }
        return candidate.toInstant();
    }

    /// 由这块领地的主人承担维护费：顶层领地，或主人和父领地不同的子领地（父领地的维护费里会扣掉它）。
    public static boolean isLiable(DomainSnapshot snapshot, Domain domain) {
        Domain parent = domain.parentId() == null ? null : snapshot.domain(domain.parentId());
        return parent == null || !parent.owner().equals(domain.owner());
    }

    /// 一个周期的费用：自己的格数减去其中属于别人的子领地。
    ///
    /// @param discount 主人限额档案中的折扣系数，1 表示不打折
    public Money cost(DomainSnapshot snapshot, Domain domain, BigDecimal discount) {
        ClaimMode mode = domain.isFlat() ? ClaimMode.FLAT : modes.of(domain.world());
        long size = mode.measure(domain.shape());
        var excluded = new ArrayList<Cuboid>();
        long foreign = foreignSize(snapshot, domain, mode, excluded);
        size -= mode == ClaimMode.FLAT ? DomainShape.projectedArea(excluded) : foreign;
        BigDecimal unit = unit(domain.world(), mode == ClaimMode.FLAT);
        return Money.rounded(unit.multiply(BigDecimal.valueOf(Math.max(0, size))).multiply(discount));
    }

    private static long foreignSize(DomainSnapshot snapshot, Domain domain, ClaimMode mode,
                                    List<Cuboid> excluded) {
        long size = 0;
        for (Domain child : snapshot.children(domain.id())) {
            if (child.state().isInWorld()) {
                if (child.owner().equals(domain.owner())) {
                    size += foreignSize(snapshot, child, mode, excluded);
                } else if (mode == ClaimMode.FLAT) {
                    child.shape().regions().forEach(part -> excluded.add(part.bounds()));
                } else {
                    size += child.shape().volume();
                }
            }
        }
        return size;
    }
}
