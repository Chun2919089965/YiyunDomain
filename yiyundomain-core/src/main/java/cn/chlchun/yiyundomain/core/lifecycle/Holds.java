/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.lifecycle;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.core.model.Attachments;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/// 领地为什么被冻结。
///
/// 冻结状态不能直接设置，只由三件事决定：管理员锁定、主人不活跃、欠着维护费。
/// 改动这些事实的操作不需要管状态：写线程在每次提交前用 [#settle] 统一推导，所以状态和原因不会对不上。
///
/// 父领地冻结时，同主人的子领地一起冻结。锁定标记和不活跃的时间保存在领地的附加数据里，命名空间是 [#NAMESPACE]。
public final class Holds {

    public static final String NAMESPACE = "yiyundomain";
    private static final String LOCKED = "locked";
    private static final String INACTIVE_SINCE = "inactive-since";
    private static final String COUNTED_FROM = "inactivity-from";

    private Holds() {
    }

    // ———————————————————————— 事实 ————————————————————————

    /// 管理员锁定了这块领地。
    public static boolean isLocked(Domain domain) {
        return domain.attachments().get(NAMESPACE, LOCKED).isPresent();
    }

    public static Domain lock(Domain domain, Instant now) {
        return domain.update(now, editor -> editor.attachments(domain.attachments().put(NAMESPACE, LOCKED, "true")));
    }

    /// 从什么时候开始按不活跃处理；没有时返回 `null`。
    public static @Nullable Instant inactiveSince(Domain domain) {
        return time(domain, INACTIVE_SINCE);
    }

    /// 不活跃的时间最早从什么时候算起。管理员解冻或恢复之后重新计时，否则下一次检查又会冻结。
    public static @Nullable Instant countedFrom(Domain domain) {
        return time(domain, COUNTED_FROM);
    }

    private static @Nullable Instant time(Domain domain, String key) {
        return domain.attachments().get(NAMESPACE, key).map(value -> Instant.ofEpochMilli(Long.parseLong(value))).orElse(null);
    }

    public static Domain inactive(Domain domain, Instant now) {
        return domain.update(now, editor -> editor.attachments(
                domain.attachments().put(NAMESPACE, INACTIVE_SINCE, Long.toString(now.toEpochMilli()))));
    }

    /// 去掉不活跃的记录。
    public static Attachments awake(Attachments attachments) {
        return attachments.remove(NAMESPACE, INACTIVE_SINCE).remove(NAMESPACE, COUNTED_FROM);
    }

    /// 去掉锁定和不活跃的记录；不活跃的重新计时。
    public static Attachments lifted(Attachments attachments, Instant now) {
        boolean inactive = attachments.get(NAMESPACE, INACTIVE_SINCE).isPresent();
        Attachments awake = awake(attachments).remove(NAMESPACE, LOCKED);
        return inactive ? awake.put(NAMESPACE, COUNTED_FROM, Long.toString(now.toEpochMilli())) : awake;
    }

    /// 这块领地自己的冻结原因，不含随父领地冻结的。
    public static Set<FreezeReason> own(DomainRecord record) {
        Set<FreezeReason> reasons = EnumSet.noneOf(FreezeReason.class);
        if (isLocked(record.domain())) {
            reasons.add(FreezeReason.ADMIN);
        }
        if (inactiveSince(record.domain()) != null) {
            reasons.add(FreezeReason.INACTIVE);
        }
        if (record.upkeep() != null && record.upkeep().inArrears()) {
            reasons.add(FreezeReason.UPKEEP);
        }
        return reasons;
    }

    /// 是不是随同主人的父领地一起冻结。这种冻结只能在父领地上解除。
    public static boolean isInherited(DomainSnapshot snapshot, Domain domain) {
        Domain parent = domain.parentId() == null ? null : snapshot.domain(domain.parentId());
        return parent != null && parent.owner().equals(domain.owner()) && parent.state() == DomainState.FROZEN;
    }

    // ———————————————————————— 推导 ————————————————————————

    /// 按事实更新冻结状态，包括这次没有直接修改、但随父领地变化的子领地。冻结的领地同时撤下出售挂牌。
    public static ChangeSet settle(DomainSnapshot before, ChangeSet changes, Instant now) {
        if (changes.upserts().isEmpty()) {
            return changes;
        }
        Map<DomainId, DomainRecord> records = new LinkedHashMap<>();
        changes.upserts().forEach(record -> records.put(record.domain().id(), record));
        Set<DomainId> direct = Set.copyOf(records.keySet());
        List<DomainRecord> settled = new ArrayList<>();
        // 父领地在前：子领地的原因要用父领地的结果。
        List<DomainRecord> ordered = new ArrayList<>(records.values());
        ordered.sort(Comparator.comparingInt(record -> record.domain().depth()));
        Set<DomainId> done = new HashSet<>();
        for (DomainRecord first : ordered) {
            Deque<DomainId> queue = new ArrayDeque<>(List.of(first.domain().id()));
            while (!queue.isEmpty()) {
                DomainId id = queue.poll();
                DomainRecord record = records.containsKey(id) ? records.get(id) : before.record(id);
                if (record == null || !record.domain().state().isInWorld() || !done.add(id)) {
                    continue;
                }
                DomainRecord updated = settle(before, record, records, now);
                if (updated != record) {
                    records.put(id, updated);
                    settled.add(updated);
                }
                // 只跟着变化的往下走；这次一起修改的子领地会按自己的顺序处理。
                if (updated != record || direct.contains(id)) {
                    for (Domain child : before.children(id)) {
                        if (!records.containsKey(child.id()) && !changes.removals().contains(child.id())
                                && child.owner().equals(updated.domain().owner())) {
                            queue.add(child.id());
                        }
                    }
                }
            }
        }
        if (settled.isEmpty()) {
            return changes;
        }
        ChangeSet.Builder builder = ChangeSet.builder().all(changes);
        settled.forEach(builder::upsert);
        return builder.build();
    }

    private static DomainRecord settle(DomainSnapshot before, DomainRecord record, Map<DomainId, DomainRecord> records, Instant now) {
        Domain domain = record.domain();
        Set<FreezeReason> reasons = own(record);
        if (domain.parentId() != null) {
            DomainRecord changed = records.get(domain.parentId());
            Domain parent = changed == null ? before.domain(domain.parentId()) : changed.domain();
            if (parent != null && parent.state() == DomainState.FROZEN && parent.owner().equals(domain.owner())) {
                reasons.addAll(parent.freezeReasons());
            }
        }
        if (reasons.equals(domain.freezeReasons())) {
            return record;
        }
        DomainState state = reasons.isEmpty() ? DomainState.ACTIVE : DomainState.FROZEN;
        Domain previous = before.domain(domain.id());
        boolean revised = previous == null || previous.version() != domain.version();
        Domain updated = revised ? domain.amend(editor -> editor.state(state, reasons, null))
                : domain.update(now, editor -> editor.state(state, reasons, null));
        return (reasons.isEmpty() ? record : record.withSale(null)).withDomain(updated);
    }
}
