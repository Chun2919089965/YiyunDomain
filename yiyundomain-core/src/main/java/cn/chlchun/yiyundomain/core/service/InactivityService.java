/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.InactivityPolicy;
import cn.chlchun.yiyundomain.core.lifecycle.Holds;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/// 主人长期不上线时的处理：冻结 → 宽限期 → 归档。
///
/// 这里只记下从什么时候开始不活跃，领地因此冻结还是解冻由 [Holds] 推导。
public final class InactivityService {

    private static final String EXEMPT = "inactivity-exempt";

    private final DomainService service;
    private final DomainWriter writer;

    public InactivityService(DomainService service) {
        this.service = service;
        this.writer = service.writer();
    }

    public static boolean isExempt(Domain domain) {
        return domain.attachments().get(Holds.NAMESPACE, EXEMPT).isPresent();
    }

    /// @param lastSeen 玩家上次在线的时间；当前在线的玩家返回 `now`，未知时返回 `null`（不处理）
    public CompletableFuture<?> sweep(Instant now, Function<UUID, @Nullable Instant> lastSeen) {
        InactivityPolicy policy = service.policies().inactivity();
        if (!policy.enabled()) {
            return CompletableFuture.completedFuture(null);
        }
        List<CompletableFuture<?>> pending = new ArrayList<>();
        DomainSnapshot snapshot = writer.snapshot();
        for (DomainRecord record : snapshot.localRecords()) {
            Domain domain = record.domain();
            Domain parent = domain.parentId() == null ? null : snapshot.domain(domain.parentId());
            // 同主人的子领地跟着父领地一起处理。
            if (!domain.state().isInWorld() || isExempt(domain)
                    || (parent != null && parent.owner().equals(domain.owner()))) {
                continue;
            }
            Instant seen = lastSeen.apply(domain.owner());
            Instant counted = Holds.countedFrom(domain);
            Instant from = seen == null || counted == null || seen.isAfter(counted) ? seen : counted;
            Instant since = Holds.inactiveSince(domain);
            if (from == null || from.plus(policy.after()).isAfter(now)) {
                // 主人在其他服上线、而本服当时没有运行：在这里补上解冻。
                if (since != null) {
                    pending.add(thaw(domain.id()));
                }
            } else if (since == null) {
                pending.add(freeze(domain.id(), policy));
            } else if (!since.plus(policy.grace()).isAfter(now)) {
                pending.add(service.retire(domain.id(), "inactive.archive", "yiyundomain.notice.inactive_archived",
                        r -> Holds.inactiveSince(r.domain()) != null));
            }
        }
        return CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new));
    }

    private CompletableFuture<?> freeze(DomainId id, InactivityPolicy policy) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null || !record.domain().state().isInWorld()) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain target = record.domain();
            SideEffects.Builder effects = SideEffects.builder();
            for (UUID player : People.managers(snapshot, target)) {
                effects.send(InboxEntry.of(player, Notice.of("yiyundomain.notice.inactive_frozen").domain(target)
                        .player("owner", target.owner()).time("until", now.plus(policy.grace())), now));
            }
            return DomainService.plan(ChangeSet.upsert(record.withDomain(Holds.inactive(target, now))), Actor.system(), id,
                    "inactive.freeze", now).map(plan -> plan.with(effects.build()));
        });
    }

    /// 主人上线：解除所有因不活跃而冻结的领地。
    public CompletableFuture<?> returned(UUID owner) {
        List<CompletableFuture<?>> pending = new ArrayList<>();
        for (Domain domain : writer.snapshot().ownedBy(owner)) {
            if (writer.snapshot().isLocal(domain) && domain.state().isInWorld() && Holds.inactiveSince(domain) != null) {
                pending.add(thaw(domain.id()));
            }
        }
        return CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new));
    }

    private CompletableFuture<?> thaw(DomainId id) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null || !record.domain().state().isInWorld()) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain domain = record.domain();
            return DomainService.plan(ChangeSet.upsert(record.withDomain(domain.update(now,
                    editor -> editor.attachments(Holds.awake(domain.attachments()))))), Actor.system(), id, "inactive.thaw", now);
        });
    }

    /// 单独豁免一块领地，已经因此冻结的同时解冻。只有管理员可以。
    public CompletableFuture<Result<Domain, List<Failure>>> setExempt(Actor actor, DomainId id, boolean exempt) {
        return service.at(id, actor, new DomainAction.ExemptInactivity(id, exempt), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            List<Failure> failures = DomainService.requireAdmin(actor, id);
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            Domain domain = record.domain();
            Domain updated = domain.update(now, editor -> editor.attachments(exempt
                    ? Holds.awake(domain.attachments()).put(Holds.NAMESPACE, EXEMPT, "true")
                    : domain.attachments().remove(Holds.NAMESPACE, EXEMPT)));
            return DomainService.plan(ChangeSet.upsert(record.withDomain(updated)), actor, id, "inactive.exempt", now);
        }));
    }
}
