/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/// 迁移归属服：把一个世界从一台服务器搬到另一台之后，把其中的领地改为新的归属服。
///
/// 和其他修改一样由**原来的归属服**写入（离线时代管），新的归属服收到变更后自动建立索引、开始保护。
public final class RelocationService {

    private final DomainService service;
    private final DomainWriter writer;

    RelocationService(DomainService service) {
        this.service = service;
        this.writer = service.writer();
    }

    /// 一台服务器的一个世界里的全部顶层领地，包括归档的。
    public static List<Domain> roots(DomainSnapshot snapshot, ServerId server, UUID world) {
        return snapshot.records().stream().map(DomainRecord::domain).filter(Domain::isTopLevel)
                .filter(domain -> domain.server().equals(server) && domain.world().equals(world)).toList();
    }

    /// @param roots  原来属于同一台服务器的顶层领地
    /// @param target 新的归属服
    /// @param world  新的归属服上的世界
    /// @return 迁移的领地数，包括子领地
    public CompletableFuture<Result<Integer, List<Failure>>> relocate(Actor actor, List<DomainId> roots, ServerId target,
                                                                     UUID world) {
        if (roots.isEmpty()) {
            return CompletableFuture.completedFuture(Result.ok(0));
        }
        DomainId first = roots.getFirst();
        return service.at(first, actor, new DomainAction.Relocate(first, roots, target, world), Integer.class,
                () -> writer.submit((snapshot, now) -> plan(snapshot, actor, roots, target, world, now)));
    }

    private static Result<DomainWriter.Plan<Integer>, List<Failure>> plan(DomainSnapshot snapshot, Actor actor,
            List<DomainId> roots, ServerId target, UUID world, Instant now) {
        List<Failure> failures = DomainService.requireAdmin(actor, roots.getFirst());
        if (!failures.isEmpty()) {
            return Result.err(failures);
        }
        DomainSnapshot destination = snapshot.viewFrom(target);
        Set<DomainId> moving = new HashSet<>();
        ChangeSet.Builder changes = ChangeSet.builder();
        List<DomainId> conflicts = new ArrayList<>();
        for (DomainId id : roots) {
            DomainRecord root = snapshot.record(id);
            if (root == null) {
                failures.add(new Failure.NotFound(id));
                continue;
            }
            ArrayDeque<Domain> queue = new ArrayDeque<>(List.of(root.domain()));
            while (!queue.isEmpty()) {
                Domain domain = queue.poll();
                moving.add(domain.id());
                queue.addAll(snapshot.children(domain.id()));
                changes.upsert(Objects.requireNonNull(snapshot.record(domain.id()))
                        .withDomain(domain.update(now, editor -> editor.place(target, world))));
            }
            if (root.domain().state().isInWorld()) {
                destination.intersecting(world, root.domain().shape()).stream()
                        .filter(other -> other.server().equals(target)).map(Domain::id).forEach(conflicts::add);
            }
        }
        conflicts.removeAll(moving);
        if (!conflicts.isEmpty()) {
            failures.add(new Failure.Overlap(conflicts.stream().distinct().toList()));
        }
        return failures.isEmpty() ? Result.ok(new DomainWriter.Plan<>(changes.build(),
                new HistoryEntry(roots.getFirst(), actor, "relocate", now), _ -> moving.size())) : Result.err(failures);
    }
}
