/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.testing;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.model.Domain;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 随机生成合法的领地布局（顶层互不重叠、子领地在父领地内、兄弟互不重叠），供性质测试使用。
///
/// 坐标覆盖负数区域；可选生成跨越多个区域（512×512）的超大领地，用来覆盖索引的区域级覆盖层。
public final class RandomWorlds {

    public static final int MIN_Y = -64;
    public static final int MAX_Y = 319;

    private final Random random;
    private final int area;
    private final boolean huge;
    private final List<UUID> owners;

    public RandomWorlds(Random random, int area, boolean huge, List<UUID> owners) {
        this.random = random;
        this.area = area;
        this.huge = huge;
        this.owners = List.copyOf(owners);
    }

    public Random random() {
        return random;
    }

    public DomainId nextId() {
        return new DomainId(UuidV7.create(1_700_000_000_000L + random.nextInt(1_000_000), random));
    }

    /// 生成 `topLevel` 块顶层领地，以及最多 `maxDepth` 层的子领地。
    public List<Domain> generate(int topLevel, int maxDepth) {
        List<Domain> domains = new ArrayList<>();
        for (int i = 0; i < topLevel; i++) {
            Domain top = tryTopLevel(domains);
            if (top != null) {
                domains.add(top);
                addChildren(top, maxDepth, domains);
            }
        }
        return domains;
    }

    /// 尝试新增一块不与现有顶层领地重叠的顶层领地。
    public @Nullable Domain tryTopLevel(List<Domain> existing) {
        for (int attempt = 0; attempt < 30; attempt++) {
            int sizeX;
            int sizeZ;
            if (huge && random.nextInt(10) == 0) {
                sizeX = 520 + random.nextInt(1100);
                sizeZ = 520 + random.nextInt(1100);
            } else {
                sizeX = 1 + random.nextInt(random.nextBoolean() ? 40 : 200);
                sizeZ = 1 + random.nextInt(random.nextBoolean() ? 40 : 200);
            }
            int minX = -area + random.nextInt(2 * area);
            int minZ = -area + random.nextInt(2 * area);
            int minY = random.nextBoolean() ? MIN_Y : MIN_Y + random.nextInt(250);
            int maxY = random.nextBoolean() ? MAX_Y : minY + random.nextInt(MAX_Y - minY + 1);
            Cuboid bounds = new Cuboid(minX, minY, minZ, minX + sizeX - 1, maxY, minZ + sizeZ - 1);
            boolean free = existing.stream()
                    .noneMatch(d -> d.isTopLevel() && d.bounds().intersects(bounds));
            if (free) {
                UUID owner = owners.get(random.nextInt(owners.size()));
                return Domain.create(nextId(), "d" + Math.abs(random.nextLong()), owner, Fixtures.SERVER,
                        Fixtures.WORLD, bounds, null, Fixtures.NOW);
            }
        }
        return null;
    }

    /// 尝试在 `parent` 内新增一块不与兄弟重叠的子领地。
    public @Nullable Domain tryChild(Domain parent, List<Domain> existing) {
        Cuboid p = parent.bounds();
        for (int attempt = 0; attempt < 20; attempt++) {
            Cuboid bounds = randomInside(p);
            boolean free = existing.stream().noneMatch(d -> Objects.equals(d.parentId(), parent.id())
                    && d.bounds().intersects(bounds));
            if (free) {
                UUID owner = random.nextInt(4) == 0 ? owners.get(random.nextInt(owners.size())) : parent.owner();
                return Domain.create(nextId(), "d" + Math.abs(random.nextLong()), owner, Fixtures.SERVER,
                        parent.world(), bounds, parent, Fixtures.NOW);
            }
        }
        return null;
    }

    /// 在 `within` 内部随机取一个长方体。
    public Cuboid randomInside(Cuboid within) {
        int sizeX = 1 + random.nextInt(Math.max(1, within.sizeX() / (random.nextBoolean() ? 2 : 4)));
        int sizeY = 1 + random.nextInt(within.sizeY());
        int sizeZ = 1 + random.nextInt(Math.max(1, within.sizeZ() / (random.nextBoolean() ? 2 : 4)));
        int minX = within.minX() + random.nextInt(within.sizeX() - sizeX + 1);
        int minY = within.minY() + random.nextInt(within.sizeY() - sizeY + 1);
        int minZ = within.minZ() + random.nextInt(within.sizeZ() - sizeZ + 1);
        return new Cuboid(minX, minY, minZ, minX + sizeX - 1, minY + sizeY - 1, minZ + sizeZ - 1);
    }

    private void addChildren(Domain parent, int maxDepth, List<Domain> domains) {
        if (parent.depth() >= maxDepth) {
            return;
        }
        int count = random.nextInt(4);
        for (int i = 0; i < count; i++) {
            Domain child = tryChild(parent, domains);
            if (child != null) {
                domains.add(child);
                addChildren(child, maxDepth, domains);
            }
        }
    }

    /// 随机查询点：一部分在领地内部，一部分贴着边界内外，其余在整个区域内随机。
    public int[] randomPoint(List<Domain> domains) {
        int kind = random.nextInt(10);
        if (!domains.isEmpty() && kind < 5) {
            Cuboid b = domains.get(random.nextInt(domains.size())).bounds();
            return new int[]{b.minX() + random.nextInt(b.sizeX()), b.minY() + random.nextInt(b.sizeY()),
                    b.minZ() + random.nextInt(b.sizeZ())};
        }
        if (!domains.isEmpty() && kind < 8) {
            Cuboid b = domains.get(random.nextInt(domains.size())).bounds();
            int x = random.nextBoolean() ? b.minX() - 1 + random.nextInt(2) : b.maxX() + random.nextInt(2);
            int z = random.nextBoolean() ? b.minZ() - 1 + random.nextInt(2) : b.maxZ() + random.nextInt(2);
            int y = b.minY() - 1 + random.nextInt(b.sizeY() + 2);
            return new int[]{x, y, z};
        }
        return new int[]{-area - 600 + random.nextInt(2 * area + 1200), MIN_Y - 2 + random.nextInt(MAX_Y - MIN_Y + 4),
                -area - 600 + random.nextInt(2 * area + 1200)};
    }

    /// 暴力扫描：包含该点的最深一层领地。
    public static @Nullable Domain deepest(List<Domain> domains, int x, int y, int z) {
        Domain best = null;
        for (Domain domain : domains) {
            if (domain.bounds().contains(x, y, z) && (best == null || domain.depth() > best.depth())) {
                best = domain;
            }
        }
        return best;
    }

    /// 一块领地及其所有后代。
    public static List<Domain> subtree(List<Domain> domains, Domain root) {
        List<Domain> result = new ArrayList<>();
        result.add(root);
        for (int i = 0; i < result.size(); i++) {
            DomainId id = result.get(i).id();
            for (Domain domain : domains) {
                if (id.equals(domain.parentId())) {
                    result.add(domain);
                }
            }
        }
        return result;
    }
}
