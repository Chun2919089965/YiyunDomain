/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.testing;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.flag.FlagRegistry;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

/// 测试共用的常量和构造方法。
public final class Fixtures {

    public static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-00000000aaaa");
    public static final UUID WORLD_2 = UUID.fromString("00000000-0000-0000-0000-00000000bbbb");
    public static final ServerId SERVER = new ServerId("survival");
    public static final Instant NOW = Instant.parse("2026-12-21T00:00:00Z");

    public static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-000000000a11");
    public static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-000000000b0b");
    public static final UUID CAROL = UUID.fromString("00000000-0000-0000-0000-00000000ca01");
    public static final UUID DAVE = UUID.fromString("00000000-0000-0000-0000-00000000da7e");

    private static final FlagTable FLAGS = builtinFlags(Map.of());

    private Fixtures() {
    }

    /// 内置 flag 树冻结后的 flag 表。
    public static FlagTable flags() {
        return FLAGS;
    }

    public static FlagTable builtinFlags(Map<cn.chlchun.yiyundomain.api.flag.FlagKey, FlagOverride> overrides) {
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        return registry.freeze(overrides);
    }

    public static DomainId newId() {
        return new DomainId(UuidV7.next());
    }

    public static Cuboid box(int x1, int y1, int z1, int x2, int y2, int z2) {
        return Cuboid.ofCorners(x1, y1, z1, x2, y2, z2);
    }

    /// 全高度（-64..319）的长方体。
    public static Cuboid column(int x1, int z1, int x2, int z2) {
        return Cuboid.ofCorners(x1, -64, z1, x2, 319, z2);
    }

    public static Domain top(String name, UUID owner, Cuboid bounds) {
        return Domain.create(newId(), name, owner, SERVER, WORLD, bounds, null, NOW);
    }

    public static Domain child(String name, Domain parent, Cuboid bounds) {
        return child(name, parent, parent.owner(), bounds);
    }

    public static Domain child(String name, Domain parent, UUID owner, Cuboid bounds) {
        return Domain.create(newId(), name, owner, SERVER, parent.world(), bounds, parent, NOW);
    }

    public static DomainSnapshot empty() {
        return DomainSnapshot.empty(FLAGS, WorldRules.NONE);
    }

    public static DomainSnapshot snapshot(Domain... domains) {
        return empty().apply(ChangeSet.upsertAll(Arrays.stream(domains).map(DomainRecord::of).toList()));
    }

    public static DomainSnapshot snapshot(DomainRecord... records) {
        return empty().apply(ChangeSet.upsertAll(Arrays.asList(records)));
    }
}
