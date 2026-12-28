/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.economy;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD_2;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.ClaimModes;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PolicyTest {

    private static PricePolicy price(List<PricePolicy.Tier> tiers, String perDomain) {
        return new PricePolicy(ClaimModes.FLAT, new BigDecimal("0.1"), Map.of(WORLD_2, new BigDecimal("1")),
                tiers, new BigDecimal(perDomain), new BigDecimal("0.5"), refunds("0.8", "0.5"));
    }

    private static PricePolicy.Refunds refunds(String delete, String shrink) {
        return new PricePolicy.Refunds(new BigDecimal(delete), new BigDecimal(shrink));
    }

    @Test
    void linearPricePerWorldAndSubdomainDiscount() {
        PricePolicy policy = price(List.of(), "0.1");
        assertEquals(Money.of("10.00"), policy.create(WORLD, column(0, 0, 9, 9), false, 0));
        assertEquals(Money.of("100.00"), policy.create(WORLD_2, column(0, 0, 9, 9), false, 0));
        assertEquals(Money.of("12.00"), policy.create(WORLD, column(0, 0, 9, 9), false, 2));
        // 子领地打折，也不受"第 N 块更贵"影响。
        assertEquals(Money.of("5.00"), policy.create(WORLD, column(0, 0, 9, 9), true, 2));
    }

    /// 阶梯只影响超出的部分，跨档时总价不会跳变。
    @Test
    void tiersApplyToTheExcessOnly() {
        PricePolicy policy = price(List.of(new PricePolicy.Tier(100, BigDecimal.ONE),
                new PricePolicy.Tier(200, new BigDecimal("2"))), "0");
        assertEquals(Money.of("10.00"), policy.base(WORLD, column(0, 0, 9, 9), false));
        assertEquals(Money.of("12.00"), policy.base(WORLD, column(0, 0, 9, 10), false));
        assertEquals(Money.of("70.00"), policy.base(WORLD, column(0, 0, 9, 39), false));
    }

    /// 补的钱按现在的价格算，退的钱按实际花的算，删除和缩小各有各的比例。
    @Test
    void growthIsChargedAtTodaysPriceAndRefundsFollowWhatWasPaid() {
        PricePolicy policy = price(List.of(), "0");
        Cuboid small = column(0, 0, 9, 9);
        Cuboid large = column(0, 0, 19, 9);
        assertEquals(new BigDecimal("10.00"), policy.resize(WORLD, small, large, false, Money.of("3")));
        assertEquals(new BigDecimal("-5.00"), policy.resize(WORLD, large, small, false, Money.of("20")));
        assertEquals(new BigDecimal("-1.00"), policy.resize(WORLD, large, small, false, Money.of("4")), "圈的时候便宜，退的也少");
        assertEquals(0, policy.resize(WORLD, large, small, false, Money.ZERO).signum(), "免费圈的不退");
        assertEquals(Money.of("8.00"), policy.delete(Money.of("10")));
        assertEquals(Money.of("0.02"), policy.delete(Money.of("0.03")), "零头不多退");
        assertThrows(IllegalArgumentException.class, () -> refunds("1.01", "0"));
        assertThrows(IllegalArgumentException.class, () -> refunds("0", "-0.1"));
    }

    /// 去掉的部分占多少按价格的比例算；现在不收钱了，按大小算。
    @Test
    void theReleasedShareFollowsThePrice() {
        PricePolicy tiered = price(List.of(new PricePolicy.Tier(100, BigDecimal.ONE), new PricePolicy.Tier(200, new BigDecimal("3"))), "0");
        Cuboid small = column(0, 0, 9, 9);
        Cuboid large = column(0, 0, 19, 9);
        assertEquals(Money.of("30.00"), tiered.released(WORLD, large, small, false, Money.of("40")), "后面的一百格更贵");
        assertEquals(Money.of("20.00"), PricePolicy.FREE.released(WORLD, large, small, false, Money.of("40")));
        assertEquals(Money.ZERO, PricePolicy.FREE.released(WORLD, small, large, false, Money.of("40")));
        assertEquals(Money.ZERO, tiered.released(WORLD, large, large, false, Money.of("40")));
    }

    /// 怎么圈就怎么算钱：三维按体积，平面按面积，每个世界可以不同。
    @Test
    void pricesFollowTheClaimMode() {
        Cuboid low = box(0, 64, 0, 9, 73, 9);
        Cuboid high = box(0, 64, 0, 9, 83, 9);
        PricePolicy policy = new PricePolicy(new ClaimModes(ClaimMode.CUBOID, Map.of(WORLD_2, ClaimMode.FLAT)), new BigDecimal("0.1"),
                Map.of(), List.of(), BigDecimal.ZERO, BigDecimal.ONE, refunds("0.5", "0.5"));
        assertEquals(Money.of("100.00"), policy.create(WORLD, low, false, 0));
        assertEquals(new BigDecimal("100.00"), policy.resize(WORLD, low, high, false, Money.ZERO), "加高要补钱");
        assertEquals(new BigDecimal("-50.00"), policy.resize(WORLD, high, low, false, Money.of("200")));
        assertEquals(Money.of("10.00"), policy.create(WORLD_2, low, false, 0));
        assertEquals(0, policy.resize(WORLD_2, high, low, false, Money.of("200")).signum(), "高度不影响价格");
    }

    @Test
    void upkeepFollowsTheClaimMode() {
        Domain town = top("town", ALICE, box(0, 64, 0, 9, 73, 9));
        Domain shop = child("shop", town, BOB, box(0, 64, 0, 4, 68, 4));
        DomainSnapshot s = Fixtures.snapshot(town, shop);
        assertEquals(Money.of("875.00"), upkeep(ClaimModes.CUBOID).cost(s, town, BigDecimal.ONE));
        assertEquals(Money.of("75.00"), upkeep(ClaimModes.FLAT).cost(s, town, BigDecimal.ONE));
    }

    private static UpkeepPolicy upkeep(ClaimModes modes) {
        return new UpkeepPolicy(true, modes, BigDecimal.ONE, Map.of(), ZoneId.of("UTC"), LocalTime.of(4, 0), null,
                Duration.ofDays(1), Duration.ofHours(1), false);
    }

    @Test
    void chargeTimesFollowTheServerTimeZone() {
        UpkeepPolicy daily = new UpkeepPolicy(true, ClaimModes.FLAT, BigDecimal.ONE, Map.of(),
                ZoneId.of("Asia/Shanghai"), LocalTime.of(4, 0), null, Duration.ofDays(1), Duration.ofHours(1), false);
        assertEquals(Instant.parse("2026-12-21T20:00:00Z"), daily.next(Instant.parse("2026-12-21T00:00:00Z")));
        assertEquals(Instant.parse("2026-12-22T20:00:00Z"), daily.next(Instant.parse("2026-12-21T20:00:00Z")));
        UpkeepPolicy weekly = new UpkeepPolicy(true, ClaimModes.FLAT, BigDecimal.ONE, Map.of(),
                ZoneId.of("UTC"), LocalTime.of(4, 0), DayOfWeek.MONDAY, Duration.ofDays(1), Duration.ofHours(1), false);
        // 2026-12-21 是星期一。
        assertEquals(Instant.parse("2026-12-21T04:00:00Z"), weekly.next(Instant.parse("2026-12-21T00:00:00Z")));
        assertEquals(Instant.parse("2026-12-28T04:00:00Z"), weekly.next(Instant.parse("2026-12-21T04:00:00Z")));
    }
}
