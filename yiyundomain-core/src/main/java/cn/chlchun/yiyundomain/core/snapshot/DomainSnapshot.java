/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.snapshot;

import cn.chlchun.yiyundomain.api.DomainPermissions.PvpDenial;
import cn.chlchun.yiyundomain.api.flag.PvpMode;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.flag.Bits;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.index.IndexChange;
import cn.chlchun.yiyundomain.core.index.IndexStats;
import cn.chlchun.yiyundomain.core.index.WorldIndex;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainNames;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.AccessCompiler;
import cn.chlchun.yiyundomain.core.permission.CompiledAccess;
import cn.chlchun.yiyundomain.core.permission.Decision;
import cn.chlchun.yiyundomain.core.permission.DomainGraph;
import cn.chlchun.yiyundomain.core.permission.PermissionEvaluator;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/// 领地数据的不可变快照：领地表、各世界的空间索引、预编译的权限。
///
/// 读：任何线程都可以无锁读取；保护检查 [#checkPrivilege] / [#checkEnvironment] 零分配。
/// 写：写线程调用 [#apply] 生成新快照，再通过一次 volatile 写发布；旧快照保持不变。
///
/// 快照只检查结构一致性（父领地存在、深度一致、归档领地下没有未归档的子领地、名称唯一）；
/// 重叠、尺寸、限额等业务不变量由 `DomainRules` 在提交前校验。
///
/// 群组服中快照包含全网的领地，但**只有本服的领地进入空间索引**：其他服的领地在这里没有对应的方块，
/// 而且从同一份存档复制出来的世界 UUID 相同，混在一起会互相误伤。
public final class DomainSnapshot implements DomainGraph {

    private final long version;
    private final Object revision = new Object();

    public Object revision() {
        return revision;
    }
    /// 本服；为空表示没有开启群组服，全部领地都算本服的。
    private final @Nullable ServerId server;
    private final FlagTable flags;
    private final PermissionEvaluator evaluator;
    private final WorldRules defaultWorldRules;
    private final long[] defaultWilderness;
    private final Map<UUID, WorldRules> worldRules;
    private final Map<UUID, WorldState> worlds;
    private final CowMap<DomainId, Entry> entries;
    private final CowMap<String, DomainId> names;
    private final CowMap<UUID, List<DomainId>> owned;
    private final CowMap<UUID, List<DomainId>> tenancies;
    private final CowMap<DomainId, DomainRecord> listings;
    /// 改过身份的玩家。
    private final CowMap<UUID, RoleBook> roles;
    /// 没有改过的玩家使用的身份，分类已经展开。
    private final List<MemberRole> stockRoles;
    private final @Nullable Entry[] slots;
    private final int slotCount;
    private final int localCount;
    private final Population population;
    private final int[] freeSlots;

    private record Population(int local, int network, int frozen, CowMap<UUID, Integer> joined) {
    }

    /// 快照中的一项。`slot` 为 -1 表示不在空间索引中（已归档，或者属于其他服务器）；只有在索引中的项有 `access`。
    record Entry(DomainRecord record, int slot, List<DomainId> children, @Nullable CompiledAccess access) {

        Domain domain() {
            return record.domain();
        }

        Entry withChildren(List<DomainId> children) {
            return new Entry(record, slot, children, access);
        }

        Entry withAccess(@Nullable CompiledAccess access) {
            return new Entry(record, slot, children, access);
        }
    }

    public record Market(int count) {
        private static final Market EMPTY = new Market(0);
    }

    record WorldState(WorldIndex index, long[] wilderness, Market market) {
    }

    private DomainSnapshot(long version, @Nullable ServerId server, FlagTable flags, WorldRules defaultWorldRules, long[] defaultWilderness,
                           Map<UUID, WorldRules> worldRules, Map<UUID, WorldState> worlds,
                           CowMap<DomainId, Entry> entries, CowMap<String, DomainId> names,
                           CowMap<UUID, List<DomainId>> owned, CowMap<UUID, List<DomainId>> tenancies, CowMap<UUID, RoleBook> roles,
                           @Nullable Entry[] slots, int slotCount,
                           int[] freeSlots, List<MemberRole> stockRoles, int localCount, CowMap<DomainId, DomainRecord> listings,
                           Population population) {
        this.version = version;
        this.server = server;
        this.flags = flags;
        this.evaluator = new PermissionEvaluator(flags);
        this.defaultWorldRules = defaultWorldRules;
        this.defaultWilderness = defaultWilderness;
        this.worldRules = worldRules;
        this.worlds = worlds;
        this.entries = entries;
        this.names = names;
        this.owned = owned;
        this.tenancies = tenancies;
        this.roles = roles;
        this.stockRoles = stockRoles;
        this.localCount = localCount;
        this.population = population;
        this.listings = listings;
        this.slots = slots;
        this.slotCount = slotCount;
        this.freeSlots = freeSlots;
    }

    /// 空快照。
    ///
    /// @param defaultWorldRules 没有单独配置的世界使用的世界规则
    public static DomainSnapshot empty(FlagTable flags, WorldRules defaultWorldRules) {
        return empty(flags, defaultWorldRules, null);
    }

    /// 群组服中一台服务器的空快照。
    ///
    /// @param server 本服；只有它的领地进入空间索引
    public static DomainSnapshot empty(FlagTable flags, WorldRules defaultWorldRules, @Nullable ServerId server) {
        long[] wilderness = new AccessCompiler(flags).wilderness(defaultWorldRules);
        return new DomainSnapshot(0, server, flags, defaultWorldRules, wilderness, Map.of(), Map.of(), CowMap.empty(),
                CowMap.empty(), CowMap.empty(), CowMap.empty(), CowMap.empty(), new Entry[16], 0, new int[0], stock(flags), 0, CowMap.empty(),
                new Population(0, 0, 0, CowMap.empty()));
    }

    private static List<MemberRole> stock(FlagTable flags) {
        return Presets.STOCK.stream().map(role -> role.withRules(flags.expand(role.rules()))).toList();
    }

    // ———————————————————————— 热路径 ————————————————————————

    /// 权限类 flag 的判定（不含管理员绕过，绕过由平台层在调用前判断）。零分配。
    public boolean checkPrivilege(UUID world, int x, int y, int z, UUID player, int flagId) {
        WorldState state = worlds.get(world);
        if (state == null) {
            return Bits.test(defaultWilderness, flagId);
        }
        int slot = state.index.lookup(x, y, z);
        if (slot < 0) {
            return Bits.test(state.wilderness, flagId);
        }
        return slotAccess(slot).privilege(player, flagId);
    }

    public PvpDenial pvpAt(UUID world, int east, int height, int south, UUID attacker, UUID victim, PvpMode mode, int flag) {
        WorldState state = worlds.get(world);
        int slot = state == null ? -1 : state.index.lookup(east, height, south);
        if (slot < 0) {
            return Bits.test(state == null ? defaultWilderness : state.wilderness, flag) ? PvpDenial.NONE : PvpDenial.ZONE;
        }
        CompiledAccess access = slotAccess(slot);
        if (mode == PvpMode.ZONE) {
            return access.guest(flag) ? PvpDenial.NONE : PvpDenial.ZONE;
        }
        if (!access.privilege(attacker, flag)) {
            return PvpDenial.ATTACKER;
        }
        return mode == PvpMode.MUTUAL && !access.privilege(victim, flag) ? PvpDenial.VICTIM : PvpDenial.NONE;
    }

    /// 环境类 flag 的判定。零分配。
    public boolean checkEnvironment(UUID world, int x, int y, int z, int flagId) {
        WorldState state = worlds.get(world);
        if (state == null) {
            return Bits.test(defaultWilderness, flagId);
        }
        int slot = state.index.lookup(x, y, z);
        if (slot < 0) {
            return Bits.test(state.wilderness, flagId);
        }
        return slotAccess(slot).environment(flagId);
    }

    private CompiledAccess slotAccess(int slot) {
        Entry entry = slots[slot];
        // 索引与表来自同一个快照，命中的 slot 一定有已编译的权限。
        return Objects.requireNonNull(Objects.requireNonNull(entry).access);
    }

    // ———————————————————————— 归属服 ————————————————————————

    /// 领地是否属于本服。
    public boolean isLocal(Domain domain) {
        return server == null || server.equals(domain.server());
    }

    /// 本服的全部领地（包括归档的）。定时处理只看这些：每块领地只由它的归属服写入。
    public List<DomainRecord> localRecords() {
        if (server == null) {
            return records();
        }
        if (localCount == 0) {
            return List.of();
        }
        List<DomainRecord> result = new ArrayList<>(localCount);
        entries.forEachValue(entry -> {
            if (isLocal(entry.domain())) {
                result.add(entry.record);
            }
        });
        return Collections.unmodifiableList(result);
    }

    /// 从另一台服务器的角度看同一份数据：索引里换成那台服的领地。
    ///
    /// 离线代管时用它检查重叠和间距。需要重建索引，只在这种少见的操作中使用。
    public DomainSnapshot viewFrom(ServerId other) {
        if (other.equals(server) || server == null) {
            return this;
        }
        DomainSnapshot view = empty(flags, defaultWorldRules, other).apply(contents());
        return new DomainSnapshot(version, other, view.flags, defaultWorldRules, defaultWilderness, Map.of(), view.worlds,
                view.entries, view.names, view.owned, view.tenancies, view.roles, view.slots, view.slotCount, view.freeSlots, stockRoles, view.localCount,
                listings, view.population);
    }

    // ———————————————————————— 查询 ————————————————————————

    /// 从哪台服务器的角度建立索引；没有加入群组服时为空。
    public @Nullable ServerId server() {
        return server;
    }

    public long version() {
        return version;
    }

    public FlagTable flags() {
        return flags;
    }

    /// 领地总数（包括归档的）。
    public int size() {
        return entries.size();
    }

    public int localInWorldCount() {
        return population.local();
    }

    public int networkInWorldCount() {
        return population.network();
    }

    public int frozenCount() { return population.frozen(); }

    public int joinedCount(UUID player) {
        return Objects.requireNonNullElse(population.joined().get(player), 0);
    }

    public Optional<Domain> find(DomainId id) {
        return Optional.ofNullable(domain(id));
    }

    @Nullable Entry indexed(DomainId id) { return entries.get(id); }

    public @Nullable DomainRecord record(DomainId id) {
        Entry entry = entries.get(id);
        return entry == null ? null : entry.record;
    }

    /// 按名称查找（不区分大小写，包括归档的领地）。
    public Optional<Domain> byName(String name) {
        DomainId id = names.get(DomainNames.normalize(name));
        return id == null ? Optional.empty() : find(id);
    }

    public List<Domain> children(DomainId id) {
        Entry entry = entries.get(id);
        if (entry == null) {
            return List.of();
        }
        List<Domain> result = new ArrayList<>(entry.children.size());
        for (DomainId child : entry.children) {
            result.add(Objects.requireNonNull(entries.get(child)).domain());
        }
        return result;
    }

    public List<DomainRecord> records() {
        List<DomainRecord> result = new ArrayList<>(entries.size());
        forEachRecord(result::add);
        return result;
    }

    public void forEachRecord(Consumer<DomainRecord> action) {
        entries.forEachValue(entry -> action.accept(entry.record));
    }

    public List<DomainRecord> listedRecords() {
        return listings.size() == 0 ? List.of() : listings.values();
    }

    public List<DomainRecord> rentedBy(UUID tenant) {
        var ids = tenancies.get(tenant);
        return ids == null ? List.of() : ids.stream().map(id -> Objects.requireNonNull(record(id))).toList();
    }

    public List<DomainRecord> activeOwnedRecords(UUID owner) {
        List<DomainId> ids = ownedIds(owner);
        List<DomainRecord> active = new ArrayList<>(ids.size());
        for (DomainId id : ids) {
            DomainRecord record = Objects.requireNonNull(entries.get(id)).record;
            if (record.domain().state().isInWorld()) {
                active.add(record);
            }
        }
        return active;
    }

    public Set<DomainId> differences(Map<DomainId, Long> versions) {
        Set<DomainId> different = new HashSet<>();
        versions.forEach((id, version) -> {
            Domain domain = domain(id);
            if (domain == null || domain.version() != version) {
                different.add(id);
            }
        });
        if (versions.size() != size() || !different.isEmpty()) {
            entries.forEachValue(entry -> {
                DomainId id = entry.domain().id();
                if (!versions.containsKey(id)) {
                    different.add(id);
                }
            });
        }
        return different;
    }

    public List<DomainId> ownedIds(UUID owner) {
        return Objects.requireNonNullElse(owned.get(owner), List.of());
    }

    /// 某个玩家拥有的全部领地（包括归档的）。走主人索引，不扫描全表。
    public List<Domain> ownedBy(UUID owner) {
        List<DomainId> ids = owned.get(owner);
        if (ids == null) {
            return List.of();
        }
        List<Domain> result = new ArrayList<>(ids.size());
        for (DomainId id : ids) {
            result.add(Objects.requireNonNull(entries.get(id)).domain());
        }
        return result;
    }

    /// 从 `root` 出发，只经过与 `root` 同主人、且满足条件的子领地，得到的子树（包括 `root`，父领地在前）。
    /// 冻结、归档、转让、删除的作用范围都由它决定。
    public List<Domain> sameOwnerSubtree(Domain root, Predicate<Domain> filter) {
        List<Domain> result = new ArrayList<>();
        ArrayDeque<Domain> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            Domain current = stack.pop();
            result.add(current);
            for (Domain child : children(current.id())) {
                if (child.owner().equals(root.owner()) && filter.test(child)) {
                    stack.push(child);
                }
            }
        }
        return result;
    }

    /// 一名玩家的全部身份；没有改过时是自带的那些。
    public RoleBook roles(UUID owner) {
        RoleBook book = roles.get(owner);
        return book == null ? new RoleBook(owner, 0, null, stockRoles) : book;
    }

    /// 自带的身份，分类已经展开。
    public List<MemberRole> stockRoles() {
        return stockRoles;
    }

    /// 改过身份的玩家的全部身份。
    @Override public @Nullable RoleBook book(UUID owner) { return roles.get(owner); }

    public List<RoleBook> roleBooks() {
        return roles.values();
    }

    /// 全部领地和身份。
    public ChangeSet contents() {
        ChangeSet.Builder all = ChangeSet.builder();
        records().forEach(all::upsert);
        roleBooks().forEach(all::roles);
        return all.build();
    }

    public WorldIndex index(UUID world) {
        WorldState state = worlds.get(world);
        return state == null ? WorldIndex.EMPTY : state.index;
    }

    public Market market(UUID world) {
        WorldState state = worlds.get(world);
        return state == null ? Market.EMPTY : state.market;
    }

    public List<DomainRecord> offers(UUID world, Cuboid box, UUID viewer, int limit) {
        return offers(world, box, viewer, limit, null);
    }

    public List<DomainRecord> offers(UUID world, Cuboid box, UUID viewer, int limit, java.time.@Nullable Instant now) {
        WorldState state = worlds.get(world);
        if (limit <= 0 || state == null || state.market.count == 0) {
            return List.of();
        }
        List<DomainRecord> result = null;
        for (int slot : state.index.query(box)) {
            DomainRecord record = Objects.requireNonNull(slots[slot]).record;
            if (now == null ? record.offeredTo(viewer) : record.offeredTo(viewer, now)) {
                if (result == null) {
                    result = new ArrayList<>(Math.min(limit, state.market.count));
                }
                result.add(record);
                if (result.size() == limit) {
                    break;
                }
            }
        }
        return result == null ? List.of() : result;
    }

    public IndexStats indexStats(UUID world) {
        return index(world).stats();
    }

    public WorldRules worldRules(UUID world) {
        return worldRules.getOrDefault(world, defaultWorldRules);
    }

    /// 包含该点的最深一层领地；荒野返回 `null`。
    public @Nullable Domain at(UUID world, int x, int y, int z) {
        int slot = index(world).lookup(x, y, z);
        return slot < 0 ? null : Objects.requireNonNull(slots[slot]).domain();
    }

    public static final class Cursor {
        private @Nullable Object snapshotRevision;
        private @Nullable UUID lastWorld;
        private @Nullable Object revision;
        private int lastX, lastY, lastZ;
        private @Nullable Cuboid hit;
        private int slot = -1;
        private boolean wilderness;

        public @Nullable Domain at(DomainSnapshot snapshot, UUID world, int east, int height, int south) {
            boolean same = snapshotRevision == snapshot.revision && world.equals(lastWorld);
            WorldIndex index = same ? null : snapshot.index(world);
            if (same || revision == index.revision()) {
                snapshotRevision = snapshot.revision;
                lastWorld = world;
                if (slot >= 0) {
                    Entry entry = Objects.requireNonNull(snapshot.slots[slot]);
                    if (east == lastX && height == lastY && south == lastZ
                            || entry.children.isEmpty() && hit != null && (entry.domain().isFlat()
                            ? hit.containsXZ(east, south) : hit.contains(east, height, south))) {
                        return entry.domain();
                    }
                } else if (wilderness && east >> 4 == lastX >> 4 && south >> 4 == lastZ >> 4
                        || east == lastX && height == lastY && south == lastZ) {
                    return null;
                }
            }
            if (index == null) {
                index = snapshot.index(world);
            }
            lastWorld = world;
            snapshotRevision = snapshot.revision;
            revision = index.revision();
            lastX = east;
            lastY = height;
            lastZ = south;
            slot = index.lookup(east, height, south);
            hit = null;
            if (slot >= 0) {
                DomainShape shape = Objects.requireNonNull(snapshot.slots[slot]).domain().shape();
                var parts = shape.regions();
                for (int indexPart = 0; indexPart < parts.size(); indexPart++) {
                    Cuboid bounds = parts.get(indexPart).bounds();
                    if (shape.flat() ? bounds.containsXZ(east, south) : bounds.contains(east, height, south)) { hit = bounds; break; }
                }
            }
            wilderness = slot < 0 && index.isWilderness(east >> 4, south >> 4);
            return slot < 0 ? null : Objects.requireNonNull(snapshot.slots[slot]).domain();
        }

        public boolean staysInside(DomainSnapshot snapshot, Domain target, UUID fromWorld, int east, int height, int south) {
            if (snapshotRevision != snapshot.revision || slot < 0 || !fromWorld.equals(lastWorld)) {
                return false;
            }
            Entry entry = Objects.requireNonNull(snapshot.slots[slot]);
            return entry.domain() == target && entry.children.isEmpty() && hit != null
                    && (target.isFlat() ? hit.containsXZ(east, south) : hit.contains(east, height, south));
        }
    }

    public boolean sameAccess(DomainId domain, DomainSnapshot other) {
        Entry current = entries.get(domain);
        Entry previous = other.entries.get(domain);
        return current != null && previous != null && current.access == previous.access;
    }

    public boolean privilegeAt(UUID world, @Nullable Domain target, UUID player, int flag) {
        if (target == null) {
            WorldState state = worlds.get(world);
            return Bits.test(state == null ? defaultWilderness : state.wilderness, flag);
        }
        return slotAccess(Objects.requireNonNull(entries.get(target.id())).slot).privilege(player, flag);
    }

    public boolean allowsEntry(Domain target, UUID fromWorld, int east, int height, int south, UUID player, int flag) {
        Entry entry = Objects.requireNonNull(entries.get(target.id()));
        if (target.world().equals(fromWorld) && target.shape().contains(east, height, south)
                && (entry.children.isEmpty() || index(fromWorld).lookup(east, height, south) == entry.slot)) {
            return true;
        }
        return slotAccess(entry.slot).privilege(player, flag);
    }

    public final class Crossing {
        private final WorldIndex index;
        private final long[] wilderness;
        private final boolean restricted;
        private final int originX, originY, originZ;
        private int source = -2;
        private int target = -1;
        private int chunkX = Integer.MIN_VALUE, chunkZ;
        private boolean empty;

        public Crossing(UUID world, int originX, int originY, int originZ) {
            WorldState state = worlds.get(world);
            index = state == null ? WorldIndex.EMPTY : state.index;
            wilderness = state == null ? defaultWilderness : state.wilderness;
            restricted = worldRules(world).restrictsWilderness();
            this.originX = originX;
            this.originY = originY;
            this.originZ = originZ;
        }

        void locate(int east, int height, int south) {
            if (chunkX != east >> 4 || chunkZ != south >> 4) {
                chunkX = east >> 4;
                chunkZ = south >> 4;
                empty = index.isWilderness(chunkX, chunkZ);
            }
            target = empty ? -1 : index.lookup(east, height, south);
        }

        public boolean select(int east, int height, int south) {
            locate(east, height, south);
            if (empty) { return restricted; }
            if (source == -2) {
                source = index.lookup(originX, originY, originZ);
            }
            if (target < 0 || source < 0) {
                return target != source || restricted;
            }
            if (source == target) {
                return false;
            }
            DomainId origin = Objects.requireNonNull(slots[source]).domain().id();
            Domain level = Objects.requireNonNull(slots[target]).domain();
            while (level != null && level.parentId() != null) {
                level = trustedParent(level);
                if (level != null && origin.equals(level.id())) {
                    return false;
                }
            }
            return true;
        }

        public boolean environment(int flag) {
            return target < 0 ? Bits.test(wilderness, flag) : slotAccess(target).environment(flag);
        }

        public boolean privilege(UUID player, int flag) {
            return target < 0 ? Bits.test(wilderness, flag) : slotAccess(target).privilege(player, flag);
        }
    }

    private @Nullable Domain trustedParent(Domain child) {
        if (child.parentId() == null || isLeased(child.id())) {
            return null;
        }
        Domain parent = domain(child.parentId());
        return parent != null && parent.owner().equals(child.owner()) ? parent : null;
    }

    public @Nullable Domain protectionRoot(@Nullable Domain domain) {
        while (domain != null) {
            Domain parent = trustedParent(domain);
            if (parent == null) {
                break;
            }
            domain = parent;
        }
        return domain;
    }

    public @Nullable Domain strictlyEnclosing(UUID world, Cuboid box) {
        Domain candidate = at(world, box.minX(), box.minY(), box.minZ());
        while (candidate != null) {
            if (candidate.shape().covers(box) && (candidate.isFlat() || candidate.shape().volume() > box.volume())) { return candidate; }
            candidate = candidate.parentId() == null ? null : domain(candidate.parentId());
        }
        return null;
    }

    public @Nullable Domain strictlyEnclosing(UUID world, DomainShape shape) {
        Cuboid first = shape.regions().getFirst().bounds();
        if (!shape.flat() && shape.regions().size() == 1) { return strictlyEnclosing(world, first); }
        Domain candidate = at(world, first.minX(), first.minY(), first.minZ());
        while (candidate != null) {
            if (candidate.shape().strictlyCovers(shape)) { return candidate; }
            candidate = candidate.parentId() == null ? null : domain(candidate.parentId());
        }
        return null;
    }

    public static Cuboid indexBounds(DomainShape shape, Cuboid bounds) {
        return shape.flat() ? bounds.withHeight(Integer.MIN_VALUE, Integer.MAX_VALUE) : bounds;
    }

    public List<Domain> intersecting(UUID world, DomainShape shape) {
        if (shape.regions().size() == 1) { return intersecting(world, indexBounds(shape, shape.envelope())); }
        Map<DomainId, Domain> found = new LinkedHashMap<>();
        for (var part : shape.regions()) {
            for (Domain domain : intersecting(world, indexBounds(shape, part.bounds()))) { found.put(domain.id(), domain); }
        }
        return List.copyOf(found.values());
    }

    /// 与范围相交的所有（在世界中的）领地。
    public List<Domain> intersecting(UUID world, Cuboid box) {
        int[] found = index(world).query(box);
        List<Domain> result = new ArrayList<>(found.length);
        for (int slot : found) {
            result.add(Objects.requireNonNull(slots[slot]).domain());
        }
        return result;
    }

    /// 解释权限类 flag 的判定结果和原因。
    public Decision explainPrivilege(UUID world, int x, int y, int z, UUID player, FlagKey flag) {
        return evaluator.privilege(this, at(world, x, y, z), worldRules(world), player, flag);
    }

    /// 玩家在这块领地里的权限（不看具体位置），用于信息页。
    public Decision explainPrivilege(Domain domain, UUID player, FlagKey flag) {
        return evaluator.privilege(this, domain, worldRules(domain.world()), player, flag);
    }

    /// 解释环境类 flag 的判定结果和原因。
    public Decision explainEnvironment(UUID world, int x, int y, int z, FlagKey flag) {
        return evaluator.environment(this, at(world, x, y, z), worldRules(world), flag);
    }

    /// 这块领地的环境设置的结果（不看具体位置），用于设置页。
    public Decision explainEnvironment(Domain domain, FlagKey flag) {
        return evaluator.environment(this, domain, worldRules(domain.world()), flag);
    }

    // ———————————————————————— DomainGraph ————————————————————————

    @Override
    public @Nullable Domain domain(DomainId id) {
        Entry entry = entries.get(id);
        return entry == null ? null : entry.domain();
    }

    @Override
    public Collection<Member> members(DomainId domain) {
        Entry entry = entries.get(domain);
        return entry == null ? List.of() : entry.record.residents();
    }

    @Override
    public @Nullable Member member(DomainId domain, UUID player) {
        Entry entry = entries.get(domain);
        return entry == null ? null : entry.record.resident(player);
    }

    @Override
    public @Nullable MemberRole role(Member member) {
        Domain domain = member.role() == null ? null : domain(member.domain());
        return domain == null ? null : resolveRole(roles.get(domain.owner()), member.role());
    }

    private @Nullable MemberRole resolveRole(@Nullable RoleBook book, RoleId id) {
        if (book != null) {
            return book.find(id);
        }
        for (MemberRole role : stockRoles) {
            if (role.id().equals(id)) {
                return role;
            }
        }
        return null;
    }

    @Override
    public boolean isLeased(DomainId domain) {
        Entry entry = entries.get(domain);
        return entry != null && entry.record.isLeased();
    }

    // ———————————————————————— 写 ————————————————————————

    /// 应用一批修改，返回新快照；本快照不变。
    ///
    /// 只重新索引位置或深度变化的领地，只重新编译受影响的领地及其子孙（继承会向下传递）。
    ///
    /// @throws IllegalStateException 修改会破坏结构一致性，例如父领地不存在、名称重复、
    ///                               删除领地时没有处理其子领地
    public DomainSnapshot apply(ChangeSet changes) {
        if (changes.isEmpty()) {
            return this;
        }
        return new Mutation(this).apply(changes, false);
    }

    /// 更换 flag 表和世界规则（配置热重载），重新编译全部领地。
    ///
    /// @param flags 必须来自同一次注册（编号一致），见 [FlagTable#withOverrides]
    public DomainSnapshot reconfigure(FlagTable flags, WorldRules defaultWorldRules, Map<UUID, WorldRules> worldRules) {
        return reconfigure(flags, defaultWorldRules, worldRules, stockRoles);
    }

    public DomainSnapshot reconfigure(FlagTable flags, WorldRules defaultWorldRules, Map<UUID, WorldRules> worldRules, List<MemberRole> initialRoles) {
        if (!flags.keys().equals(this.flags.keys())) {
            throw new IllegalArgumentException("flag 编号与当前快照不一致");
        }
        long[] wilderness = new AccessCompiler(flags).wilderness(defaultWorldRules);
        DomainSnapshot base = new DomainSnapshot(version, server, flags, defaultWorldRules, wilderness, Map.copyOf(worldRules),
                worlds, entries, names, owned, tenancies, roles, slots, slotCount, freeSlots, List.copyOf(initialRoles), localCount, listings, population);
        return new Mutation(base).apply(ChangeSet.builder().build(), true);
    }

    /// 一次 [#apply] 的可变工作区。
    private static final class Mutation implements DomainGraph {

        private record ParentChange(DomainId id, @Nullable DomainId oldParent, @Nullable DomainId newParent,
                                    boolean created) {
        }

        private final DomainSnapshot base;
        private final CowMap.Editor<DomainId, Entry> entries;
        private final CowMap.Editor<String, DomainId> names;
        private final CowMap.Editor<UUID, List<DomainId>> owned;
        private final CowMap.Editor<UUID, List<DomainId>> tenancies;
        private final CowMap.Editor<DomainId, DomainRecord> listings;
        private final CowMap.Editor<UUID, RoleBook> roles;
        private final Map<UUID, WorldRules> worldRules;
        private final Map<UUID, List<IndexChange>> indexChanges = new HashMap<>();
        private final Map<UUID, Integer> offerChanges = new HashMap<>();
        private int localCount;
        private int localInWorld;
        private int networkInWorld;
        private int frozen;
        private final CowMap.Editor<UUID, Integer> joined;
        private @Nullable Entry[] slots;
        private int slotCount;
        private final ArrayDeque<Integer> free = new ArrayDeque<>();

        Mutation(DomainSnapshot base) {
            this.base = base;
            this.entries = base.entries.edit();
            this.names = base.names.edit();
            this.owned = base.owned.edit();
            this.tenancies = base.tenancies.edit();
            this.listings = base.listings.edit();
            this.roles = base.roles.edit();
            this.worldRules = new HashMap<>(base.worldRules);
            this.slots = base.slots.clone();
            this.slotCount = base.slotCount;
            this.localCount = base.localCount;
            this.localInWorld = base.population.local();
            this.networkInWorld = base.population.network();
            this.frozen = base.population.frozen();
            this.joined = base.population.joined().edit();
            for (int slot : base.freeSlots) {
                free.push(slot);
            }
        }

        DomainSnapshot apply(ChangeSet changes, boolean recompileAll) {
            List<Entry> removed = new ArrayList<>();
            for (DomainId id : changes.removals()) {
                Entry old = entries.remove(id);
                if (old == null) {
                    throw new IllegalStateException("要删除的领地不存在: " + id);
                }
                removed.add(old);
                count(old.record, -1);
                Domain domain = old.domain();
                names.remove(DomainNames.normalize(domain.name()), id);
                unindexOwner(domain.owner(), id);
                if (old.slot >= 0) {
                    unindex(domain, old.slot);
                    releaseSlot(old.slot);
                }
            }

            Set<DomainId> changed = new LinkedHashSet<>();
            List<ParentChange> parentChanges = new ArrayList<>();
            for (DomainRecord record : changes.upserts()) {
                Domain domain = record.domain();
                Entry old = entries.get(domain.id());
                Domain previous = old == null ? null : old.domain();
                if (old != null) {
                    count(old.record, -1);
                }
                count(record, 1);
                if (previous != null && !previous.name().equals(domain.name())) {
                    names.remove(DomainNames.normalize(previous.name()), domain.id());
                }
                if (previous == null || !previous.owner().equals(domain.owner())) {
                    if (previous != null) {
                        unindexOwner(previous.owner(), domain.id());
                    }
                    indexOwner(domain.owner(), domain.id());
                }
                int slot = old == null ? -1 : old.slot;
                boolean indexed = domain.state().isInWorld() && base.isLocal(domain);
                if (slot >= 0 && previous != null && (!indexed || !previous.world().equals(domain.world()))) {
                    unindex(previous, slot);
                    releaseSlot(slot);
                    slot = -1;
                }
                if (slot < 0 && indexed) {
                    slot = allocateSlot();
                    index(domain, slot);
                } else if (slot >= 0 && previous != null) {
                    if (previous.depth() != domain.depth()) {
                        unindex(previous, slot);
                        index(domain, slot);
                    } else if (!previous.shape().equals(domain.shape())) {
                        updateGeometry(previous, domain, slot);
                    }
                }
                put(new Entry(record, slot, old == null ? List.of() : old.children, null));
                parentChanges.add(new ParentChange(domain.id(), previous == null ? null : previous.parentId(),
                        domain.parentId(), previous == null));
                changed.add(domain.id());
            }
            // 所有旧名称都移除之后再登记新名称，这样同一批里两块领地互换名称也可以。
            for (DomainRecord record : changes.upserts()) {
                Domain domain = record.domain();
                DomainId holder = names.putIfAbsent(DomainNames.normalize(domain.name()), domain.id());
                if (holder != null && !holder.equals(domain.id())) {
                    throw new IllegalStateException("领地名称已被占用: " + domain.name());
                }
            }

            for (Entry old : removed) {
                unlink(old.domain().parentId(), old.domain().id());
            }
            for (ParentChange change : parentChanges) {
                if (!change.created && Objects.equals(change.oldParent, change.newParent)) {
                    continue;
                }
                if (!change.created) {
                    unlink(change.oldParent, change.id);
                }
                link(change.newParent, change.id);
            }

            for (Entry old : removed) {
                for (DomainId child : old.children) {
                    Entry entry = entries.get(child);
                    if (entry != null && old.domain().id().equals(entry.domain().parentId())) {
                        throw new IllegalStateException("删除领地 " + old.domain().id() + " 时必须同时处理其子领地 " + child);
                    }
                }
            }
            for (DomainId id : changed) {
                Entry entry = Objects.requireNonNull(entries.get(id));
                checkStructure(entry);
                for (DomainId child : entry.children) {
                    checkStructure(Objects.requireNonNull(entries.get(child)));
                }
            }

            worldRules.putAll(changes.worldRules());
            Set<DomainId> recompile = new HashSet<>();
            ArrayDeque<DomainId> queue = new ArrayDeque<>(changed);
            changes.roles().forEach((owner, book) -> {
                roles.put(owner, book);
                // 继承它们成员的子领地在下面一起处理。
                queue.addAll(Objects.requireNonNullElse(owned.get(owner), List.of()));
            });
            if (recompileAll) {
                entries.forEachValue(entry -> queue.add(entry.domain().id()));
            } else if (!changes.worldRules().isEmpty()) {
                // 世界规则变化时，这个世界里的所有领地都要重新编译（很少发生）。
                entries.forEachValue(entry -> {
                    if (changes.worldRules().containsKey(entry.domain().world())) {
                        queue.add(entry.domain().id());
                    }
                });
            }
            while (!queue.isEmpty()) {
                DomainId id = queue.poll();
                if (recompile.add(id)) {
                    queue.addAll(Objects.requireNonNull(entries.get(id)).children);
                }
            }
            AccessCompiler compiler = new AccessCompiler(base.flags);
            for (DomainId id : recompile) {
                Entry entry = Objects.requireNonNull(entries.get(id));
                CompiledAccess access = entry.slot >= 0
                        ? compiler.compile(entry.domain(), this, worldRules(entry.domain().world()))
                        : null;
                put(entry.withAccess(access));
            }

            Map<UUID, WorldState> worlds = new HashMap<>(base.worlds);
            Set<UUID> touched = new HashSet<>(indexChanges.keySet());
            touched.addAll(offerChanges.keySet());
            touched.addAll(changes.worldRules().keySet());
            if (recompileAll) {
                touched.addAll(worldRules.keySet());
                touched.addAll(base.worlds.keySet());
            }
            for (UUID world : touched) {
                WorldState old = worlds.get(world);
                WorldIndex index = (old == null ? WorldIndex.EMPTY : old.index)
                        .apply(indexChanges.getOrDefault(world, List.of()));
                long[] wilderness = old != null && !recompileAll && !changes.worldRules().containsKey(world)
                        ? old.wilderness
                        : compiler.wilderness(worldRules(world));
                Market market = old == null ? Market.EMPTY : old.market;
                if (recompileAll || offerChanges.containsKey(world)) {
                    market = new Market(market.count + offerChanges.getOrDefault(world, 0));
                }
                worlds.put(world, new WorldState(index, wilderness, market));
            }

            int[] freeSlots = free.isEmpty() && base.freeSlots.length == 0 ? base.freeSlots : free.stream().mapToInt(Integer::intValue).toArray();
            return new DomainSnapshot(base.version + 1, base.server, base.flags, base.defaultWorldRules, base.defaultWilderness,
                    worldRules, worlds, entries.build(), names.build(), owned.build(), tenancies.build(), roles.build(), slots, slotCount, freeSlots,
                    base.stockRoles, localCount, listings.build(), new Population(localInWorld, networkInWorld, frozen, joined.build()));
        }

        private void count(DomainRecord record, int delta) {
            if (record.domain().state() == DomainState.FROZEN) { frozen += delta; }
            if (record.domain().state().isInWorld()) {
                networkInWorld += delta;
                if (base.isLocal(record.domain())) { localInWorld += delta; }
                var lease = record.rental() == null ? null : record.rental().lease();
                if (lease == null) {
                    record.members().keySet().forEach(player -> countJoined(player, delta));
                } else {
                    countJoined(lease.tenant(), delta);
                    lease.guests().forEach(player -> countJoined(player, delta));
                }
            }
            if (record.rental() != null && record.isLeased()) {
                UUID tenant = Objects.requireNonNull(record.rental().tenant());
                List<DomainId> old = tenancies.get(tenant);
                var ids = new ArrayList<DomainId>(old == null ? List.of() : old);
                if (delta > 0) { ids.add(record.domain().id()); } else { ids.remove(record.domain().id()); }
                if (ids.isEmpty()) { tenancies.remove(tenant); } else { tenancies.put(tenant, List.copyOf(ids)); }
            }
            if (record.offered()) {
                if (delta < 0) {
                    listings.remove(record.domain().id());
                } else {
                    listings.put(record.domain().id(), record);
                }
            }
            if (base.isLocal(record.domain())) {
                localCount += delta;
                if (record.offered()) {
                    offerChanges.merge(record.domain().world(), delta, Integer::sum);
                }
            }
        }

        private void countJoined(UUID player, int delta) {
            int count = Objects.requireNonNullElse(joined.get(player), 0) + delta;
            if (count == 0) { joined.remove(player); } else { joined.put(player, count); }
        }

        private void indexOwner(UUID owner, DomainId id) {
            List<DomainId> ids = owned.get(owner);
            List<DomainId> updated = new ArrayList<>(ids == null ? List.of() : ids);
            updated.add(id);
            owned.put(owner, List.copyOf(updated));
        }

        private void unindexOwner(UUID owner, DomainId id) {
            List<DomainId> ids = owned.get(owner);
            if (ids == null || !ids.contains(id)) {
                return;
            }
            List<DomainId> updated = new ArrayList<>(ids);
            updated.remove(id);
            if (updated.isEmpty()) {
                owned.remove(owner);
            } else {
                owned.put(owner, List.copyOf(updated));
            }
        }

        private WorldRules worldRules(UUID world) {
            return worldRules.getOrDefault(world, base.defaultWorldRules);
        }

        private void unindex(Domain domain, int slot) {
            for (var part : domain.shape().regions()) {
                indexChanges(domain.world()).add(IndexChange.remove(slot, indexBounds(domain.shape(), part.bounds())));
            }
        }

        private void index(Domain domain, int slot) {
            for (var part : domain.shape().regions()) {
                indexChanges(domain.world()).add(IndexChange.add(slot, indexBounds(domain.shape(), part.bounds()), domain.depth()));
            }
        }

        private void updateGeometry(Domain previous, Domain current, int slot) {
            var removed = new HashSet<Cuboid>();
            for (var region : previous.shape().regions()) { removed.add(indexBounds(previous.shape(), region.bounds())); }
            var added = new ArrayList<Cuboid>();
            for (var region : current.shape().regions()) {
                Cuboid bounds = indexBounds(current.shape(), region.bounds());
                if (!removed.remove(bounds)) { added.add(bounds); }
            }
            for (Cuboid bounds : removed) { indexChanges(current.world()).add(IndexChange.remove(slot, bounds)); }
            for (Cuboid bounds : added) { indexChanges(current.world()).add(IndexChange.add(slot, bounds, current.depth())); }
        }

        private List<IndexChange> indexChanges(UUID world) {
            return indexChanges.computeIfAbsent(world, _ -> new ArrayList<>());
        }

        private void put(Entry entry) {
            entries.put(entry.domain().id(), entry);
            if (entry.slot >= 0) {
                slots[entry.slot] = entry;
            }
        }

        private int allocateSlot() {
            if (!free.isEmpty()) {
                return free.pop();
            }
            if (slotCount == slots.length) {
                slots = Arrays.copyOf(slots, slots.length * 2);
            }
            return slotCount++;
        }

        private void releaseSlot(int slot) {
            slots[slot] = null;
            free.push(slot);
        }

        private void unlink(@Nullable DomainId parent, DomainId child) {
            if (parent == null) {
                return;
            }
            Entry entry = entries.get(parent);
            if (entry == null || !entry.children.contains(child)) {
                return;
            }
            List<DomainId> children = new ArrayList<>(entry.children);
            children.remove(child);
            put(entry.withChildren(List.copyOf(children)));
        }

        private void link(@Nullable DomainId parent, DomainId child) {
            if (parent == null) {
                return;
            }
            Entry entry = entries.get(parent);
            if (entry == null) {
                throw new IllegalStateException("领地 " + child + " 的父领地不存在: " + parent);
            }
            if (entry.children.contains(child)) {
                return;
            }
            List<DomainId> children = new ArrayList<>(entry.children);
            children.add(child);
            put(entry.withChildren(List.copyOf(children)));
        }

        private void checkStructure(Entry entry) {
            Domain domain = entry.domain();
            if (domain.parentId() == null) {
                return;
            }
            Entry parentEntry = entries.get(domain.parentId());
            if (parentEntry == null) {
                throw new IllegalStateException("领地 " + domain.id() + " 的父领地不存在: " + domain.parentId());
            }
            Domain parent = parentEntry.domain();
            if (!parent.world().equals(domain.world())) {
                throw new IllegalStateException("子领地与父领地不在同一个世界: " + domain.id());
            }
            if (domain.depth() != parent.depth() + 1) {
                throw new IllegalStateException("子领地深度与父领地不一致: " + domain.id());
            }
            if (domain.state().isInWorld() && !parent.state().isInWorld()) {
                throw new IllegalStateException("归档的领地下不能有未归档的子领地: " + domain.id());
            }
        }

        @Override
        public @Nullable Domain domain(DomainId id) {
            Entry entry = entries.get(id);
            return entry == null ? null : entry.domain();
        }

        @Override
        public Collection<Member> members(DomainId domain) {
            Entry entry = entries.get(domain);
            return entry == null ? List.of() : entry.record.residents();
        }

        @Override
        public @Nullable Member member(DomainId domain, UUID player) {
            Entry entry = entries.get(domain);
            return entry == null ? null : entry.record.resident(player);
        }

        @Override
        public @Nullable MemberRole role(Member member) {
            Domain domain = member.role() == null ? null : domain(member.domain());
            RoleBook book = domain == null ? null : roles.get(domain.owner());
            return domain == null ? null : base.resolveRole(book, member.role());
        }

        @Override
        public @Nullable RoleBook book(UUID owner) { return roles.get(owner); }

        @Override
        public boolean isLeased(DomainId domain) {
            Entry entry = entries.get(domain);
            return entry != null && entry.record.isLeased();
        }
    }
}
