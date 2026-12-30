/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.result.Failure.LimitExceeded.Limit;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/// 逐项验证领地的几何约束、配额和保护区限制。
class DomainRulesTest {

    private static final WorldBounds WORLD_BOUNDS = WorldBounds.OVERWORLD;
    private final DomainRules rules = DomainRules.defaults();

    private static LimitProfile limits() {
        return new LimitProfile(new LimitProfile.Range(4, 256), new LimitProfile.Range(4, 384),
                new LimitProfile.Range(4, 256), -64, 319, 2, 3, 3, Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false,
                40_000, 10, 30, 5);
    }

    private List<Failure> create(DomainSnapshot s, String name, java.util.UUID owner, Cuboid bounds, Domain parent) {
        return rules.checkCreate(s, new CreateProposal(name, owner, WORLD, bounds, parent == null ? null : parent.id()),
                limits(), WORLD_BOUNDS);
    }

    @Test
    void unlimitedDoesNotRemoveChunkOrNestingSafety() {
        var safety = new DomainRules(NamePolicy.DEFAULT, ProtectedAreas.NONE, List.of(), 1, 2, _ -> true);
        assertTrue(safety.safe(column(0, 0, 15, 15), 2));
        assertTrue(!safety.safe(column(0, 0, 15, 15), 3));
        var request = new CreateProposal("home", ALICE, WORLD, column(-1, 0, 0, 15), null);
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection")),
                safety.checkCreate(Fixtures.empty(), request, LimitProfile.UNLIMITED, WORLD_BOUNDS));
    }

    @Test
    void regionBudgetsCountFragmentsEvenInTheSameChunk() {
        Domain town = top("town", ALICE, column(0, 0, 15, 15));
        var snapshot = Fixtures.snapshot(town);
        var split = town.shape().split(1, Axis.X, 7);
        var tight = new DomainRules(NamePolicy.DEFAULT, ProtectedAreas.NONE, List.of(), 1, 2, ignored -> true);
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection")),
                tight.checkResize(snapshot, town.id(), split, LimitProfile.UNLIMITED, WORLD_BOUNDS));
        var quota = new DomainRules(NamePolicy.DEFAULT, ProtectedAreas.NONE, List.of(), 64, 2, ignored -> true,
                new RegionPolicy(8, 4, 1, RegionPolicy.Connectivity.UNRESTRICTED, 0));
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.region_limit")),
                quota.checkResize(snapshot, town.id(), split, LimitProfile.UNLIMITED, WORLD_BOUNDS));
    }

    @Test
    void defaultConnectivityAllowsSixteenBlockGapsPerLink() {
        Domain town = top("town", ALICE, column(0, 0, 15, 15));
        var snapshot = Fixtures.snapshot(town);
        var nearby = town.shape().add("", column(32, 0, 47, 15));
        var distant = town.shape().add("", column(33, 0, 48, 15));
        assertEquals(List.of(), rules.checkResize(snapshot, town.id(), nearby, LimitProfile.UNLIMITED, WORLD_BOUNDS));
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure.disconnected")),
                rules.checkResize(snapshot, town.id(), distant, LimitProfile.UNLIMITED, WORLD_BOUNDS));
        var chain = nearby.add("", column(64, 0, 79, 15));
        var proposal = new CreateProposal("town", ALICE, WORLD, chain, null);
        assertEquals(List.of(), rules.checkCreate(Fixtures.empty(), proposal, LimitProfile.UNLIMITED, WORLD_BOUNDS));
    }

    @Test
    void explicitConnectivityModesControlWhichGapsAreAllowed() {
        var shape = top("town", ALICE, column(0, 0, 15, 15)).shape();
        var detached = shape.add("", column(18, 0, 20, 2));
        var strict = new RegionPolicy(8, 4, 64, RegionPolicy.Connectivity.CONNECTED, 16);
        assertTrue(strict.allows(shape.add("", column(16, 0, 20, 2))));
        assertFalse(strict.allows(detached));
        assertTrue(new RegionPolicy(8, 4, 64, RegionPolicy.Connectivity.NEARBY, 2).allows(detached));
        assertFalse(new RegionPolicy(8, 4, 64, RegionPolicy.Connectivity.NEARBY, 1).allows(detached));
        var unrestricted = new RegionPolicy(8, 4, 64, RegionPolicy.Connectivity.UNRESTRICTED, 0);
        assertTrue(unrestricted.allows(shape.add("", column(100, 0, 115, 15))));
    }

    @Test
    void validCreationPasses() {
        assertEquals(List.of(), create(Fixtures.empty(), "home", ALICE, column(0, 0, 63, 63), null));
    }

    @Test
    void i1NameMustBeValidAndUniqueIgnoringCase() {
        DomainSnapshot s = Fixtures.snapshot(top("Home", ALICE, column(0, 0, 63, 63)));
        assertInstanceOf(Failure.NameInvalid.class, create(s, "has space", ALICE, column(500, 500, 563, 563), null).getFirst());
        assertInstanceOf(Failure.NameInvalid.class, create(s, "a".repeat(33), ALICE, column(500, 500, 563, 563), null).getFirst());
        assertInstanceOf(Failure.NameTaken.class, create(s, "HOME", BOB, column(500, 500, 563, 563), null).getFirst());
        assertEquals(List.of(), create(s, "主城-2", BOB, column(500, 500, 563, 563), null), "允许中文");
    }

    @Test
    void i2AndI3SizeAndHeight() {
        List<Failure> failures = create(Fixtures.empty(), "big", ALICE, box(0, -100, 0, 300, 400, 2), null);
        assertTrue(failures.contains(new Failure.SizeOutOfRange(Axis.X, 301, 4, 256)));
        assertTrue(failures.contains(new Failure.SizeOutOfRange(Axis.Z, 3, 4, 256)));
        assertTrue(failures.stream().anyMatch(f -> f instanceof Failure.HeightOutOfRange));
    }

    @Test
    void i4I5I7SubdomainsStayInsideDoNotOverlapAndRespectDepth() {
        Domain town = top("town", ALICE, column(0, 0, 199, 199));
        Domain farm = child("farm", town, box(10, 0, 10, 50, 100, 50));
        Domain shed = child("shed", farm, box(12, 0, 12, 20, 10, 20));
        DomainSnapshot s = Fixtures.snapshot(town, farm, shed);

        assertInstanceOf(Failure.OutsideParent.class, create(s, "out", ALICE, box(190, 0, 190, 210, 10, 210), town).getFirst());
        assertEquals(List.of(new Failure.Overlap(List.of(farm.id()))), create(s, "lap", ALICE, box(40, 0, 40, 60, 10, 60), town));
        assertEquals(List.of(), create(s, "inside-farm", ALICE, box(30, 0, 30, 40, 10, 40), farm), "与 shed 不重叠");
        assertTrue(create(s, "deep", ALICE, box(13, 0, 13, 16, 5, 16), shed).contains(new Failure.DepthExceeded(3, 2)));
    }

    @Test
    void i6TopLevelDistanceIgnoresSameOwner() {
        Domain alice = top("alice", ALICE, column(0, 0, 63, 63));
        DomainSnapshot s = Fixtures.snapshot(alice);
        assertEquals(List.of(new Failure.TooClose(List.of(alice.id()), 10)),
                create(s, "bob", BOB, column(70, 0, 100, 63), null), "间隔 6 格 < 10");
        assertEquals(List.of(), create(s, "bob2", BOB, column(74, 0, 100, 63), null), "间隔 10 格");
        assertEquals(List.of(), create(s, "alice2", ALICE, column(64, 0, 100, 63), null), "同一主人可以贴边");
    }

    @Test
    void i8ShrinkingCannotOrphanChildren() {
        Domain town = top("town", ALICE, column(0, 0, 199, 199));
        Domain farm = child("farm", town, box(10, 0, 10, 50, 100, 50));
        DomainSnapshot s = Fixtures.snapshot(town, farm);
        assertEquals(List.of(new Failure.WouldOrphanChildren(List.of(farm.id()))),
                rules.checkResize(s, town.id(), column(20, 20, 199, 199), limits(), WORLD_BOUNDS));
        assertEquals(List.of(), rules.checkResize(s, town.id(), column(10, 10, 150, 150), limits(), WORLD_BOUNDS));
    }

    @Test
    void i9CountBudgetAndSubdomainLimits() {
        DomainSnapshot s = Fixtures.snapshot(
                top("a", ALICE, column(0, 0, 99, 99)),
                top("b", ALICE, column(1000, 0, 1099, 99)),
                top("c", ALICE, column(2000, 0, 2099, 99)));
        assertTrue(create(s, "d", ALICE, column(3000, 0, 3009, 9), null)
                .contains(new Failure.LimitExceeded(Limit.DOMAIN_COUNT, 3, 3)));

        DomainSnapshot big = Fixtures.snapshot(top("a", ALICE, column(0, 0, 199, 199)));
        assertTrue(create(big, "b", ALICE, column(1000, 0, 1000 + 99, 99), null)
                .contains(new Failure.LimitExceeded(Limit.AREA_BUDGET, 40_000, 40_000)));

        Domain town = top("town", ALICE, column(0, 0, 199, 199));
        DomainSnapshot subs = Fixtures.snapshot(town,
                child("s1", town, box(0, 0, 0, 9, 9, 9)),
                child("s2", town, box(20, 0, 20, 29, 9, 29)),
                child("s3", town, box(40, 0, 40, 49, 9, 49)));
        assertTrue(create(subs, "s4", ALICE, box(60, 0, 60, 69, 9, 69), town)
                .contains(new Failure.LimitExceeded(Limit.SUBDOMAINS_PER_DOMAIN, 3, 3)));
    }

    @Test
    void i10ProtectedAreasAndAddonConstraints() {
        DomainRules custom = new DomainRules(NamePolicy.DEFAULT,
                (world, bounds) -> bounds.contains(0, 64, 0) ? "spawn" : null,
                List.of((before, proposed) -> proposed.sizeX() == 13
                        ? Optional.of(new Failure.ConstraintViolated("myaddon", "myaddon.unlucky"))
                        : Optional.empty()));
        List<Failure> failures = custom.checkCreate(Fixtures.empty(),
                new CreateProposal("x", ALICE, WORLD, column(-6, -6, 6, 6), null), limits(), WORLD_BOUNDS);
        assertTrue(failures.contains(new Failure.ProtectedArea("spawn")));
        assertTrue(failures.contains(new Failure.ConstraintViolated("myaddon", "myaddon.unlucky")));
    }

    @Test
    void frozenAndLeasedDomainsCannotBeResized() {
        Domain town = top("town", ALICE, column(0, 0, 199, 199));
        Domain flat = child("flat", town, box(10, 0, 10, 30, 100, 30)).withSettings(DomainSettings.INDEPENDENT, NOW);
        Rental lease = Rental.terms(flat.id(), Money.of("1"), Duration.ofDays(1), 1, false, null, 0, false)
                .with(Lease.starting(BOB, RuleSet.EMPTY, NOW, NOW.plus(Duration.ofDays(1)), false));
        Domain frozenTown = town.update(NOW, e -> e.state(DomainState.FROZEN, Set.of(FreezeReason.UPKEEP), null));
        DomainSnapshot s = Fixtures.snapshot(DomainRecord.of(frozenTown), DomainRecord.of(flat).withRental(lease));
        assertTrue(rules.checkResize(s, town.id(), column(0, 0, 210, 210), limits(), WORLD_BOUNDS)
                .contains(new Failure.InvalidState(town.id(), DomainState.FROZEN)));
        assertTrue(rules.checkResize(s, flat.id(), box(10, 0, 10, 31, 100, 31), limits(), WORLD_BOUNDS)
                .contains(new Failure.Leased(flat.id())));
        assertTrue(create(s, "sub", ALICE, box(100, 0, 100, 110, 10, 110), frozenTown)
                .contains(new Failure.InvalidState(town.id(), DomainState.FROZEN)));
    }

    /// 已经超出限制的领地可以一步步缩小，不必一次缩到限制以内；但不能更超出。
    @Test
    void domainsOverTheirLimitsCanShrinkStepByStep() {
        Domain town = top("town", ALICE, box(0, -64, 0, 299, 319, 299));
        DomainSnapshot s = Fixtures.snapshot(town, top("near", BOB, column(303, 0, 320, 20)));
        LimitProfile tight = new LimitProfile(new LimitProfile.Range(5, 100), new LimitProfile.Range(4, 100),
                new LimitProfile.Range(5, 100), 0, 200, 3, 8, 10, Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false, 1000, 10, 2, 1);
        assertEquals(List.of(), rules.checkResize(s, town.id(), box(0, -64, 0, 298, 319, 299), tight, WORLD_BOUNDS));
        assertEquals(List.of(), rules.checkResize(s, town.id(), box(0, -50, 0, 299, 300, 299), tight, WORLD_BOUNDS));
        assertEquals(List.of(), rules.checkResize(s, town.id(), box(0, 0, 0, 99, 99, 99), tight, WORLD_BOUNDS));
        List<Failure> wider = rules.checkResize(s, town.id(), box(0, -64, 0, 300, 319, 299), tight, WORLD_BOUNDS);
        assertTrue(wider.stream().anyMatch(Failure.SizeOutOfRange.class::isInstance));
        assertTrue(wider.stream().anyMatch(Failure.LimitExceeded.class::isInstance));
        assertTrue(wider.stream().anyMatch(Failure.TooClose.class::isInstance));
        assertInstanceOf(Failure.SizeOutOfRange.class,
                rules.checkResize(s, town.id(), box(0, 0, 0, 3, 99, 99), tight, WORLD_BOUNDS).getFirst());
    }

    @Test
    void transferChecksNewOwnerQuota() {
        DomainSnapshot s = Fixtures.snapshot(
                top("a", BOB, column(0, 0, 99, 99)),
                top("b", BOB, column(1000, 0, 1099, 99)),
                top("c", BOB, column(2000, 0, 2099, 99)));
        Domain gift = top("gift", ALICE, column(5000, 0, 5009, 9));
        DomainSnapshot withGift = s.apply(cn.chlchun.yiyundomain.core.snapshot.ChangeSet.upsert(DomainRecord.of(gift)));
        assertTrue(rules.checkTransfer(withGift, gift.id(), BOB, limits())
                .contains(new Failure.LimitExceeded(Limit.DOMAIN_COUNT, 3, 3)));
        assertEquals(List.of(), rules.checkRename(withGift, gift.id(), "present"));
    }

    /// 单独给一个世界设的数量只数这个世界里的，总数上限仍然有效。
    @Test
    void aWorldCanHaveItsOwnDomainLimit() {
        LimitProfile nether = new LimitProfile(LimitProfile.Range.ANY, LimitProfile.Range.ANY, LimitProfile.Range.ANY,
                -64, 319, 3, 9, 4, 2, LimitProfile.CountScope.SERVER, false, Long.MAX_VALUE, 0, 9, 9);
        Domain first = top("a", ALICE, column(0, 0, 9, 9));
        Domain second = top("b", ALICE, column(100, 0, 109, 9));
        Domain here = Domain.create(Fixtures.newId(), "c", ALICE, Fixtures.SERVER, Fixtures.WORLD_2, column(0, 0, 9, 9), null, NOW);
        CreateProposal next = new CreateProposal("new", ALICE, Fixtures.WORLD_2, column(500, 0, 509, 9), null);

        DomainSnapshot one = Fixtures.snapshot(first, second, here);
        assertEquals(List.of(), rules.checkCreate(one, next, nether, WORLD_BOUNDS), "别的世界里的不占这个世界的名额");
        assertEquals(new DomainRules.Slots(1, 2), DomainRules.slots(one, ALICE, Fixtures.WORLD_2, nether));

        Domain another = Domain.create(Fixtures.newId(), "d", ALICE, Fixtures.SERVER, Fixtures.WORLD_2, column(200, 0, 209, 9), null, NOW);
        assertEquals(List.of(new Failure.LimitExceeded(Limit.DOMAINS_IN_WORLD, 2, 2)), rules.checkCreate(Fixtures.snapshot(first, here, another),
                next, nether, WORLD_BOUNDS));

        DomainSnapshot full = Fixtures.snapshot(first, second, top("e", ALICE, column(300, 0, 309, 9)), here);
        assertEquals(List.of(new Failure.LimitExceeded(Limit.DOMAIN_COUNT, 4, 4)), rules.checkCreate(full, next, nether, WORLD_BOUNDS));
        assertEquals(new DomainRules.Slots(4, 4), DomainRules.slots(full, ALICE, Fixtures.WORLD_2, nether));
    }

    @Test
    void usageRespectsScopeAndCountsAreaOnlyForTopLevelDomains() {
        Domain home = top("home", ALICE, column(0, 0, 9, 9));
        Domain room = child("room", home, box(1, 0, 1, 2, 1, 2));
        Domain another = Domain.create(Fixtures.newId(), "another", ALICE, Fixtures.SERVER, Fixtures.WORLD_2,
                column(0, 0, 19, 9), null, NOW);
        Domain remote = Domain.create(Fixtures.newId(), "remote", ALICE, new ServerId("remote"), WORLD,
                column(0, 0, 29, 9), null, NOW);
        Domain archived = top("archive", ALICE, column(100, 0, 109, 9))
                .update(NOW, editor -> editor.state(DomainState.ARCHIVED, Set.of(), NOW));
        DomainSnapshot snapshot = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE, Fixtures.SERVER)
                .apply(ChangeSet.upsertAll(List.of(home, room, another, remote, archived).stream().map(DomainRecord::of).toList()));
        assertEquals(3, DomainRules.regionCount(snapshot, ALICE));
        for (LimitProfile.CountScope scope : LimitProfile.CountScope.values()) {
            for (boolean includeChildren : List.of(false, true)) {
                LimitProfile profile = new LimitProfile(LimitProfile.Range.ANY, LimitProfile.Range.ANY, LimitProfile.Range.ANY,
                        -64, 319, 3, 5, 6, 3, scope, includeChildren, 1000, 0, 9, 9);
                int childCount = includeChildren ? 1 : 0;
                long count = switch (scope) {
                    case NETWORK -> 3;
                    case SERVER -> 2;
                    case WORLD -> 1;
                };
                long area = scope == LimitProfile.CountScope.NETWORK ? 600 : 300;
                long here = scope == LimitProfile.CountScope.NETWORK ? 2 : 1;
                assertEquals(new DomainRules.Usage(count + childCount, here + childCount, area, 4),
                        DomainRules.usage(snapshot, ALICE, WORLD, profile));
                assertEquals(area, DomainRules.usedArea(snapshot, ALICE, profile));
            }
        }
    }

    @Test
    void transferCountsSubdomainsAndRejectsLeasedOnes() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain flat = child("flat", town, box(10, 0, 10, 30, 100, 30)).withSettings(
                cn.chlchun.yiyundomain.core.model.DomainSettings.INDEPENDENT, cn.chlchun.yiyundomain.core.testing.Fixtures.NOW);

        var lease = Rental.terms(flat.id(), Money.of("1"), Duration.ofDays(1), 1, false, null, 0, false)
                .with(Lease.starting(Fixtures.CAROL, RuleSet.EMPTY, NOW, NOW.plus(Duration.ofDays(1)), false));
        DomainSnapshot s = Fixtures.snapshot(DomainRecord.of(town), DomainRecord.of(flat).withRental(lease));
        LimitProfile one = new LimitProfile(LimitProfile.Range.ANY, LimitProfile.Range.ANY, LimitProfile.Range.ANY,
                -64, 319, 3, 9, 1, Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, true, Long.MAX_VALUE, 0, 9, 9);
        assertEquals(List.of(new Failure.Leased(flat.id())),
                rules.checkTransfer(s, flat.id(), BOB, LimitProfile.UNLIMITED));
        assertEquals(List.of(new Failure.LimitExceeded(Limit.DOMAIN_COUNT, 0, 1)),
                rules.checkTransfer(s, town.id(), BOB, one), "同主人的子领地一起转让，计入数量");
        assertEquals(List.of(), rules.checkTransfer(s, town.id(), BOB, LimitProfile.UNLIMITED));
    }
}
