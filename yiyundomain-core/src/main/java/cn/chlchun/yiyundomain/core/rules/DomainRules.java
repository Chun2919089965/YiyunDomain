/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Failure.LimitExceeded.Limit;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/// 领地不变量的统一校验。
///
/// 校验基于当前快照，返回**全部**失败原因（UI 可以一次列出所有问题，并把冲突领地标红）；
/// 空列表表示通过。不抛异常，也不给玩家发消息。在写线程上调用。
public final class DomainRules {

    private final RegionPolicy regions;
    private final int maxChunks;
    private final int maxDepth;
    private final Predicate<UUID> enabled;
    private final NamePolicy names;
    private final ProtectedAreas protectedAreas;
    private final List<DomainConstraint> constraints;

    public DomainRules(NamePolicy names, ProtectedAreas protectedAreas, List<DomainConstraint> constraints) {
        this(names, protectedAreas, constraints, 65536, 64, _ -> true);
    }

    public DomainRules(NamePolicy names, ProtectedAreas protectedAreas, List<DomainConstraint> constraints,
                       int maxChunks, int maxDepth, Predicate<UUID> enabled) {
        this(names, protectedAreas, constraints, maxChunks, maxDepth, enabled, RegionPolicy.DEFAULT);
    }

    public DomainRules(NamePolicy names, ProtectedAreas protectedAreas, List<DomainConstraint> constraints,
                       int maxChunks, int maxDepth, Predicate<UUID> enabled, RegionPolicy regions) {
        this.regions = regions;
        this.maxChunks = maxChunks;
        this.maxDepth = maxDepth;
        this.enabled = enabled;
        this.names = Objects.requireNonNull(names, "names");
        this.protectedAreas = Objects.requireNonNull(protectedAreas, "protectedAreas");
        this.constraints = List.copyOf(constraints);
    }

    public RegionPolicy regionPolicy() { return regions; }

    public static long regionCount(DomainSnapshot snapshot, UUID owner) {
        long count = 0;
        for (DomainId id : snapshot.ownedIds(owner)) {
            Domain domain = Objects.requireNonNull(snapshot.domain(id));
            if (domain.state().isInWorld() && snapshot.isLocal(domain)) { count += domain.shape().regions().size(); }
        }
        return count;
    }

    public boolean canClaim(UUID world) {
        return enabled.test(world);
    }

    public boolean safe(Cuboid bounds, int depth) {
        long width = (long) bounds.maxChunkX() - bounds.minChunkX() + 1;
        long length = (long) bounds.maxChunkZ() - bounds.minChunkZ() + 1;
        return depth <= maxDepth && width * length <= maxChunks && bounds.sizeX() > 0 && bounds.sizeY() > 0 && bounds.sizeZ() > 0
                && bounds.area() <= Long.MAX_VALUE / bounds.sizeY();
    }

    public boolean safe(DomainShape shape, int depth) {
        return depth <= maxDepth && indexCost(shape) <= maxChunks;
    }

    private static long indexCost(DomainShape shape) {
        long entries = 0;
        for (var part : shape.regions()) {
            Cuboid box = part.bounds();
            entries += ((long) box.maxChunkX() - box.minChunkX() + 1) * ((long) box.maxChunkZ() - box.minChunkZ() + 1);
        }
        return entries;
    }

    private void checkRegionTotal(DomainSnapshot snapshot, UUID owner, int added, List<Failure> failures) {
        if (added <= 0) { return; }
        long used = regionCount(snapshot, owner);
        if (used + added > regions.perOwner()) { failures.add(new Failure.InvalidRequest("yiyundomain.failure.region_limit")); }
    }

    public static DomainRules defaults() {
        return new DomainRules(NamePolicy.DEFAULT, ProtectedAreas.NONE, List.of());
    }

    public NamePolicy names() {
        return names;
    }

    /// 创建领地。
    public List<Failure> checkCreate(DomainSnapshot snapshot, CreateProposal proposal, LimitProfile limits,
                                     WorldBounds world) {
        List<Failure> failures = new ArrayList<>();
        checkName(snapshot, proposal.name(), null, failures);
        DomainShape shape = proposal.shape();
        Cuboid bounds = shape.envelope();
        checkRegionTotal(snapshot, proposal.owner(), shape.regions().size(), failures);
        if (shape.regions().size() > (proposal.parent() == null ? regions.perDomain() : regions.perChild())) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.region_limit"));
        }
        if (!regions.allows(shape)) { failures.add(new Failure.InvalidRequest("yiyundomain.failure.disconnected")); }

        Domain parent = null;
        if (proposal.parent() != null) {
            parent = snapshot.domain(proposal.parent());
            if (parent == null) {
                failures.add(new Failure.NotFound(proposal.parent()));
                return failures;
            }
            if (parent.state() != DomainState.ACTIVE) {
                failures.add(new Failure.InvalidState(parent.id(), parent.state()));
            }
            if (snapshot.isLeased(parent.id())) {
                failures.add(new Failure.Leased(parent.id()));
            }
            if (!parent.world().equals(proposal.world()) || !parent.shape().strictlyCovers(shape)) {
                failures.add(new Failure.OutsideParent(parent.id()));
            }
            int depth = parent.depth() + 1;
            if (depth > limits.maxDepth()) {
                failures.add(new Failure.DepthExceeded(depth, limits.maxDepth()));
            }
            long siblings = inWorld(snapshot.children(parent.id())).size();
            if (siblings + 1 > limits.maxSubdomainsPerDomain()) {
                failures.add(new Failure.LimitExceeded(Limit.SUBDOMAINS_PER_DOMAIN, siblings,
                        limits.maxSubdomainsPerDomain()));
            }
        }

        if (!safe(shape, parent == null ? 0 : parent.depth() + 1)) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection"));
        }
        checkSize(bounds, null, limits, failures, shape.flat());
        if (!shape.flat()) { checkHeight(bounds, null, limits, world, failures); }
        for (var part : shape.regions()) {
            Cuboid box = part.bounds();
            if (shape.regions().size() > 1) { checkSize(box, null, limits, failures, shape.flat()); }
            checkOverlap(snapshot, proposal.world(), DomainSnapshot.indexBounds(shape, box), proposal.parent(), null, Set.of(), failures);
            if (parent == null) {
                checkDistance(snapshot, proposal.world(), box, null, proposal.owner(), null, Set.of(), limits, failures);
            }
            checkProtected(proposal.world(), shape.flat() ? box.withHeight(world.minY(), world.maxY()) : box, failures);
        }
        checkUsage(snapshot, proposal.owner(), proposal.world(), parent == null || limits.countSubdomains() ? 1 : 0,
                parent == null ? shape.footprintArea() : 0, limits, failures);
        for (DomainConstraint constraint : constraints) { constraint.shape(null, shape).ifPresent(failures::add); }
        return failures;
    }

    /// 扩缩：把领地范围改为 `bounds`。
    ///
    /// 限额调低、导入或换过主人的领地可能本来就超出限制。这时只要不比现在更超出就允许，否则玩家连一步步缩小都做不到。
    public List<Failure> checkResize(DomainSnapshot snapshot, DomainId id, Cuboid bounds, LimitProfile limits,
                                     WorldBounds world) {
        Domain domain = snapshot.domain(id);
        if (domain == null) { return List.of(new Failure.NotFound(id)); }
        if (domain.shape().regions().size() != 1 || !safe(bounds, domain.depth()) && !domain.shape().covers(bounds)) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection"));
        }
        return checkResize(snapshot, id, domain.shape().resize(domain.shape().regions().getFirst().id(), bounds), limits, world);
    }

    public List<Failure> checkRegionNames(DomainSnapshot snapshot, Domain domain, DomainShape shape) {
        List<Failure> failures = checkEditable(snapshot, domain.id());
        for (DomainConstraint constraint : constraints) { constraint.shape(domain, shape).ifPresent(failures::add); }
        return failures;
    }

    public List<Failure> checkResize(DomainSnapshot snapshot, DomainId id, DomainShape shape, LimitProfile limits,
                                     WorldBounds world) {
        List<Failure> failures = checkEditable(snapshot, id);
        Domain domain = snapshot.domain(id);
        if (domain == null) { return failures; }
        DomainShape current = domain.shape();
        if (current.flat() != shape.flat()) { return List.of(new Failure.InvalidRequest("yiyundomain.failure.claim_dimension")); }
        if (!safe(shape, domain.depth()) && (!current.covers(shape) || indexCost(shape) > indexCost(current))) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection"));
        }
        int added = shape.regions().size() - current.regions().size();
        if (added > 0 && shape.regions().size() > (domain.isTopLevel() ? regions.perDomain() : regions.perChild())) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.region_limit"));
        }
        checkRegionTotal(snapshot, domain.owner(), added, failures);
        if (!regions.allows(shape)) { failures.add(new Failure.InvalidRequest("yiyundomain.failure.disconnected")); }
        checkSize(shape.envelope(), current.envelope(), limits, failures, shape.flat());
        if (!shape.flat()) { checkHeight(shape.envelope(), current.envelope(), limits, world, failures); }
        if (domain.parentId() != null) {
            Domain parent = Objects.requireNonNull(snapshot.domain(domain.parentId()));
            if (!parent.shape().strictlyCovers(shape)) {
                failures.add(new Failure.OutsideParent(parent.id()));
            }
        }
        List<DomainId> orphaned = new ArrayList<>();
        for (Domain child : inWorld(snapshot.children(id))) {
            if (!shape.strictlyCovers(child.shape())) { orphaned.add(child.id()); }
        }
        if (!orphaned.isEmpty()) { failures.add(new Failure.WouldOrphanChildren(orphaned)); }
        for (var part : shape.regions()) {
            Cuboid box = part.bounds();
            if (shape.regions().size() > 1) {
                var prior = current.regions().stream().filter(old -> old.id() == part.id()).findFirst();
                checkSize(box, prior.isPresent() ? prior.get().bounds() : null, limits, failures, shape.flat());
            }
            checkOverlap(snapshot, domain.world(), DomainSnapshot.indexBounds(shape, box), domain.parentId(), id, Set.of(), failures);
            if (domain.isTopLevel()) {
                checkDistance(snapshot, domain.world(), box, current, domain.owner(), id, Set.of(), limits, failures);
            }
            if (!current.covers(box)) { checkProtected(domain.world(), shape.flat() ? box.withHeight(world.minY(), world.maxY()) : box, failures); }
        }
        for (DomainConstraint constraint : constraints) { constraint.shape(domain, shape).ifPresent(failures::add); }
        if (domain.isTopLevel() && limits.areaBudget() != Long.MAX_VALUE && shape.footprintArea() > current.footprintArea()) {
            long area = usedArea(snapshot, domain.owner(), limits) - current.footprintArea();
            if (shape.footprintArea() > limits.areaBudget() - area) {
                failures.add(new Failure.LimitExceeded(Limit.AREA_BUDGET, area, limits.areaBudget()));
            }
        }
        return failures;
    }

    /// 改名。
    public List<Failure> checkRename(DomainSnapshot snapshot, DomainId id, String name) {
        List<Failure> failures = new ArrayList<>();
        if (snapshot.domain(id) == null) {
            failures.add(new Failure.NotFound(id));
            return failures;
        }
        checkName(snapshot, name, id, failures);
        return failures;
    }

    /// 转让给新主人：检查领地状态、租约，以及新主人的数量和面积额度。
    /// 单个领地的尺寸上限不检查，因为领地已经存在；同主人的子领地会一起转让，所以一并计入数量。
    public List<Failure> checkTransfer(DomainSnapshot snapshot, DomainId id, UUID newOwner, LimitProfile newOwnerLimits) {
        List<Failure> failures = new ArrayList<>();
        Domain domain = snapshot.domain(id);
        if (domain == null) {
            failures.add(new Failure.NotFound(id));
            return failures;
        }
        if (domain.state() != DomainState.ACTIVE) {
            failures.add(new Failure.InvalidState(id, domain.state()));
        }
        if (snapshot.isLeased(id)) {
            failures.add(new Failure.Leased(id));
        }
        if (domain.owner().equals(newOwner)) {
            return failures;
        }
        long added = snapshot.sameOwnerSubtree(domain, d -> d.state().isInWorld()).stream()
                .filter(d -> d.isTopLevel() || newOwnerLimits.countSubdomains())
                .count();
        checkRegionTotal(snapshot, newOwner, snapshot.sameOwnerSubtree(domain, item -> item.state().isInWorld()).stream()
                .mapToInt(item -> item.shape().regions().size()).sum(), failures);
        checkUsage(snapshot, newOwner, domain.world(), added, domain.isTopLevel() ? domain.shape().footprintArea() : 0,
                newOwnerLimits, failures);
        return failures;
    }

    /// 新增一名成员：检查领地状态、租约和成员上限。已经是成员时不受上限影响（修改已有成员）。
    public List<Failure> checkMember(DomainSnapshot snapshot, DomainId id, UUID player, LimitProfile limits) {
        List<Failure> failures = checkEditable(snapshot, id);
        DomainRecord record = snapshot.record(id);
        if (record != null && !record.members().containsKey(player)
                && record.members().size() >= limits.maxMembersPerDomain()) {
            failures.add(new Failure.LimitExceeded(Limit.MEMBERS_PER_DOMAIN, record.members().size(),
                    limits.maxMembersPerDomain()));
        }
        return failures;
    }

    /// 领地当前能否修改：必须存在、处于正常状态、没有进行中的租约。
    public List<Failure> checkEditable(DomainSnapshot snapshot, DomainId id) {
        List<Failure> failures = new ArrayList<>();
        Domain domain = snapshot.domain(id);
        if (domain == null) {
            failures.add(new Failure.NotFound(id));
            return failures;
        }
        if (domain.state() != DomainState.ACTIVE) {
            failures.add(new Failure.InvalidState(id, domain.state()));
        }
        if (snapshot.isLeased(id)) {
            failures.add(new Failure.Leased(id));
        }
        return failures;
    }

    /// 恢复归档的领地：重新校验父子包含、同级重叠、领地间距、配额和外部保护区。
    ///
    /// @param root        要恢复的归档子树的根
    /// @param restored    将一起恢复的全部领地（包括 `root`）
    /// @param reattaching 归档时被挂到上一级、恢复后会重新挂回的原子领地，不算冲突
    public List<Failure> checkRestore(DomainSnapshot snapshot, Domain root, Collection<Domain> restored,
                                      Set<DomainId> reattaching, LimitProfile limits, WorldBounds world) {
        List<Failure> failures = new ArrayList<>();
        if (restored.stream().anyMatch(domain -> !safe(domain.shape(), domain.depth()))) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection"));
        }
        if (root.state() != DomainState.ARCHIVED) {
            failures.add(new Failure.InvalidState(root.id(), root.state()));
            return failures;
        }
        if (root.parentId() != null) {
            Domain parent = snapshot.domain(root.parentId());
            if (parent == null) {
                failures.add(new Failure.NotFound(root.parentId()));
                return failures;
            }
            if (!parent.state().isInWorld()) {
                failures.add(new Failure.InvalidState(parent.id(), parent.state()));
            }
            if (!parent.shape().strictlyCovers(root.shape())) {
                failures.add(new Failure.OutsideParent(parent.id()));
            }
        }
        for (var part : root.shape().regions()) {
            checkOverlap(snapshot, root.world(), DomainSnapshot.indexBounds(root.shape(), part.bounds()), root.parentId(), root.id(), reattaching, failures);
            if (root.isTopLevel()) {
                checkDistance(snapshot, root.world(), part.bounds(), null, root.owner(), root.id(), reattaching, limits, failures);
            }
            checkProtected(root.world(), root.isFlat() ? part.bounds().withHeight(world.minY(), world.maxY()) : part.bounds(), failures);
        }
        long added = restored.stream()
                .filter(d -> d.owner().equals(root.owner()) && (d.isTopLevel() || limits.countSubdomains()))
                .count();
        checkUsage(snapshot, root.owner(), root.world(), added, root.isTopLevel() ? root.shape().footprintArea() : 0, limits, failures);
        checkRegionTotal(snapshot, root.owner(), restored.stream().filter(item -> item.owner().equals(root.owner()))
                .mapToInt(item -> item.shape().regions().size()).sum(), failures);
        return failures;
    }

    // ———————————————————————— 各项检查 ————————————————————————

    private void checkName(DomainSnapshot snapshot, String name, @Nullable DomainId self, List<Failure> failures) {
        Optional<String> invalid = names.validate(name);
        if (invalid.isPresent()) {
            failures.add(new Failure.NameInvalid(name, invalid.get()));
            return;
        }
        snapshot.byName(name)
                .filter(holder -> !holder.id().equals(self))
                .ifPresent(holder -> failures.add(new Failure.NameTaken(name, holder.id())));
    }

    /// 单块领地的尺寸是否在限额内。
    public static List<Failure> checkSize(Cuboid bounds, LimitProfile limits) {
        List<Failure> failures = new ArrayList<>();
        checkSize(bounds, null, limits, failures, false);
        return failures;
    }

    /// @param current 扩缩前的范围；新建时为空
    private static void checkSize(Cuboid bounds, @Nullable Cuboid current, LimitProfile limits, List<Failure> failures, boolean flat) {
        checkAxis(Axis.X, bounds.sizeX(), current == null ? 0 : current.sizeX(), limits.sizeX(), failures);
        if (!flat) { checkAxis(Axis.Y, bounds.sizeY(), current == null ? 0 : current.sizeY(), limits.sizeY(), failures); }
        checkAxis(Axis.Z, bounds.sizeZ(), current == null ? 0 : current.sizeZ(), limits.sizeZ(), failures);
    }

    /// @param current 现在的尺寸；新建时为 0
    private static void checkAxis(Axis axis, int value, int current, LimitProfile.Range range, List<Failure> failures) {
        boolean tooSmall = value < range.min() && (current == 0 || value < current);
        boolean tooLarge = value > range.max() && value > current;
        if (tooSmall || tooLarge) {
            failures.add(new Failure.SizeOutOfRange(axis, value, range.min(), range.max()));
        }
    }

    private static void checkHeight(Cuboid bounds, @Nullable Cuboid current, LimitProfile limits, WorldBounds world,
                                    List<Failure> failures) {
        int allowedMin = Math.max(world.minY(), limits.minY());
        int allowedMax = Math.min(world.maxY(), limits.maxY());
        if (bounds.minY() < (current == null ? allowedMin : Math.min(allowedMin, current.minY()))
                || bounds.maxY() > (current == null ? allowedMax : Math.max(allowedMax, current.maxY()))) {
            failures.add(new Failure.HeightOutOfRange(bounds.minY(), bounds.maxY(), allowedMin, allowedMax));
        }
    }

    /// 同一层级（同一个父领地，或都是顶层）的兄弟领地互不重叠。
    private static void checkOverlap(DomainSnapshot snapshot, UUID world, Cuboid bounds, @Nullable DomainId parent,
                                     @Nullable DomainId self, Set<DomainId> ignored, List<Failure> failures) {
        List<DomainId> conflicts = new ArrayList<>();
        for (Domain other : snapshot.intersecting(world, bounds)) {
            if (Objects.equals(other.parentId(), parent) && !other.id().equals(self) && !ignored.contains(other.id())) {
                conflicts.add(other.id());
            }
        }
        if (!conflicts.isEmpty()) {
            failures.add(new Failure.Overlap(conflicts));
        }
    }

    /// 顶层领地与**其他人**的顶层领地保持最小水平间距；同一主人的领地之间不检查。
    private static void checkDistance(DomainSnapshot snapshot, UUID world, Cuboid bounds, @Nullable DomainShape current, UUID owner,
                                      @Nullable DomainId self, Set<DomainId> ignored, LimitProfile limits,
                                      List<Failure> failures) {
        int distance = limits.minTopLevelDistance();
        if (distance <= 0) {
            return;
        }
        Cuboid search = new Cuboid(bounds.minX() - distance, Integer.MIN_VALUE, bounds.minZ() - distance,
                bounds.maxX() + distance, Integer.MAX_VALUE, bounds.maxZ() + distance);
        List<DomainId> conflicts = new ArrayList<>();
        for (Domain other : snapshot.intersecting(world, search)) {
            if (other.isTopLevel() && !other.id().equals(self) && !ignored.contains(other.id())
                    && !other.owner().equals(owner)) {
                int gap = other.shape().horizontalGap(bounds);
                if (gap < distance && (current == null || gap < other.shape().regions().stream().mapToInt(part -> current.horizontalGap(part.bounds())).min().orElseThrow())) {
                    conflicts.add(other.id());
                }
            }
        }
        if (!conflicts.isEmpty()) {
            failures.add(new Failure.TooClose(conflicts, distance));
        }
    }

    /// 总数和这个世界里的数量都不能超出。
    private static void checkUsage(DomainSnapshot snapshot, UUID owner, UUID world, long added, long addedArea, LimitProfile limits,
                                   List<Failure> failures) {
        if ((added == 0 || limits.maxDomains() == Integer.MAX_VALUE && limits.maxDomainsInWorld() == Integer.MAX_VALUE)
                && (addedArea == 0 || limits.areaBudget() == Long.MAX_VALUE)) {
            return;
        }
        Usage current = usage(snapshot, owner, world, limits);
        if (added > 0 && current.count + added > limits.maxDomains()) {
            failures.add(new Failure.LimitExceeded(Limit.DOMAIN_COUNT, current.count, limits.maxDomains()));
        }
        if (added > 0 && current.here + added > limits.maxDomainsInWorld()) {
            failures.add(new Failure.LimitExceeded(Limit.DOMAINS_IN_WORLD, current.here, limits.maxDomainsInWorld()));
        }
        if (addedArea > 0 && current.area + addedArea > limits.areaBudget()) {
            failures.add(new Failure.LimitExceeded(Limit.AREA_BUDGET, current.area, limits.areaBudget()));
        }
    }

    private void checkProtected(UUID world, Cuboid bounds, List<Failure> failures) {
        String source = protectedAreas.conflict(world, bounds);
        if (source != null) {
            failures.add(new Failure.ProtectedArea(source));
        }
    }

    // ———————————————————————— 统计 ————————————————————————

    /// 玩家的领地中计入限额的部分：在世界中（未归档），并且在档案规定的统计范围内。
    public static Stream<Domain> counted(DomainSnapshot snapshot, UUID owner, LimitProfile limits) {
        return snapshot.ownedBy(owner).stream()
                .filter(d -> d.state().isInWorld())
                .filter(d -> limits.countScope() == LimitProfile.CountScope.NETWORK || snapshot.isLocal(d));
    }

    public record Usage(long count, long here, long area, int active) {
        public Slots slots(LimitProfile limits) {
            Slots total = new Slots(count, limits.maxDomains());
            Slots local = new Slots(here, limits.maxDomainsInWorld());
            return local.left() <= total.left() ? local : total;
        }
    }

    public static Usage usage(DomainSnapshot snapshot, UUID owner, UUID world, LimitProfile limits) {
        long count = 0;
        long here = 0;
        long area = 0;
        int active = 0;
        for (DomainId id : snapshot.ownedIds(owner)) {
            Domain domain = Objects.requireNonNull(snapshot.domain(id));
            if (!domain.state().isInWorld()) {
                continue;
            }
            active++;
            if (limits.countScope() != LimitProfile.CountScope.NETWORK && !snapshot.isLocal(domain)) {
                continue;
            }
            if (domain.isTopLevel()) {
                area += domain.shape().footprintArea();
            } else if (!limits.countSubdomains()) {
                continue;
            }
            count++;
            if (domain.world().equals(world)) {
                here++;
            }
        }
        return new Usage(limits.countScope() == LimitProfile.CountScope.WORLD ? here : count, here, area, active);
    }

    /// 计入数量限额的领地数。
    public static long countDomains(DomainSnapshot snapshot, UUID owner, UUID world, LimitProfile limits) {
        return usage(snapshot, owner, world, limits).count;
    }

    public static long countInWorld(DomainSnapshot snapshot, UUID owner, UUID world, LimitProfile limits) {
        return usage(snapshot, owner, world, limits).here;
    }

    /// 用了几个名额、一共几个。
    public record Slots(long used, int max) {
        public long left() {
            return max - used;
        }
    }

    /// 在这个世界圈地时先用完的那一种名额：总数，或者单独给这个世界设的数量。
    public static Slots slots(DomainSnapshot snapshot, UUID owner, UUID world, LimitProfile limits) {
        return usage(snapshot, owner, world, limits).slots(limits);
    }

    /// 计入面积限额的底面积：只统计顶层领地。
    public static long usedArea(DomainSnapshot snapshot, UUID owner, LimitProfile limits) {
        long area = 0;
        for (DomainId id : snapshot.ownedIds(owner)) {
            Domain domain = Objects.requireNonNull(snapshot.domain(id));
            if (domain.isTopLevel() && domain.state().isInWorld()
                    && (limits.countScope() == LimitProfile.CountScope.NETWORK || snapshot.isLocal(domain))) {
                area += domain.shape().footprintArea();
            }
        }
        return area;
    }

    private static List<Domain> inWorld(List<Domain> domains) {
        return domains.stream().filter(d -> d.state().isInWorld()).toList();
    }
}
