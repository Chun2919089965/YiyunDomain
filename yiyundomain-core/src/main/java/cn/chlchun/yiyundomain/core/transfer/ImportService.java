/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.transfer;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Delivery;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.HistoryEntry;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.ForeignDomain;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/// 从其他领地插件导入数据：试运行、分批导入、按批次撤销。
public final class ImportService {

    /// 每次提交包含多少块顶层领地。一批一个事务，写线程不会被长时间占用。
    private static final int BATCH_SIZE = 100;

    private final DomainService service;
    private final DomainWriter writer;

    public ImportService(DomainService service) {
        this.service = service;
        this.writer = service.writer();
    }

    /// 试运行：和正式导入走同一段转换代码，只是不提交。耗时较长，不要在主线程上调用。
    public ImportReport preview(ForeignData data, Instant now) {
        ImportReport.Builder report = new ImportReport.Builder(data);
        ImportConverter converter = new ImportConverter(data, service, "preview", report);
        converter.convert(converter.roots(), writer.snapshot(), now, ChangeSet.builder());
        return report.build();
    }

    /// 正式导入。中途失败时，已经提交的部分保留，可以用批次号撤销，也可以重新导入：已有的会跳过。
    ///
    /// @param batch 批次号
    public CompletableFuture<Result<ImportReport, List<Failure>>> run(Actor actor, ForeignData data, String batch) {
        ImportReport.Builder report = new ImportReport.Builder(data);
        ImportConverter converter = new ImportConverter(data, service, batch, report);
        List<ForeignDomain> roots = converter.roots();
        CompletableFuture<Result<Boolean, List<Failure>>> chain = CompletableFuture.completedFuture(Result.ok(true));
        for (int from = 0; from < roots.size(); from += BATCH_SIZE) {
            List<ForeignDomain> part = roots.subList(from, Math.min(roots.size(), from + BATCH_SIZE));
            chain = chain.thenCompose(done -> done.isOk() ? commit(actor, converter, part)
                    : CompletableFuture.completedFuture(done));
        }
        return chain.thenApply(done -> done.isOk() ? Result.ok(report.build()) : Result.err(done.error()));
    }

    private CompletableFuture<Result<Boolean, List<Failure>>> commit(Actor actor, ImportConverter converter,
                                                                    List<ForeignDomain> roots) {
        return writer.submit((snapshot, now) -> {
            ChangeSet.Builder changes = ChangeSet.builder();
            converter.convert(roots, snapshot, now, changes);
            return Result.ok(plan(actor, "import", now, changes.build()));
        });
    }

    /// 撤销一次导入：只删除这一批未变更的领地。
    ///
    /// 导入之后又在里面建了新子领地、或正在出租的整棵领地保留，数量通过返回值告诉管理员。
    public CompletableFuture<Result<Undone, List<Failure>>> undo(Actor actor, String batch) {
        return writer.submit((snapshot, now) -> {
            ChangeSet.Builder changes = ChangeSet.builder();
            int removed = 0;
            int kept = 0;
            for (DomainRecord record : snapshot.records()) {
                Domain domain = record.domain();
                if (!snapshot.isLocal(domain) || !isFrom(domain, batch)
                        || domain.parentId() != null && isFrom(snapshot.domain(domain.parentId()), batch)) {
                    continue;
                }
                List<Domain> tree = tree(snapshot, domain);
                if (tree.stream().allMatch(part -> isFrom(part, batch) && part.version() == 1
                        && !snapshot.isLeased(part.id()) && !Delivery.blocked(part))) {
                    tree.forEach(part -> changes.remove(part.id()));
                    removed += tree.size();
                } else {
                    kept += (int) tree.stream().filter(part -> isFrom(part, batch)).count();
                }
            }
            Undone undone = new Undone(removed, kept);
            return Result.ok(new DomainWriter.Plan<>(plan(actor, "import-undo", now, changes.build()).commit(), _ -> undone));
        });
    }

    /// 撤销的结果。
    public record Undone(int removed, int kept) {
    }

    /// 还留有领地的导入批次，和各自的领地数量。
    public SortedMap<String, Integer> batches() {
        SortedMap<String, Integer> batches = new TreeMap<>();
        DomainSnapshot snapshot = writer.snapshot();
        snapshot.records().stream().filter(record -> snapshot.isLocal(record.domain())).forEach(record -> record.domain().attachments()
                .get(ImportConverter.NAMESPACE, ImportConverter.BATCH)
                .ifPresent(batch -> batches.merge(batch, 1, Integer::sum)));
        return batches;
    }

    private static boolean isFrom(@Nullable Domain domain, String batch) {
        return domain != null && domain.attachments().get(ImportConverter.NAMESPACE, ImportConverter.BATCH)
                .filter(batch::equals).isPresent();
    }

    private static List<Domain> tree(DomainSnapshot snapshot, Domain root) {
        List<Domain> tree = new ArrayList<>(List.of(root));
        for (int i = 0; i < tree.size(); i++) {
            tree.addAll(snapshot.children(tree.get(i).id()));
        }
        return tree;
    }

    private static DomainWriter.Plan<Boolean> plan(Actor actor, String action, Instant now, ChangeSet changes) {
        DomainId subject = changes.upserts().stream().findFirst().map(record -> record.domain().id())
                .or(() -> changes.removals().stream().findFirst()).orElse(new DomainId(new UUID(0, 0)));
        return new DomainWriter.Plan<>(changes, new HistoryEntry(subject, actor, action, now), _ -> true);
    }
}
