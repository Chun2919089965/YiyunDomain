/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.snapshot;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.core.testing.RandomWorlds;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

/// 性质测试：一连串增量修改之后的快照，与用最终数据一次性构建的快照，查询和权限结果完全一致。
class SnapshotPropertyTest {

    private static final List<UUID> PLAYERS = List.of(Fixtures.ALICE, Fixtures.BOB, Fixtures.CAROL, Fixtures.DAVE);

    @Property(tries = 120)
    void incrementalSnapshotEqualsFullRebuild(@ForAll long seed) {
        Random random = new Random(seed);
        FlagTable table = Fixtures.flags();
        List<FlagKey> keys = table.keys();
        RandomWorlds worlds = new RandomWorlds(random, 800, true, PLAYERS);
        Map<DomainId, DomainRecord> current = new LinkedHashMap<>();
        for (Domain domain : worlds.generate(1 + random.nextInt(15), 3)) {
            current.put(domain.id(), DomainRecord.of(domain));
        }
        DomainSnapshot incremental = DomainSnapshot.empty(table, WorldRules.NONE)
                .apply(ChangeSet.upsertAll(current.values()));
        WorldRules worldRules = WorldRules.NONE;

        for (int round = 0; round < 20; round++) {
            ChangeSet.Builder batch = ChangeSet.builder();
            Set<DomainId> touched = new HashSet<>();
            for (int op = 1 + random.nextInt(3); op > 0; op--) {
                List<Domain> domains = current.values().stream().map(DomainRecord::domain).toList();
                int kind = random.nextInt(6);
                if (kind == 0 && !domains.isEmpty()) {
                    Domain victim = domains.get(random.nextInt(domains.size()));
                    List<Domain> subtree = RandomWorlds.subtree(domains, victim);
                    if (subtree.stream().anyMatch(d -> touched.contains(d.id()))) {
                        continue;
                    }
                    for (Domain removed : subtree) {
                        current.remove(removed.id());
                        batch.remove(removed.id());
                        touched.add(removed.id());
                    }
                } else if (kind == 1) {
                    Domain created = domains.isEmpty() || random.nextBoolean()
                            ? worlds.tryTopLevel(domains)
                            : worlds.tryChild(domains.get(random.nextInt(domains.size())), domains);
                    if (created != null && (created.parentId() == null || !touched.contains(created.parentId()))) {
                        DomainRecord record = DomainRecord.of(created);
                        current.put(created.id(), record);
                        batch.upsert(record);
                        touched.add(created.id());
                    }
                } else if (kind == 2 && !domains.isEmpty()) {
                    Domain leaf = domains.get(random.nextInt(domains.size()));
                    if (touched.contains(leaf.id()) || RandomWorlds.subtree(domains, leaf).size() > 1
                            || leaf.parentId() == null) {
                        continue;
                    }
                    Domain parent = Objects.requireNonNull(current.get(leaf.parentId())).domain();
                    Cuboid target = worlds.randomInside(parent.bounds());
                    boolean free = domains.stream().noneMatch(d -> d != leaf
                            && Objects.equals(d.parentId(), leaf.parentId()) && d.bounds().intersects(target));
                    if (free) {
                        DomainRecord record = current.get(leaf.id()).withDomain(leaf.withBounds(target, NOW));
                        current.put(leaf.id(), record);
                        batch.upsert(record);
                        touched.add(leaf.id());
                    }
                } else if (kind == 3 && !domains.isEmpty()) {
                    // 修改规则和继承设置
                    Domain target = domains.get(random.nextInt(domains.size()));
                    if (touched.contains(target.id())) {
                        continue;
                    }
                    DomainSettings settings = new DomainSettings(random.nextBoolean(), random.nextBoolean());
                    Domain updated = target.update(NOW, e -> e.settings(settings)
                            .guestRules(randomRules(random, keys)).envRules(randomRules(random, keys)));
                    DomainRecord record = current.get(target.id()).withDomain(updated);
                    current.put(target.id(), record);
                    batch.upsert(record);
                    touched.add(target.id());
                } else if (kind == 4 && !domains.isEmpty()) {
                    // 增删成员
                    Domain target = domains.get(random.nextInt(domains.size()));
                    if (touched.contains(target.id())) {
                        continue;
                    }
                    UUID player = PLAYERS.get(random.nextInt(PLAYERS.size()));
                    DomainRecord record = current.get(target.id());
                    record = record.members().containsKey(player) && random.nextBoolean()
                            ? record.withoutMember(player)
                            : record.withMember(new Member(target.id(), player, null, random.nextInt(6) == 0,
                                    randomRules(random, keys), NOW, null));
                    current.put(target.id(), record);
                    batch.upsert(record);
                    touched.add(target.id());
                } else if (kind == 5) {
                    worldRules = new WorldRules(randomRules(random, keys), randomRules(random, keys));
                    batch.worldRules(WORLD, worldRules);
                }
            }
            incremental = incremental.apply(batch.build());
        }

        DomainSnapshot rebuilt = DomainSnapshot.empty(table, WorldRules.NONE)
                .apply(ChangeSet.builder().worldRules(WORLD, worldRules).build())
                .apply(ChangeSet.upsertAll(current.values()));
        List<Domain> domains = current.values().stream().map(DomainRecord::domain).toList();
        assertEquals(rebuilt.size(), incremental.size());
        for (Domain domain : domains) {
            assertEquals(new HashSet<>(rebuilt.children(domain.id())), new HashSet<>(incremental.children(domain.id())));
        }
        for (int i = 0; i < 1500; i++) {
            int[] p = worlds.randomPoint(domains);
            Domain expected = rebuilt.at(WORLD, p[0], p[1], p[2]);
            Domain actual = incremental.at(WORLD, p[0], p[1], p[2]);
            assertEquals(expected == null ? null : expected.id(), actual == null ? null : actual.id());
            Domain brute = RandomWorlds.deepest(domains, p[0], p[1], p[2]);
            assertEquals(brute == null ? null : brute.id(), actual == null ? null : actual.id());
            UUID player = PLAYERS.get(random.nextInt(PLAYERS.size()));
            int flag = random.nextInt(table.size());
            assertEquals(rebuilt.checkPrivilege(WORLD, p[0], p[1], p[2], player, flag),
                    incremental.checkPrivilege(WORLD, p[0], p[1], p[2], player, flag));
            assertEquals(rebuilt.checkEnvironment(WORLD, p[0], p[1], p[2], flag),
                    incremental.checkEnvironment(WORLD, p[0], p[1], p[2], flag));
        }
    }

    private static RuleSet randomRules(Random random, List<FlagKey> keys) {
        RuleSet.Builder builder = RuleSet.builder();
        for (int i = random.nextInt(5); i > 0; i--) {
            builder.set(keys.get(random.nextInt(keys.size())), random.nextBoolean() ? TriState.ALLOW : TriState.DENY);
        }
        return builder.build();
    }
}
