package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.service.FlagCleanup;
import cn.chlchun.yiyundomain.core.service.FlagCleanup.Review;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.storage.Dialect;
import cn.chlchun.yiyundomain.storage.StorageDiagnostics;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;

public final class FlagMaintenance {
    private static final Duration LIFETIME = Duration.ofMinutes(10);
    private final YiyunDomainPlatform platform;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicReference<Preview> pending = new AtomicReference<>();
    private volatile List<String> namespaces = List.of();

    public record Report(Review review, int files, boolean shared, @Nullable Path backup, int retained) { }

    record Preview(Actor actor, Review review, FlagFiles files, Instant expires) {
        boolean accepts(Actor sender, @Nullable String namespace, Instant now) {
            return actor.equals(sender) && namespace != null && namespace.equals(review.namespace()) && now.isBefore(expires);
        }
    }

    public FlagMaintenance(YiyunDomainPlatform platform) { this.platform = platform; }

    public List<String> namespaces() { return namespaces; }

    public CompletableFuture<Result<Report, List<Failure>>> execute(Actor actor, @Nullable String namespace, boolean confirm) {
        if (!busy.compareAndSet(false, true)) { return failed("failure.busy"); }
        return platform.schedulers().query(() -> scan(actor, namespace, confirm)).thenCompose(task -> task)
                .whenComplete((_, _) -> busy.set(false)).toCompletableFuture();
    }

    private CompletableFuture<Result<Report, List<Failure>>> scan(Actor actor, @Nullable String namespace, boolean confirm)
            throws IOException, StoreException {
        Preview previous = pending.get();
        if (confirm && (previous == null || !previous.accepts(actor, namespace, Instant.now()))) {
            return failed("flag_cleanup.stale");
        }
        if (namespace != null) { pending.set(null); }
        var inventory = new StorageDiagnostics(platform.database()).flags();
        var snapshot = platform.snapshot();
        boolean shared = inventory.shared() || snapshot.server() != null;
        if (shared && confirm) { return failed("flag_cleanup.network"); }
        FlagFiles files = FlagFiles.read(platform.plugin().getDataPath(), snapshot.flags(), namespace);
        Set<FlagKey> known = new HashSet<>(inventory.keys());
        known.addAll(files.keys());
        Review review = FlagCleanup.inspect(snapshot, platform.writer().mailbox(), known, namespace);
        int count = files.configs().size();
        if (!confirm) {
            if (namespace == null) {
                namespaces = review.flags().keySet().stream().map(FlagKey::namespace).distinct().toList();
            } else if (!shared && !review.flags().isEmpty()) {
                Instant expires = Instant.now().plus(LIFETIME);
                pending.set(new Preview(actor, review, files, expires));
                platform.schedulers().asyncLater(LIFETIME, () -> pending.updateAndGet(current ->
                        current != null && current.expires().equals(expires) ? null : current));
            }
            return CompletableFuture.completedFuture(Result.ok(new Report(review, count, shared, null, 0)));
        }
        if (previous == null || !previous.review().equals(review) || !previous.files().equals(files)) {
            return failed("flag_cleanup.stale");
        }
        Path backup;
        try {
            backup = files.backup(review);
            if (inventory.dialect() == Dialect.SQLITE) {
                platform.database().backup(backup.resolve("data.db"));
            }
        } catch (IOException | StoreException failure) {
            platform.plugin().getSLF4JLogger().error("失效权限备份失败", failure);
            return failed("flag_cleanup.backup_failed");
        }
        if (!previous.accepts(actor, namespace, Instant.now())) { return failed("flag_cleanup.stale"); }
        return FlagCleanup.clean(platform.writer(), actor, review).thenApplyAsync(result -> result.map(_ -> {
            int retained = files.removeUnchanged();
            namespaces = namespaces.stream().filter(name -> !name.equals(namespace)).toList();
            platform.plugin().getSLF4JLogger().info("{} 清理了 {} 的 {} 项失效权限，备份：{}", actor.name(), namespace,
                    review.flags().size(), backup);
            return new Report(review, count, false, backup, retained);
        }), platform.schedulers()::executeIo);
    }

    private static CompletableFuture<Result<Report, List<Failure>>> failed(String reason) {
        return CompletableFuture.completedFuture(Result.err(List.of(new Failure.InvalidRequest("yiyundomain." + reason))));
    }
}
