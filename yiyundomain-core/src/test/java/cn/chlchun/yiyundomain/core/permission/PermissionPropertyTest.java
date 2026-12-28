/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.core.testing.RandomWorlds;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

/// 性质测试：随机的领地树、继承设置、规则、身份、成员、管理者、租约、世界规则和禁用 flag 下，
/// 预编译位集的结果必须与逐层解释的结果完全一致。
class PermissionPropertyTest {

    private static final List<UUID> PLAYERS = List.of(Fixtures.ALICE, Fixtures.BOB, Fixtures.CAROL, Fixtures.DAVE,
            UUID.fromString("00000000-0000-0000-0000-0000000000e1"),
            UUID.fromString("00000000-0000-0000-0000-0000000000e2"));

    @Property(tries = 300)
    void compiledBitsMatchStepByStepEvaluation(@ForAll long seed) {
        Random random = new Random(seed);
        Map<FlagKey, FlagOverride> overrides = new HashMap<>();
        List<FlagKey> builtin = Fixtures.flags().keys();
        for (int i = random.nextInt(4); i > 0; i--) {
            FlagKey key = builtin.get(random.nextInt(builtin.size()));
            overrides.put(key, random.nextBoolean() ? FlagOverride.disabled() : FlagOverride.defaultValue(random.nextBoolean()));
        }
        FlagTable table = Fixtures.builtinFlags(overrides);
        List<FlagKey> keys = table.keys();

        RandomWorlds worlds = new RandomWorlds(random, 300, false, PLAYERS.subList(0, 4));
        List<Domain> generated = worlds.generate(1 + random.nextInt(6), 3);
        ChangeSet.Builder records = ChangeSet.builder();
        // 随机改过身份的主人；成员的身份可能已经删除。
        List<RoleId> roles = List.of(new RoleId("builder"), new RoleId("a"), new RoleId("b"), new RoleId("deleted"));
        for (UUID owner : PLAYERS) {
            if (random.nextInt(3) != 0) {
                records.roles(new RoleBook(owner, 1, null, List.of(new MemberRole(roles.get(1), "a", "x", randomRules(random, keys)),
                        new MemberRole(roles.get(2), "b", "x", randomRules(random, keys)))));
            }
        }
        for (Domain domain : generated) {
            DomainSettings settings = new DomainSettings(random.nextBoolean(), random.nextBoolean());
            Domain configured = domain.update(NOW, e -> e.settings(settings)
                    .envRules(randomRules(random, keys))
                    .guestRules(randomRules(random, keys)));
            DomainRecord record = DomainRecord.of(configured);
            for (UUID player : PLAYERS) {
                if (random.nextInt(3) != 0) {
                    continue;
                }
                RoleId role = random.nextBoolean() ? roles.get(random.nextInt(roles.size())) : null;
                record = record.withMember(new Member(configured.id(), player, role, random.nextInt(10) == 0,
                        randomRules(random, keys), NOW, null));
            }
            if (!configured.isTopLevel() && settings.isIndependent() && random.nextInt(2) == 0) {
                UUID tenant = random.nextBoolean() ? PLAYERS.get(random.nextInt(PLAYERS.size())) : null;
                record = record.withRental(Rental.terms(configured.id(), Money.of("10"), Duration.ofDays(1), 3, true,
                        null, 2, false).with(tenant == null ? null : Lease.starting(tenant, randomRules(random, keys), NOW,
                        NOW.plus(Duration.ofDays(1)), false)));
            }
            records.upsert(record);
        }
        WorldRules worldRules = new WorldRules(randomRules(random, keys), randomRules(random, keys));
        DomainSnapshot snapshot = DomainSnapshot.empty(table, worldRules).apply(records.build());

        for (int i = 0; i < 400; i++) {
            int[] p = worlds.randomPoint(generated);
            UUID player = PLAYERS.get(random.nextInt(PLAYERS.size()));
            int flag = random.nextInt(table.size());
            Decision privilege = snapshot.explainPrivilege(WORLD, p[0], p[1], p[2], player, table.key(flag));
            assertEquals(privilege.allowed(), snapshot.checkPrivilege(WORLD, p[0], p[1], p[2], player, flag),
                    () -> "权限类 " + table.key(flag) + " @ " + p[0] + "," + p[1] + "," + p[2] + " " + privilege);
            Decision environment = snapshot.explainEnvironment(WORLD, p[0], p[1], p[2], table.key(flag));
            assertEquals(environment.allowed(), snapshot.checkEnvironment(WORLD, p[0], p[1], p[2], flag),
                    () -> "环境类 " + table.key(flag) + " " + environment);
        }
    }

    private static RuleSet randomRules(Random random, List<FlagKey> keys) {
        RuleSet.Builder builder = RuleSet.builder();
        for (int i = random.nextInt(7); i > 0; i--) {
            builder.set(keys.get(random.nextInt(keys.size())), random.nextBoolean() ? TriState.ALLOW : TriState.DENY);
        }
        return builder.build();
    }
}
