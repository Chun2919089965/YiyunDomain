/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.lifecycle;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.CAROL;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/// 领地状态模型。
class LifecyclePlannerTest {

    private static final Instant LATER = NOW.plus(Duration.ofDays(30));

    private final Domain town = top("town", ALICE, column(0, 0, 199, 199));
    private final Domain farm = child("farm", town, box(10, 0, 10, 50, 100, 50));
    private final Domain sold = child("sold", town, BOB, box(100, 0, 100, 150, 100, 150))
            .withSettings(DomainSettings.INDEPENDENT, NOW);
    private final Domain bobsRoom = child("room", sold, box(110, 0, 110, 120, 10, 120));

    private DomainSnapshot world() {
        return Fixtures.snapshot(town, farm, sold, bobsRoom);
    }

    /// 冻结状态只由事实推导：锁定、不活跃、欠费。同主人的子领地跟着父领地，其他人的不受影响。
    @Test
    void frozenStateFollowsTheFactsForTheWholeSameOwnerTree() {
        DomainSnapshot s = world();
        Upkeep owing = Upkeep.none(town.id()).owing(Money.of("5"), NOW);
        s = settle(s, s.record(town.id()).withUpkeep(owing));
        s = settle(s, s.record(town.id()).withDomain(Holds.lock(s.domain(town.id()), NOW)));
        assertEquals(Set.of(FreezeReason.UPKEEP, FreezeReason.ADMIN), s.domain(town.id()).freezeReasons());
        assertEquals(DomainState.FROZEN, s.domain(farm.id()).state(), "同主人的子领地一起冻结");
        assertEquals(DomainState.ACTIVE, s.domain(sold.id()).state(), "其他人的子领地不受影响");
        assertEquals(DomainState.ACTIVE, s.domain(bobsRoom.id()).state());
        assertTrue(Holds.isInherited(s, s.domain(farm.id())));
        assertFalse(Holds.isInherited(s, s.domain(town.id())));

        s = settle(s, s.record(town.id()).withUpkeep(owing.paid()));
        assertEquals(Set.of(FreezeReason.ADMIN), s.domain(farm.id()).freezeReasons(), "还有管理员锁定");
        // 换了主人的子领地不再跟着前主人的父领地冻结。
        s = settle(s, s.record(farm.id()).withDomain(s.domain(farm.id()).withOwner(BOB, LATER)));
        assertEquals(DomainState.ACTIVE, s.domain(farm.id()).state());
        s = settle(s, s.record(town.id()).withDomain(s.domain(town.id()).update(LATER,
                e -> e.attachments(Holds.lifted(town.attachments(), LATER)))));
        assertEquals(DomainState.ACTIVE, s.domain(town.id()).state());
        assertNotNullIndex(s, 20, 20);
    }

    private static DomainSnapshot settle(DomainSnapshot s, DomainRecord record) {
        return s.apply(Holds.settle(s, ChangeSet.upsert(record), LATER));
    }

    @Test
    void archivingTopLevelPromotesOtherOwnersSubdomainsAndRestoreReattachesThem() {
        DomainSnapshot s = world();
        ArchivePlan plan = LifecyclePlanner.archive(s, town.id(), NOW);
        assertEquals(Set.of(town.id(), farm.id()), Set.copyOf(plan.archived().stream().map(Domain::id).toList()));
        s = s.apply(plan.changes(s));

        Domain promoted = s.domain(sold.id());
        assertTrue(promoted.isTopLevel(), "目标是顶层领地，其他人的子领地成为顶层领地");
        assertEquals(town.id(), promoted.detachedFrom());
        assertEquals(1, s.domain(bobsRoom.id()).depth(), "后代的深度一起调整");
        assertNull(s.at(WORLD, 20, 20, 20), "归档的领地不再在世界中");
        assertEquals(sold.id(), s.at(WORLD, 140, 50, 140).id(), "被提升的领地仍然生效");
        assertEquals(bobsRoom.id(), s.at(WORLD, 115, 5, 115).id());

        Result<RestorePlan, List<Failure>> restored = LifecyclePlanner.restore(s, town.id(), LATER,
                DomainRules.defaults(), LimitProfile.UNLIMITED, WorldBounds.OVERWORLD);
        assertTrue(restored.isOk(), () -> "恢复失败: " + restored);
        s = s.apply(restored.value().changes(s));
        assertEquals(DomainState.ACTIVE, s.domain(town.id()).state());
        assertEquals(DomainState.ACTIVE, s.domain(farm.id()).state());
        assertEquals(town.id(), s.domain(sold.id()).parentId(), "挂回原来的父领地");
        assertNull(s.domain(sold.id()).detachedFrom());
        assertEquals(2, s.domain(bobsRoom.id()).depth());
        assertEquals(farm.id(), s.at(WORLD, 20, 20, 20).id());
    }

    @Test
    void archivingSubdomainMovesForeignChildrenToNearestActiveAncestor() {
        Domain apartment = child("apartment", town, box(60, 0, 60, 99, 100, 99));
        Domain rented = child("rented", apartment, CAROL, box(70, 0, 70, 80, 50, 80))
                .withSettings(DomainSettings.INDEPENDENT, NOW);
        DomainSnapshot s = Fixtures.snapshot(town, apartment, rented);
        DomainSnapshot archived = s.apply(LifecyclePlanner.archive(s, apartment.id(), NOW).changes(s));
        Domain moved = archived.domain(rented.id());
        assertEquals(town.id(), moved.parentId(), "挂到最近的未归档祖先，而不是成为顶层领地");
        assertEquals(1, moved.depth());
        assertEquals(apartment.id(), moved.detachedFrom());
        assertEquals(town.id(), archived.at(WORLD, 90, 50, 90).id());
    }

    @Test
    void nestedArchivesRestoreLevelByLevel() {
        Domain apartment = child("apartment", town, box(60, 0, 60, 99, 100, 99));
        Domain rented = child("rented", apartment, CAROL, box(70, 0, 70, 80, 50, 80))
                .withSettings(DomainSettings.INDEPENDENT, NOW);
        DomainSnapshot s = Fixtures.snapshot(town, apartment, rented);
        s = s.apply(LifecyclePlanner.archive(s, apartment.id(), NOW).changes(s));
        s = s.apply(LifecyclePlanner.archive(s, town.id(), NOW.plusSeconds(1)).changes(s));
        assertTrue(s.domain(rented.id()).isTopLevel());
        assertEquals(apartment.id(), s.domain(rented.id()).detachedFrom(), "保留最初的父领地");

        s = restored(s, town.id());
        assertEquals(town.id(), s.domain(rented.id()).parentId(), "原父领地还在归档，先挂到它的上级");
        assertEquals(apartment.id(), s.domain(rented.id()).detachedFrom());
        s = restored(s, apartment.id());
        assertEquals(apartment.id(), s.domain(rented.id()).parentId());
        assertNull(s.domain(rented.id()).detachedFrom());
        assertEquals(2, s.domain(rented.id()).depth());
    }

    @Test
    void reattachedDomainThatGrewIntoARestoredSiblingIsAConflict() {
        DomainSnapshot s = world();
        s = s.apply(LifecyclePlanner.archive(s, town.id(), NOW).changes(s));
        Domain grown = s.domain(sold.id()).withBounds(box(40, 0, 40, 150, 100, 150), NOW);
        s = s.apply(ChangeSet.upsert(DomainRecord.of(grown)));
        assertEquals(List.of(new Failure.Overlap(List.of(sold.id()))), LifecyclePlanner.restore(s, town.id(), LATER,
                DomainRules.defaults(), LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).error());
    }

    @Test
    void deletingKeepsForeignSubdomainsAndForgetsDeletedParents() {
        DomainSnapshot s = world();
        DomainSnapshot deleted = s.apply(LifecyclePlanner.delete(s, town.id(), NOW).changes(s));
        assertEquals(2, deleted.size());
        assertTrue(deleted.domain(sold.id()).isTopLevel());
        assertNull(deleted.domain(sold.id()).detachedFrom());
        assertEquals(1, deleted.domain(bobsRoom.id()).depth());

        s = s.apply(LifecyclePlanner.archive(s, town.id(), NOW).changes(s));
        s = s.apply(LifecyclePlanner.delete(s, town.id(), NOW).changes(s));
        assertEquals(2, s.size());
        assertNull(s.domain(sold.id()).detachedFrom(), "原父领地已永久清除");
    }

    private static DomainSnapshot restored(DomainSnapshot s, cn.chlchun.yiyundomain.api.domain.DomainId id) {
        Result<RestorePlan, List<Failure>> plan = LifecyclePlanner.restore(s, id, LATER,
                DomainRules.defaults(), LimitProfile.UNLIMITED, WorldBounds.OVERWORLD);
        assertTrue(plan.isOk(), () -> "恢复失败: " + plan);
        return s.apply(plan.value().changes(s));
    }

    @Test
    void archiveEndsLeasesInsideTheArchivedSubtree() {
        Domain flat = child("flat", town, box(60, 0, 60, 99, 100, 99)).withSettings(DomainSettings.INDEPENDENT, NOW);
        Rental lease = Rental.terms(flat.id(), Money.of("1"), Duration.ofDays(7), 1, false, null, 0, false)
                .with(Lease.starting(CAROL, RuleSet.EMPTY, NOW, NOW.plus(Duration.ofDays(7)), false));
        DomainSnapshot s = Fixtures.snapshot(DomainRecord.of(town), DomainRecord.of(flat).withRental(lease));
        assertEquals(List.of(flat.id()), LifecyclePlanner.archive(s, town.id(), NOW).endedLeases());
    }

    @Test
    void restoreFailsWhenTheSpaceWasClaimedMeanwhile() {
        DomainSnapshot s = world();
        s = s.apply(LifecyclePlanner.archive(s, town.id(), NOW).changes(s));
        Domain squatter = top("squatter", CAROL, column(0, 0, 9, 9));
        s = s.apply(ChangeSet.upsert(DomainRecord.of(squatter)));
        Result<RestorePlan, List<Failure>> result = LifecyclePlanner.restore(s, town.id(), LATER,
                DomainRules.defaults(), LimitProfile.UNLIMITED, WorldBounds.OVERWORLD);
        assertFalse(result.isOk());
        assertEquals(List.of(new Failure.Overlap(List.of(squatter.id()))), result.error(),
                "只报告真正的冲突，原来的子领地不算冲突");
    }

    @Test
    void restoreOfActiveDomainIsRejected() {
        DomainSnapshot s = world();
        Result<RestorePlan, List<Failure>> result = LifecyclePlanner.restore(s, town.id(), LATER,
                DomainRules.defaults(), LimitProfile.UNLIMITED, WorldBounds.OVERWORLD);
        assertEquals(List.of(new Failure.InvalidState(town.id(), DomainState.ACTIVE)), result.error());
    }

    private static void assertNotNullIndex(DomainSnapshot s, int x, int z) {
        assertTrue(s.at(WORLD, x, 5, z) != null);
    }
}
