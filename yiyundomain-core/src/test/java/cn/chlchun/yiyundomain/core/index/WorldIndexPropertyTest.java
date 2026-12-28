/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.index;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.core.testing.RandomWorlds;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

/// 性质测试：随机布局、随机修改后，索引查询结果必须与暴力扫描完全一致。
class WorldIndexPropertyTest {

    private static final List<java.util.UUID> OWNERS = List.of(Fixtures.ALICE, Fixtures.BOB, Fixtures.CAROL);

    @Property(tries = 150)
    void lookupMatchesBruteForce(@ForAll long seed) {
        RandomWorlds worlds = new RandomWorlds(new Random(seed), 2500, true, OWNERS);
        List<Domain> domains = worlds.generate(1 + worlds.random().nextInt(60), 3);
        Map<DomainId, Integer> slots = new HashMap<>();
        List<IndexChange> changes = new ArrayList<>();
        for (Domain domain : domains) {
            int slot = slots.size();
            slots.put(domain.id(), slot);
            changes.add(IndexChange.add(slot, domain.bounds(), domain.depth()));
        }
        WorldIndex index = WorldIndex.EMPTY.apply(changes);
        assertMatches(worlds, domains, slots, index, 3000);
    }

    @Property(tries = 100)
    void incrementalUpdatesMatchBruteForce(@ForAll long seed) {
        RandomWorlds worlds = new RandomWorlds(new Random(seed), 1500, true, OWNERS);
        Random random = worlds.random();
        List<Domain> domains = new ArrayList<>(worlds.generate(1 + random.nextInt(30), 3));
        Map<DomainId, Integer> slots = new HashMap<>();
        ArrayDeque<Integer> free = new ArrayDeque<>();
        int[] next = {0};
        List<IndexChange> initial = new ArrayList<>();
        for (Domain domain : domains) {
            slots.put(domain.id(), next[0]);
            initial.add(IndexChange.add(next[0]++, domain.bounds(), domain.depth()));
        }
        WorldIndex index = WorldIndex.EMPTY.apply(initial);

        for (int round = 0; round < 25; round++) {
            List<IndexChange> batch = new ArrayList<>();
            // 同一批里每块领地最多改一次（快照也是这样保证的）；释放的 slot 可以在同一批里复用。
            Set<DomainId> touched = new HashSet<>();
            int operations = 1 + random.nextInt(4);
            for (int op = 0; op < operations; op++) {
                int kind = random.nextInt(3);
                if (kind == 0 && !domains.isEmpty()) {
                    // 删除一块领地及其所有后代
                    Domain victim = domains.get(random.nextInt(domains.size()));
                    List<Domain> subtree = RandomWorlds.subtree(domains, victim);
                    if (subtree.stream().anyMatch(d -> touched.contains(d.id()))) {
                        continue;
                    }
                    for (Domain removed : subtree) {
                        int slot = Objects.requireNonNull(slots.remove(removed.id()));
                        batch.add(IndexChange.remove(slot, removed.bounds()));
                        free.push(slot);
                        domains.remove(removed);
                        touched.add(removed.id());
                    }
                } else if (kind == 1) {
                    // 新增顶层领地或子领地
                    Domain created = domains.isEmpty() || random.nextBoolean()
                            ? worlds.tryTopLevel(domains)
                            : worlds.tryChild(domains.get(random.nextInt(domains.size())), domains);
                    if (created != null) {
                        int slot = free.isEmpty() ? next[0]++ : free.pop();
                        slots.put(created.id(), slot);
                        domains.add(created);
                        touched.add(created.id());
                        batch.add(IndexChange.add(slot, created.bounds(), created.depth()));
                    }
                } else if (!domains.isEmpty()) {
                    // 移动一块没有子领地的领地（在父领地内、不与兄弟重叠）
                    Domain leaf = domains.get(random.nextInt(domains.size()));
                    if (RandomWorlds.subtree(domains, leaf).size() > 1 || touched.contains(leaf.id())) {
                        continue;
                    }
                    Cuboid target = leaf.isTopLevel()
                            ? moveTopLevel(random, leaf.bounds())
                            : worlds.randomInside(Objects.requireNonNull(parentOf(domains, leaf)).bounds());
                    boolean free2 = domains.stream().noneMatch(d -> d != leaf
                            && Objects.equals(d.parentId(), leaf.parentId()) && d.bounds().intersects(target));
                    if (free2) {
                        Domain moved = leaf.withBounds(target, Fixtures.NOW);
                        domains.set(domains.indexOf(leaf), moved);
                        touched.add(leaf.id());
                        batch.add(IndexChange.move(slots.get(leaf.id()), leaf.bounds(), target, leaf.depth()));
                    }
                }
            }
            index = index.apply(batch);
            assertMatches(worlds, domains, slots, index, 300);
        }
    }

    private static Cuboid moveTopLevel(Random random, Cuboid bounds) {
        int dx = random.nextInt(1200) - 600;
        int dz = random.nextInt(1200) - 600;
        return new Cuboid(bounds.minX() + dx, bounds.minY(), bounds.minZ() + dz,
                bounds.maxX() + dx, bounds.maxY(), bounds.maxZ() + dz);
    }

    private static Domain parentOf(List<Domain> domains, Domain child) {
        return domains.stream().filter(d -> d.id().equals(child.parentId())).findFirst().orElse(null);
    }

    private static void assertMatches(RandomWorlds worlds, List<Domain> domains, Map<DomainId, Integer> slots,
                                      WorldIndex index, int queries) {
        for (int i = 0; i < queries; i++) {
            int[] p = worlds.randomPoint(domains);
            Domain expected = RandomWorlds.deepest(domains, p[0], p[1], p[2]);
            int expectedSlot = expected == null ? -1 : slots.get(expected.id());
            assertEquals(expectedSlot, index.lookup(p[0], p[1], p[2]),
                    () -> "查询点 " + p[0] + "," + p[1] + "," + p[2]);
            boolean wilderness = domains.stream().noneMatch(d -> d.bounds().minChunkX() <= p[0] >> 4
                    && d.bounds().maxChunkX() >= p[0] >> 4
                    && d.bounds().minChunkZ() <= p[2] >> 4 && d.bounds().maxChunkZ() >= p[2] >> 4);
            assertEquals(wilderness, index.isWilderness(p[0] >> 4, p[2] >> 4));
        }
        // 范围查询也与暴力扫描一致
        for (int i = 0; i < 20; i++) {
            int[] a = worlds.randomPoint(domains);
            int[] b = worlds.randomPoint(domains);
            Cuboid box = Cuboid.ofCorners(a[0], a[1], a[2], b[0], b[1], b[2]);
            TreeSet<Integer> expected = new TreeSet<>();
            int enclosing = -1;
            int depth = -1;
            for (Domain domain : domains) {
                if (domain.bounds().intersects(box)) {
                    expected.add(slots.get(domain.id()));
                }
                if (domain.depth() > depth && domain.bounds().encloses(box) && !domain.bounds().equals(box)) {
                    enclosing = slots.get(domain.id());
                    depth = domain.depth();
                }
            }
            assertEquals(enclosing, index.strictlyEnclosing(box));
            assertArrayEquals(expected.stream().mapToInt(Integer::intValue).toArray(), index.query(box));
        }
    }
}
