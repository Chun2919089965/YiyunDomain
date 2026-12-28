/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.economy.UpkeepPolicy;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/// 维护费：扣费、欠费、补缴、宽限期后归档。
///
/// 这里只记账：欠费时冻结、付清后解冻由 [cn.chlchun.yiyundomain.core.lifecycle.Holds] 推导。
public final class UpkeepService {

    private final DomainService service;
    private final DomainWriter writer;
    /// 启动时间。早于它的扣费时间是停服期间错过的。
    private final Instant startedAt;

    public UpkeepService(DomainService service, Instant startedAt) {
        this.service = service;
        this.writer = service.writer();
        this.startedAt = startedAt;
    }

    /// 一个周期的费用；不需要缴费时为 0。
    public Money cost(DomainSnapshot snapshot, Domain domain) {
        UpkeepPolicy policy = service.policies().upkeep();
        DomainRecord record = snapshot.record(domain.id());
        if (!policy.enabled() || !writer.treasury().available() || record == null
                || !UpkeepPolicy.isLiable(snapshot, domain) || (record.upkeep() != null && record.upkeep().exempt())) {
            return Money.ZERO;
        }
        return policy.cost(snapshot, domain, service.policies().discounts().apply(domain.owner()));
    }

    /// 定时检查。
    public CompletableFuture<?> sweep(Instant now) {
        UpkeepPolicy policy = service.policies().upkeep();
        List<CompletableFuture<?>> pending = new ArrayList<>();
        DomainSnapshot snapshot = writer.snapshot();
        List<DomainId> unscheduled = new ArrayList<>();
        for (DomainRecord record : snapshot.localRecords()) {
            Domain domain = record.domain();
            if (!domain.state().isInWorld()) {
                continue;
            }
            Upkeep upkeep = record.upkeep() == null ? Upkeep.none(domain.id()) : record.upkeep();
            if (!policy.enabled() || !UpkeepPolicy.isLiable(snapshot, domain)) {
                // 服主关掉了维护费，或者这块领地不再单独缴费：不让它因为旧账一直冻结。
                if (upkeep.inArrears()) {
                    pending.add(settle(Actor.system(), domain.id(), "upkeep.disabled", false));
                }
                continue;
            }
            if (!writer.treasury().available() || upkeep.exempt()) {
                continue;
            }
            if (upkeep.inArrears() && !Objects.requireNonNull(upkeep.arrearsSince()).plus(policy.grace()).isAfter(now)) {
                pending.add(service.retire(domain.id(), "upkeep.archive", "yiyundomain.notice.upkeep_archived",
                        r -> r.upkeep() != null && r.upkeep().inArrears()));
            } else if (upkeep.nextChargeAt() == null) {
                unscheduled.add(domain.id());
            } else if (!upkeep.nextChargeAt().isAfter(now)) {
                pending.add(charge(domain.id()));
            } else if (!upkeep.inArrears() && !upkeep.nextChargeAt().minus(policy.reminder()).isAfter(now)) {
                Money cost = cost(snapshot, domain);
                // 每天都扣的维护费只在余额不够时提醒，否则天天提醒会让人直接忽略收件箱。
                if (!cost.isZero() && writer.treasury().balance(domain.owner()).compareTo(cost.amount()) < 0) {
                    pending.add(service.remind(Set.of(domain.owner()), Notice.of("yiyundomain.notice.upkeep_due")
                            .domain(domain).money("price", cost).time("at", upkeep.nextChargeAt()), domain.id()));
                }
            }
        }
        if (!unscheduled.isEmpty()) {
            pending.add(schedule(unscheduled, policy));
        }
        return CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new));
    }

    private CompletableFuture<?> schedule(List<DomainId> ids, UpkeepPolicy policy) {
        return writer.submit((snapshot, now) -> {
            ChangeSet.Builder changes = ChangeSet.builder();
            for (DomainId id : ids) {
                DomainRecord record = snapshot.record(id);
                if (record != null) {
                    Upkeep upkeep = record.upkeep() == null ? Upkeep.none(id) : record.upkeep();
                    changes.upsert(record.withUpkeep(upkeep.scheduled(policy.next(now))));
                }
            }
            return Result.ok(new DomainWriter.Plan<>(changes.build(),
                    new HistoryEntry(ids.getFirst(), Actor.system(), "upkeep.schedule", now), _ -> ids.size()));
        });
    }

    /// 扣一次费。余额不足时转为欠费。
    private CompletableFuture<?> charge(DomainId id) {
        return bill(id, true).thenCompose(result -> result.isOk() || !DomainService.isUnpaid(result.error())
                ? CompletableFuture.completedFuture(null) : bill(id, false));
    }

    private CompletableFuture<Result<Domain, List<Failure>>> bill(DomainId id, boolean payable) {
        return writer.submit((snapshot, now) -> {
            UpkeepPolicy policy = service.policies().upkeep();
            DomainRecord record = snapshot.record(id);
            Upkeep upkeep = record == null ? null : record.upkeep();
            if (record == null || upkeep == null || !record.domain().state().isInWorld()
                    || upkeep.nextChargeAt() == null || upkeep.nextChargeAt().isAfter(now)) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain domain = record.domain();
            Money amount = cost(snapshot, domain).times(periods(policy, upkeep.nextChargeAt(), now));
            Upkeep next = upkeep.scheduled(policy.next(now));
            // 已经欠费的领地不再累计，补缴时只需要付清冻结时的欠款。
            if (amount.isZero() || upkeep.inArrears()) {
                return DomainService.plan(ChangeSet.upsert(record.withUpkeep(next)), Actor.system(), id,
                        "upkeep.schedule", now);
            }
            if (payable) {
                return DomainService.plan(ChangeSet.upsert(record.withUpkeep(next)), Actor.system(), id, "upkeep", now)
                        .map(plan -> plan.with(List.of(Payment.charge("upkeep", domain.owner(), amount))));
            }
            SideEffects.Builder effects = SideEffects.builder();
            for (UUID player : People.managers(snapshot, domain)) {
                effects.send(InboxEntry.of(player, Notice.of("yiyundomain.notice.upkeep_unpaid").domain(domain)
                        .money("price", amount).time("until", now.plus(policy.grace())), now));
            }
            return DomainService.plan(ChangeSet.upsert(record.withUpkeep(next.owing(amount, now))), Actor.system(), id, "upkeep.unpaid", now)
                    .map(plan -> plan.with(effects.build()));
        });
    }

    /// 这次要收几个周期：正常是 1；停服期间错过的按配置补扣或跳过。
    private long periods(UpkeepPolicy policy, Instant due, Instant now) {
        if (!due.isBefore(startedAt)) {
            return 1;
        }
        if (!policy.chargeMissed()) {
            return 0;
        }
        long count = 0;
        for (Instant at = due; !at.isAfter(now) && count < 366; at = policy.next(at)) {
            count++;
        }
        return count;
    }

    /// 补缴欠款，由操作者付款。主人和管理者都可以。
    public CompletableFuture<Result<Domain, List<Failure>>> pay(Actor actor, DomainId id) {
        return service.at(id, actor, new DomainAction.PayUpkeep(id), Domain.class, () -> settle(actor, id, "upkeep.pay", true));
    }

    private CompletableFuture<Result<Domain, List<Failure>>> settle(Actor actor, DomainId id, String action,
                                                                    boolean paying) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain domain = record.domain();
            List<Failure> denied = DomainService.authorize(snapshot, actor, domain, Role.MANAGER);
            if (!denied.isEmpty()) {
                return Result.err(denied);
            }
            Upkeep upkeep = record.upkeep();
            if (upkeep == null || !upkeep.inArrears() || !domain.state().isInWorld()) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.no_arrears")));
            }
            List<Payment> payments = paying && actor.player() != null
                    ? List.of(Payment.charge("upkeep.arrears", actor.player(), upkeep.arrears())) : List.of();
            return DomainService.plan(ChangeSet.upsert(record.withUpkeep(upkeep.paid())), actor, id, action, now)
                    .map(plan -> plan.with(payments));
        });
    }

    /// 免除或恢复一块领地的维护费。只有管理员可以。免除时一并清掉欠款。
    public CompletableFuture<Result<Domain, List<Failure>>> setExempt(Actor actor, DomainId id, boolean exempt) {
        return service.at(id, actor, new DomainAction.ExemptUpkeep(id, exempt), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            List<Failure> failures = DomainService.requireAdmin(actor, id);
            if (!record.domain().state().isInWorld()) {
                failures.add(new Failure.InvalidState(id, record.domain().state()));
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            Upkeep upkeep = (record.upkeep() == null ? Upkeep.none(id) : record.upkeep()).exempt(exempt);
            return DomainService.plan(ChangeSet.upsert(record.withUpkeep(exempt ? upkeep.paid() : upkeep)), actor, id,
                    "upkeep.exempt", now);
        }));
    }
}
