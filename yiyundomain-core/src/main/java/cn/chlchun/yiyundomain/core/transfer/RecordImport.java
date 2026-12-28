/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.transfer;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.service.Delivery;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.HistoryEntry;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/// 导入本插件自己导出的领地。
///
/// 逐块检查不变量，有问题的跳过并说明原因，不影响其他领地。
public final class RecordImport {

    /// 一次提交多少块领地。
    private static final int BATCH = 200;

    /// 跳过的原因。
    public enum Problem {
        /// 已经有这块领地。
        EXISTS,
        /// 属于群组里的其他服务器，要到那台服上导入。
        OTHER_SERVER,
        NAME_TAKEN,
        ACTIVE_CONTRACT,
        /// 父领地不存在，或者范围、层级和父领地不符。
        PARENT,
        OVERLAP,
        /// 内容自相矛盾。
        INVALID
    }

    public record Skipped(DomainId domain, String name, Problem problem) {
    }

    /// @param accepted 可以导入的，父领地总在子领地前面
    public record Checked(List<DomainRecord> accepted, List<Skipped> skipped) {
    }

    private final DomainWriter writer;
    private final ServerId server;
    private final DomainRules rules;

    public RecordImport(DomainWriter writer, ServerId server, DomainRules rules) {
        this.rules = rules;
        this.writer = writer;
        this.server = server;
    }

    public Checked check(List<DomainRecord> records) {
        return check(writer.snapshot(), records);
    }

    private Checked check(DomainSnapshot snapshot, List<DomainRecord> records) {
        List<DomainRecord> accepted = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();
        DomainSnapshot working = snapshot;
        for (DomainRecord original : records.stream().sorted(Comparator.comparingInt(record -> record.domain().depth())).toList()) {
            DomainRecord record = original;
            // 单服时所有领地都归本服，不管文件是从哪台服务器导出的。
            if (snapshot.server() == null && !record.domain().server().equals(server)) {
                record = record.withDomain(record.domain().amend(editor -> editor.place(server, original.domain().world())));
            }
            Problem problem = problem(working, record);
            if (problem == null) {
                try {
                    working = working.apply(ChangeSet.upsert(record));
                    accepted.add(record);
                    continue;
                } catch (IllegalStateException | IllegalArgumentException e) {
                    problem = Problem.INVALID;
                }
            }
            skipped.add(new Skipped(record.domain().id(), record.domain().name(), problem));
        }
        return new Checked(accepted, skipped);
    }

    private @Nullable Problem problem(DomainSnapshot snapshot, DomainRecord record) {
        Domain domain = record.domain();
        if (snapshot.domain(domain.id()) != null) {
            return Problem.EXISTS;
        }
        if (record.isLeased() || Delivery.blocked(domain)) {
            return Problem.ACTIVE_CONTRACT;
        }
        if (!snapshot.isLocal(domain)) {
            return Problem.OTHER_SERVER;
        }
        var policy = rules.regionPolicy();
        int count = domain.shape().regions().size();
        var spot = domain.teleport();
        if (!rules.safe(domain.shape(), domain.depth()) || !policy.allows(domain.shape())
                || count > (domain.isTopLevel() ? policy.perDomain() : policy.perChild())
                || domain.state().isInWorld() && DomainRules.regionCount(snapshot, domain.owner()) + count > policy.perOwner()
                || spot != null && !domain.shape().contains((int) Math.floor(spot.x()), (int) Math.floor(spot.y()), (int) Math.floor(spot.z()))) {
            return Problem.INVALID;
        }
        if (snapshot.byName(domain.name()).isPresent()) {
            return Problem.NAME_TAKEN;
        }
        Domain parent = domain.parentId() == null ? null : snapshot.domain(domain.parentId());
        if (domain.parentId() != null && (parent == null || parent.depth() + 1 != domain.depth()
                || !parent.world().equals(domain.world())
                || domain.state().isInWorld() && (!parent.state().isInWorld() || !parent.shape().strictlyCovers(domain.shape())))) {
            return Problem.PARENT;
        }
        if (domain.state().isInWorld() && snapshot.intersecting(domain.world(), domain.shape()).stream()
                .anyMatch(other -> !isAncestor(snapshot, other, domain))) {
            return Problem.OVERLAP;
        }
        return null;
    }

    private static boolean isAncestor(DomainSnapshot snapshot, Domain candidate, Domain domain) {
        for (DomainId id = domain.parentId(); id != null; ) {
            if (id.equals(candidate.id())) {
                return true;
            }
            Domain parent = snapshot.domain(id);
            id = parent == null ? null : parent.parentId();
        }
        return false;
    }

    /// 导入。提交前在写线程上重新检查，期间有别的修改也不会产生重叠。
    ///
    /// @param roles 玩家的身份
    /// @param mail  收件箱、申请、模板和额度
    /// @return 实际导入和跳过的
    public CompletableFuture<Result<Checked, List<Failure>>> run(Actor actor, List<DomainRecord> records,
                                                                List<RoleBook> roles, SideEffects mail) {
        List<DomainRecord> ordered = records.stream().sorted(Comparator.comparingInt(record -> record.domain().depth())).toList();
        CompletableFuture<Result<Checked, List<Failure>>> chain =
                roles.isEmpty() ? CompletableFuture.completedFuture(Result.ok(new Checked(List.of(), List.of()))) : roles(actor, roles);
        for (int from = 0; from < ordered.size(); from += BATCH) {
            List<DomainRecord> batch = ordered.subList(from, Math.min(ordered.size(), from + BATCH));
            chain = chain.thenCompose(previous -> !previous.isOk() ? CompletableFuture.completedFuture(previous)
                    : batch(actor, batch).thenApply(result -> result.map(done -> merge(previous.value(), done))));
        }
        if (mail.isEmpty()) {
            return chain;
        }
        return chain.thenCompose(previous -> !previous.isOk() ? CompletableFuture.completedFuture(previous)
                : writer.submit((_, now) -> Result.ok(new DomainWriter.Plan<>(ChangeSet.builder().build(),
                        new HistoryEntry(new DomainId(new UUID(0, 0)), actor, "import", now), _ -> previous.value()).with(mail))));
    }

    /// 先导入身份，领地里的成员才有权限。已经有的身份不覆盖。
    private CompletableFuture<Result<Checked, List<Failure>>> roles(Actor actor, List<RoleBook> books) {
        return writer.submit((snapshot, now) -> {
            ChangeSet.Builder changes = ChangeSet.builder();
            for (RoleBook imported : books) {
                RoleBook own = snapshot.roles(imported.owner());
                RoleBook merged = own;
                if (own.version() == 0) {
                    merged = imported;
                } else {
                    for (MemberRole role : imported.roles()) {
                        merged = merged.find(role.id()) != null ? merged : merged.with(role.withName(merged.unusedName(role.name())));
                    }
                }
                if (!merged.sameContent(own)) {
                    changes.roles(merged);
                }
            }
            return Result.ok(new DomainWriter.Plan<>(changes.build(), new HistoryEntry(new DomainId(new UUID(0, 0)), actor, "import", now),
                    _ -> new Checked(List.of(), List.of())));
        });
    }

    private CompletableFuture<Result<Checked, List<Failure>>> batch(Actor actor, List<DomainRecord> records) {
        return writer.submit((snapshot, now) -> {
            Checked checked = check(snapshot, records);
            return Result.ok(new DomainWriter.Plan<>(ChangeSet.upsertAll(checked.accepted()),
                    new HistoryEntry(records.getFirst().domain().id(), actor, "import", now), _ -> checked));
        });
    }

    private static Checked merge(Checked first, Checked second) {
        return new Checked(Stream.concat(first.accepted().stream(), second.accepted().stream()).toList(),
                Stream.concat(first.skipped().stream(), second.skipped().stream()).toList());
    }
}
