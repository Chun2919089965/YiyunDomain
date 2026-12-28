/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

/// 性质测试：随机提出创建和扩缩请求，只应用校验通过的；之后用暴力检查确认所有不变量仍然成立。
/// 同时检查"重叠"失败确实对应真实的重叠（拒绝理由可靠）。
class DomainRulesPropertyTest {

    private static final List<UUID> OWNERS = List.of(Fixtures.ALICE, Fixtures.BOB, Fixtures.CAROL);
    private static final WorldBounds WORLD_BOUNDS = WorldBounds.OVERWORLD;
    private static final LimitProfile LIMITS = new LimitProfile(new LimitProfile.Range(1, 300),
            new LimitProfile.Range(1, 384), new LimitProfile.Range(1, 300), -64, 319, 3, 6, 25,
            Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false, 400_000, 8, 100, 10);

    @Property(tries = 120)
    void acceptedOperationsPreserveAllInvariants(@ForAll long seed) {
        Random random = new Random(seed);
        DomainRules rules = DomainRules.defaults();
        DomainSnapshot snapshot = Fixtures.empty();
        for (int step = 0; step < 120; step++) {
            List<Domain> domains = snapshot.records().stream().map(DomainRecord::domain).toList();
            if (domains.isEmpty() || random.nextInt(3) > 0) {
                Domain parent = domains.isEmpty() || random.nextBoolean() ? null : domains.get(random.nextInt(domains.size()));
                Cuboid bounds = parent == null ? randomBox(random) : randomNear(random, parent.bounds());
                UUID owner = parent == null ? OWNERS.get(random.nextInt(OWNERS.size())) : parent.owner();
                CreateProposal proposal = new CreateProposal("d" + step, owner, WORLD, bounds,
                        parent == null ? null : parent.id());
                List<Failure> failures = rules.checkCreate(snapshot, proposal, LIMITS, WORLD_BOUNDS);
                checkOverlapClaims(snapshot, failures, bounds, proposal.parent(), null);
                if (failures.isEmpty()) {
                    Domain created = Domain.create(Fixtures.newId(), proposal.name(), owner, Fixtures.SERVER, WORLD,
                            bounds, parent, NOW);
                    snapshot = snapshot.apply(ChangeSet.upsert(DomainRecord.of(created)));
                }
            } else {
                Domain target = domains.get(random.nextInt(domains.size()));
                Cuboid bounds = randomNear(random, target.bounds().expand(20, 10));
                List<Failure> failures = rules.checkResize(snapshot, target.id(), bounds, LIMITS, WORLD_BOUNDS);
                checkOverlapClaims(snapshot, failures, bounds, target.parentId(), target.id());
                if (failures.isEmpty()) {
                    DomainRecord record = Objects.requireNonNull(snapshot.record(target.id()));
                    snapshot = snapshot.apply(ChangeSet.upsert(record.withDomain(target.withBounds(bounds, NOW))));
                }
            }
            assertInvariants(snapshot);
        }
    }

    private static void checkOverlapClaims(DomainSnapshot snapshot, List<Failure> failures, Cuboid bounds,
                                           DomainId parent, DomainId self) {
        for (Failure failure : failures) {
            if (failure instanceof Failure.Overlap(List<DomainId> conflicts)) {
                for (DomainId conflict : conflicts) {
                    Domain other = Objects.requireNonNull(snapshot.domain(conflict));
                    assertTrue(other.bounds().intersects(bounds));
                    assertTrue(Objects.equals(other.parentId(), parent) && !other.id().equals(self));
                }
            }
        }
    }

    private static void assertInvariants(DomainSnapshot snapshot) {
        List<Domain> domains = snapshot.records().stream().map(DomainRecord::domain).toList();
        for (Domain a : domains) {
            if (a.parentId() != null) {
                Domain parent = Objects.requireNonNull(snapshot.domain(a.parentId()));
                assertTrue(parent.bounds().encloses(a.bounds()), "子领地在父领地内");
                assertTrue(a.depth() <= LIMITS.maxDepth(), "深度");
            }
            assertTrue(a.bounds().minY() >= WORLD_BOUNDS.minY() && a.bounds().maxY() <= WORLD_BOUNDS.maxY(), "高度在世界范围内");
            for (Domain b : domains) {
                if (a == b) {
                    continue;
                }
                if (Objects.equals(a.parentId(), b.parentId())) {
                    assertFalse(a.bounds().intersects(b.bounds()), "兄弟不重叠");
                }
                if (a.isTopLevel() && b.isTopLevel() && !a.owner().equals(b.owner())) {
                    assertTrue(a.bounds().horizontalGap(b.bounds()) >= LIMITS.minTopLevelDistance(), "间距");
                }
            }
        }
        for (UUID owner : OWNERS) {
            long count = domains.stream().filter(d -> d.owner().equals(owner) && d.isTopLevel()).count();
            long area = domains.stream().filter(d -> d.owner().equals(owner) && d.isTopLevel())
                    .mapToLong(d -> d.bounds().area()).sum();
            assertTrue(count <= LIMITS.maxDomains() && area <= LIMITS.areaBudget(), "数量与面积");
        }
    }

    private static Cuboid randomBox(Random random) {
        int x = random.nextInt(1200) - 600;
        int z = random.nextInt(1200) - 600;
        int y = -64 + random.nextInt(200);
        return new Cuboid(x, y, z, x + random.nextInt(120), Math.min(319, y + random.nextInt(260)), z + random.nextInt(120));
    }

    private static Cuboid randomNear(Random random, Cuboid around) {
        int x1 = around.minX() + random.nextInt(around.sizeX() + 10) - 5;
        int z1 = around.minZ() + random.nextInt(around.sizeZ() + 10) - 5;
        int y1 = Math.max(-64, around.minY() + random.nextInt(around.sizeY() + 4) - 2);
        int x2 = x1 + random.nextInt(Math.max(1, around.sizeX()));
        int z2 = z1 + random.nextInt(Math.max(1, around.sizeZ()));
        int y2 = Math.min(319, y1 + random.nextInt(Math.max(1, around.sizeY())));
        return Cuboid.ofCorners(x1, y1, z1, x2, Math.max(y1, y2), z2);
    }
}
