/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.lifecycle;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/// 领地状态变化的规划。只计算"哪些领地要变成什么样"，
/// 不修改快照；调用方把结果交给写线程，用 [ArchivePlan#changes] 等方法生成 `ChangeSet` 一次提交。
///
/// 作用范围：归档作用于目标领地以及其中**属于同一主人**的子领地；其他人的子领地保持自己的状态。冻结见 [Holds]。
public final class LifecyclePlanner {

    private LifecyclePlanner() {
    }

    /// 归档：目标及同主人的子领地从世界中移除。其中属于其他人的子领地被挂到目标的父领地下
    /// （目标是顶层领地时成为顶层领地），并记下原来的父领地，恢复时据此挂回。
    ///
    /// @throws IllegalArgumentException 领地不存在或已归档
    public static ArchivePlan archive(DomainSnapshot snapshot, DomainId id, Instant now) {
        Domain target = requireInWorld(snapshot, id);
        List<Domain> subtree = snapshot.sameOwnerSubtree(target, d -> d.state().isInWorld());
        Set<DomainId> archivedIds = new HashSet<>();
        subtree.forEach(d -> archivedIds.add(d.id()));

        @Nullable DomainId anchor = target.parentId();
        int anchorDepth = target.depth() - 1;
        Map<DomainId, Domain> moved = new LinkedHashMap<>();
        for (Domain archived : subtree) {
            for (Domain child : snapshot.children(archived.id())) {
                if (archivedIds.contains(child.id()) || !child.state().isInWorld()) {
                    continue;
                }
                Domain promoted = child.update(now, e -> e.parent(anchor, anchorDepth + 1)
                        .detachedFrom(originalParent(snapshot, child, archived.id())));
                moved.put(promoted.id(), promoted);
                shiftDescendants(snapshot, child, promoted.depth() - child.depth(), now, moved);
            }
        }
        List<Domain> archived = new ArrayList<>();
        List<DomainId> endedLeases = new ArrayList<>();
        for (Domain domain : subtree) {
            archived.add(domain.update(now, e -> e.state(DomainState.ARCHIVED, domain.freezeReasons(), now)));
            if (snapshot.isLeased(domain.id())) {
                endedLeases.add(domain.id());
            }
        }
        return new ArchivePlan(archived, List.copyOf(moved.values()), endedLeases);
    }

    /// 恢复：恢复与目标一起归档的同主人领地，并把当时挂到上一级、仍在原范围内的原子领地挂回。
    /// 原来的位置可能已经被别人圈走，所以先重新校验不变量。
    ///
    /// @throws IllegalArgumentException 领地不存在
    public static Result<RestorePlan, List<Failure>> restore(DomainSnapshot snapshot, DomainId id, Instant now,
                                                              DomainRules rules, LimitProfile limits,
                                                              WorldBounds world) {
        Domain root = snapshot.domain(id);
        if (root == null) {
            throw new IllegalArgumentException("领地不存在: " + id);
        }
        if (root.state() != DomainState.ARCHIVED) {
            return Result.err(List.of(new Failure.InvalidState(id, root.state())));
        }
        Instant archivedAt = Objects.requireNonNull(root.archivedAt());
        List<Domain> restoredSubtree = snapshot.sameOwnerSubtree(root,
                d -> d.state() == DomainState.ARCHIVED && archivedAt.equals(d.archivedAt()));
        Map<DomainId, Domain> restoredById = new LinkedHashMap<>();
        restoredSubtree.forEach(d -> restoredById.put(d.id(), d));

        // 当时被挂到上一级的原子领地一定还在原范围内（否则不挂回），按位置查找即可。
        Map<DomainId, Domain> reattaching = new LinkedHashMap<>();
        Map<DomainId, Domain> newParents = new HashMap<>();
        for (Domain candidate : snapshot.intersecting(root.world(), root.shape())) {
            Domain parent = reattachTarget(snapshot, candidate, root, restoredById);
            if (parent != null) {
                reattaching.put(candidate.id(), candidate);
                newParents.put(candidate.id(), parent);
            }
        }

        List<Failure> failures = new ArrayList<>(
                rules.checkRestore(snapshot, root, restoredSubtree, reattaching.keySet(), limits, world));
        List<DomainId> blocked = siblingConflicts(restoredSubtree, reattaching.values(), newParents);
        if (!blocked.isEmpty()) {
            failures.add(new Failure.Overlap(blocked));
        }
        if (!failures.isEmpty()) {
            return Result.err(failures);
        }
        List<Domain> restored = new ArrayList<>();
        for (Domain domain : restoredSubtree) {
            restored.add(domain.update(now, e -> e.state(DomainState.ACTIVE, Set.of(), null)
                    .attachments(Holds.lifted(domain.attachments(), now).remove(Holds.NAMESPACE, "recycle"))));
        }
        Map<DomainId, Domain> moved = new LinkedHashMap<>();
        for (Domain child : reattaching.values()) {
            Domain parent = Objects.requireNonNull(newParents.get(child.id()));
            // 只有真正回到原来的父领地时才清除记录；原父领地还在归档中时先挂到它最近的未归档祖先下，记录保留。
            @Nullable DomainId stillDetachedFrom = parent.id().equals(child.detachedFrom()) ? null : child.detachedFrom();
            Domain reattached = child.update(now, e -> e.parent(parent.id(), parent.depth() + 1)
                    .detachedFrom(stillDetachedFrom));
            moved.put(reattached.id(), reattached);
            shiftDescendants(snapshot, child, reattached.depth() - child.depth(), now, moved);
        }
        return Result.ok(new RestorePlan(restored, List.copyOf(moved.values())));
    }

    /// 归档时记录的原父领地。连续归档（先归档 B，再归档 B 的父领地 A）时，B 中其他人的子领地已经记录了 B，
    /// 保留最初的记录，恢复时才能逐级挂回；没有记录或记录与 `archived` 无关时，记录 `archived`。
    private static DomainId originalParent(DomainSnapshot snapshot, Domain child, DomainId archived) {
        for (DomainId id = child.detachedFrom(); id != null; ) {
            Domain former = snapshot.domain(id);
            if (former == null) {
                break;
            }
            if (id.equals(archived) || archived.equals(former.parentId())) {
                return Objects.requireNonNull(child.detachedFrom());
            }
            id = former.parentId();
        }
        return archived;
    }

    /// 恢复 `root` 之后，`candidate` 应该挂到哪块领地下：沿原父领地向上，第一块不再归档的领地。
    /// 不需要改挂（不是被提升的领地、目标不在这次恢复的范围内、已经超出目标范围）时返回 `null`。
    private static @Nullable Domain reattachTarget(DomainSnapshot snapshot, Domain candidate, Domain root,
                                                   Map<DomainId, Domain> restored) {
        if (candidate.detachedFrom() == null || !candidate.state().isInWorld()
                || !Objects.equals(candidate.parentId(), root.parentId())) {
            return null;
        }
        for (DomainId id = candidate.detachedFrom(); id != null; ) {
            Domain former = snapshot.domain(id);
            if (former == null) {
                return null;
            }
            Domain target = restored.get(id);
            if (target != null) {
                return target.shape().strictlyCovers(candidate.shape()) ? target : null;
            }
            if (former.state().isInWorld()) {
                return null;
            }
            id = former.parentId();
        }
        return null;
    }

    /// 挂回的子领地在归档期间可能被扩大过，检查它们和新的兄弟领地是否重叠。
    private static List<DomainId> siblingConflicts(List<Domain> restored, Collection<Domain> reattaching,
                                                   Map<DomainId, Domain> newParents) {
        List<DomainId> conflicts = new ArrayList<>();
        for (Domain child : reattaching) {
            DomainId parent = Objects.requireNonNull(newParents.get(child.id())).id();
            for (Domain sibling : restored) {
                if (parent.equals(sibling.parentId()) && sibling.shape().intersects(child.shape())) {
                    conflicts.add(child.id());
                    break;
                }
            }
        }
        return conflicts;
    }

    /// 删除（或永久清除归档的）领地：同主人的子领地一起删除；其他人的子领地和归档时一样，
    /// 挂到最近的未归档祖先下，但不再记录原父领地，因为它不会再恢复。
    ///
    /// @throws IllegalArgumentException 领地不存在
    public static DeletePlan delete(DomainSnapshot snapshot, DomainId id, Instant now) {
        Domain target = snapshot.domain(id);
        if (target == null) {
            throw new IllegalArgumentException("领地不存在: " + id);
        }
        Map<DomainId, Domain> deleted = new LinkedHashMap<>();
        snapshot.sameOwnerSubtree(target, _ -> true).forEach(d -> deleted.put(d.id(), d));
        @Nullable DomainId anchor = target.parentId();
        int anchorDepth = target.depth() - 1;
        Map<DomainId, Domain> moved = new LinkedHashMap<>();
        for (Domain domain : deleted.values()) {
            for (Domain child : snapshot.children(domain.id())) {
                if (deleted.containsKey(child.id())) {
                    continue;
                }
                Domain promoted = child.update(now, e -> e.parent(anchor, anchorDepth + 1));
                moved.put(promoted.id(), promoted);
                shiftDescendants(snapshot, child, promoted.depth() - child.depth(), now, moved);
            }
        }
        // 清理指向被删除领地的 detachedFrom：原父领地没了，改为记录它的上级（仍在归档中时），否则清空。
        for (DomainRecord record : snapshot.records()) {
            Domain domain = record.domain();
            if (domain.detachedFrom() == null || !deleted.containsKey(domain.detachedFrom())
                    || deleted.containsKey(domain.id())) {
                continue;
            }
            Domain anchorDomain = anchor == null ? null : snapshot.domain(anchor);
            @Nullable DomainId next = anchorDomain != null && !anchorDomain.state().isInWorld() ? anchor : null;
            Domain current = moved.getOrDefault(domain.id(), domain);
            moved.put(domain.id(), current == domain
                    ? domain.update(now, e -> e.detachedFrom(next))
                    : current.amend(e -> e.detachedFrom(next)));
        }
        return new DeletePlan(List.copyOf(deleted.values()), List.copyOf(moved.values()));
    }

    private static Domain requireInWorld(DomainSnapshot snapshot, DomainId id) {
        Domain domain = snapshot.domain(id);
        if (domain == null) {
            throw new IllegalArgumentException("领地不存在: " + id);
        }
        if (!domain.state().isInWorld()) {
            throw new IllegalArgumentException("领地已归档: " + id);
        }
        return domain;
    }

    /// 子树整体移动层级后，所有后代的深度一起调整。
    private static void shiftDescendants(DomainSnapshot snapshot, Domain root, int delta, Instant now,
                                         Map<DomainId, Domain> out) {
        if (delta == 0) {
            return;
        }
        for (Domain child : snapshot.children(root.id())) {
            Domain shifted = child.update(now, e -> e.parent(child.parentId(), child.depth() + delta));
            out.put(shifted.id(), shifted);
            shiftDescendants(snapshot, child, delta, now, out);
        }
    }
}
