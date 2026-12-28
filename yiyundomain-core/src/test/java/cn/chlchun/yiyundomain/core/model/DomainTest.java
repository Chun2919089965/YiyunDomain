/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DomainTest {

    @Test
    void updateCreatesNewVersionAndKeepsOriginal() {
        Domain domain = top("home", ALICE, column(0, 0, 9, 9));
        Instant later = NOW.plusSeconds(60);
        Domain moved = domain.withBounds(column(10, 10, 19, 19), later);
        assertEquals(1, domain.version());
        assertEquals(2, moved.version());
        assertEquals(later, moved.updatedAt());
        assertEquals(NOW, moved.createdAt());
        assertEquals(column(0, 0, 9, 9), domain.bounds());
        Domain sold = moved.withOwner(BOB, later);
        assertEquals(BOB, sold.owner());
        assertEquals(later, sold.ownerSince());
    }

    @Test
    void constructorEnforcesSelfConsistency() {
        Domain domain = top("home", ALICE, column(0, 0, 9, 9));
        assertThrows(IllegalArgumentException.class,
                () -> domain.update(NOW, e -> e.state(DomainState.FROZEN, Set.of(), null)), "冻结必须有原因");
        assertThrows(IllegalArgumentException.class,
                () -> domain.update(NOW, e -> e.state(DomainState.ACTIVE, Set.of(FreezeReason.ADMIN), null)));
        assertThrows(IllegalArgumentException.class,
                () -> domain.update(NOW, e -> e.state(DomainState.ARCHIVED, Set.of(), null)), "归档必须有归档时间");
        assertThrows(IllegalArgumentException.class, () -> domain.update(NOW, e -> e.parent(null, 1)));
        assertThrows(IllegalArgumentException.class, () -> domain.update(NOW, e -> e.parent(domain.id(), 1)));
        assertThrows(IllegalArgumentException.class, () -> domain.update(NOW, e -> e.name(" ")));
    }

    @Test
    void ruleSetDropsInheritAndIsImmutable() {
        RuleSet rules = RuleSet.of(Map.of(BuiltinFlags.BUILD, TriState.DENY, BuiltinFlags.CONTAINER, TriState.INHERIT));
        assertEquals(1, rules.size());
        assertEquals(TriState.INHERIT, rules.get(BuiltinFlags.CONTAINER));
        RuleSet changed = rules.with(BuiltinFlags.BUILD, TriState.INHERIT);
        assertTrue(changed.isEmpty());
        assertEquals(TriState.DENY, rules.get(BuiltinFlags.BUILD));
        assertEquals(RuleSet.builder().deny(BuiltinFlags.BUILD).build(), rules);
    }

    @Test
    void rentalsRequireIndependentSubdomains() {
        Domain domain = top("home", ALICE, column(0, 0, 9, 9));
        Rental rental = Rental.terms(domain.id(), Money.ZERO, Duration.ofDays(1), 1, false, null, 0, false);
        assertThrows(IllegalArgumentException.class, () -> DomainRecord.of(domain).withRental(rental));
        assertThrows(IllegalArgumentException.class, () -> Rental.terms(domain.id(), Money.ZERO, Duration.ZERO, 1,
                false, null, 0, false));
    }

    @Test
    void attachmentsAreNamespacedAndBounded() {
        Attachments attachments = Attachments.EMPTY.put("cores", "tier", "basic").put("cores", "x", "1");
        assertEquals("basic", attachments.get("cores", "tier").orElseThrow());
        assertTrue(attachments.remove("cores", "tier").get("cores", "tier").isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> Attachments.EMPTY.put("big", "v", "x".repeat(Attachments.MAX_VALUE_LENGTH + 1)));
    }

    @Test
    void uuidV7CarriesTimestampAndVersion() {
        long millis = 1_766_275_200_000L;
        UUID uuid = UuidV7.create(millis, new Random(42));
        assertEquals(7, uuid.version());
        assertEquals(2, uuid.variant());
        assertEquals(millis, UuidV7.timestamp(uuid));
        assertTrue(UuidV7.create(millis + 1, new Random(1)).compareTo(UuidV7.create(millis, new Random(1))) > 0);
        assertThrows(IllegalArgumentException.class, () -> UuidV7.timestamp(UUID.randomUUID()));
    }

    @Test
    void domainNamesCompareCaseInsensitively() {
        assertEquals(DomainNames.normalize("Town"), DomainNames.normalize("TOWN"));
        assertEquals("i", DomainNames.normalize("I"), "使用 Locale.ROOT，不受土耳其语等区域设置影响");
    }
}
