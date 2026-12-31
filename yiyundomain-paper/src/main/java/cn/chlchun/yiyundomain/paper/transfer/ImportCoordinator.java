package cn.chlchun.yiyundomain.paper.transfer;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.transfer.ForeignData;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.TargetWorld;
import cn.chlchun.yiyundomain.core.transfer.ImportReport;
import cn.chlchun.yiyundomain.core.transfer.ImportService;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.storage.DominionDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.jspecify.annotations.Nullable;

public final class ImportCoordinator {
    private static final DateTimeFormatter BATCH = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault());
    private static final Duration PREVIEW_LIFETIME = Duration.ofMinutes(15);
    private final YiyunDomainPlatform platform;
    private final ImportService service;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicReference<Preview> preview = new AtomicReference<>();

    public enum Source {
        DOMINION("Dominion", "dom"), RESIDENCE("Residence", "res");

        public final String plugin;
        public final String alias;

        Source(String plugin, String alias) {
            this.plugin = plugin;
            this.alias = alias;
        }

        public String command() { return plugin.toLowerCase(Locale.ROOT); }
    }

    record Preview(Source source, Actor actor, ForeignData data, ImportReport report, Instant expiresAt) {
        boolean accepts(Source requested, Actor sender, Instant now) {
            return source == requested && actor.equals(sender) && now.isBefore(expiresAt);
        }
    }

    public ImportCoordinator(YiyunDomainPlatform platform) {
        this.platform = platform;
        this.service = new ImportService(platform.service());
    }

    public interface Listener {
        void missing(Path directory);
        void busy();
        void stale();
        void failed(String reason);
        void previewed(ImportReport result, Path report);
        void imported(ImportReport result, Path report, String batch);
    }

    public void execute(Source source, Actor actor, boolean confirm, Listener listener) {
        Map<String, TargetWorld> loaded = new HashMap<>();
        platform.plugin().getServer().getWorlds().forEach(world -> loaded.put(world.getName(), new TargetWorld(world.getUID(),
                new WorldBounds(world.getMinHeight(), world.getMaxHeight() - 1))));
        if (!running.compareAndSet(false, true)) { listener.busy(); return; }
        platform.schedulers().io("导入领地", () -> {
            boolean submitted = false;
            try {
                Preview pending = confirm ? preview.get() : null;
                if (confirm && (pending == null || !pending.accepts(source, actor, Instant.now()))) {
                    listener.stale();
                    return;
                }
                preview.set(null);
                Path directory = platform.plugin().getDataPath().resolveSibling(source.plugin);
                Path input = directory.resolve(source == Source.RESIDENCE ? "Save/Worlds" : "config.yml");
                if (!Files.exists(input)) { listener.missing(input); return; }
                Path output = platform.plugin().getDataPath().resolve("data/import").resolve(source.command());
                Map<String, TargetWorld> worlds = ImportFiles.worlds(loaded, output.resolve("mapping.yml"), source == Source.RESIDENCE);
                ForeignData data = read(source, directory, worlds);
                if (pending != null && !data.equals(pending.data())) { listener.stale(); return; }
                ImportReport report = service.preview(data, Instant.now());
                if (pending == null) {
                    Path file = write(output, "preview", report);
                    if (report.domains() > 0) {
                        Instant expiresAt = Instant.now().plus(PREVIEW_LIFETIME);
                        preview.set(new Preview(source, actor, data, report, expiresAt));
                        platform.schedulers().asyncLater(PREVIEW_LIFETIME, () -> preview.updateAndGet(current ->
                                current != null && current.expiresAt().equals(expiresAt) ? null : current));
                    }
                    listener.previewed(report, file);
                    return;
                }
                if (!report.equals(pending.report()) || !Instant.now().isBefore(pending.expiresAt())) {
                    listener.stale();
                    return;
                }
                String batch = source.alias + "-" + BATCH.format(Instant.now()) + "-" + UUID.randomUUID().toString().substring(0, 8);
                platform.beforeBulkWrite();
                service.run(actor, data, batch).whenCompleteAsync((result, error) -> {
                    try {
                        if (error != null || !result.isOk()) {
                            platform.plugin().getSLF4JLogger().error("导入没有完成，批次 {}：{}", batch,
                                    error == null ? result.error() : error.getMessage(), error);
                            listener.failed(batch);
                            return;
                        }
                        ImportReport done = result.value();
                        platform.sessions().adopt(data.players().stream().filter(player -> done.owners().contains(player.id())).toList());
                        listener.imported(done, write(output, batch, done), batch);
                    } catch (IOException | StoreException | RuntimeException failure) {
                        platform.plugin().getSLF4JLogger().error("领地已写入，无法完成批次 {} 的资料或报告", batch, failure);
                        listener.failed(batch);
                    } finally {
                        running.set(false);
                    }
                }, platform.schedulers()::executeIo);
                submitted = true;
            } catch (IOException | ConfigException | StoreException | RuntimeException failure) {
                platform.plugin().getSLF4JLogger().error("从 {} 导入失败", source.plugin, failure);
                listener.failed(String.valueOf(failure.getMessage()));
            } finally {
                if (!submitted) { running.set(false); }
            }
        });
    }

    private static ForeignData read(Source source, Path directory, Map<String, TargetWorld> worlds)
            throws IOException, ConfigException, StoreException {
        if (source == Source.RESIDENCE) { return ResidenceFiles.read(directory, worlds); }
        DominionFiles files = DominionFiles.load(directory);
        try (DominionDatabase database = DominionDatabase.open(files.database())) {
            return database.read(files.serverId(), worlds::get);
        }
    }

    public @Nullable CompletableFuture<Result<ImportService.Undone, List<Failure>>> undo(Actor actor, String batch) {
        if (!running.compareAndSet(false, true)) { return null; }
        preview.set(null);
        return platform.schedulers().query(() -> {
            platform.beforeBulkWrite();
            return batch;
        }).toCompletableFuture().thenCompose(checked -> service.undo(actor, checked)).whenComplete((_, _) -> running.set(false));
    }

    public SortedMap<String, Integer> batches() { return service.batches(); }

    private Path write(Path output, String name, ImportReport report) throws IOException {
        StringBuilder content = new StringBuilder();
        Consumer<Component> line = component -> content.append(PlainTextComponentSerializer.plainText()
                .serialize(platform.messages().render(platform.plugin().getServer().getConsoleSender(), component))).append('\n');
        line.accept(text("import.summary", counts(report)));
        line.accept(text("import.scope"));
        report.issues().forEach(issue -> line.accept(text("import.issue." + issue.kind().name().toLowerCase(Locale.ROOT),
                arg("name", issue.subject()), arg("detail", issue.detail()))));
        Files.createDirectories(output);
        return Files.writeString(output.resolve("report-" + name + ".txt"), content);
    }

    public static ComponentLike[] counts(ImportReport report) {
        return new ComponentLike[] {arg("domains", report.domains()), arg("children", report.children()),
                arg("regions", report.regions()), arg("owners", report.owners().size()), arg("skipped", report.skipped()),
                arg("existing", report.existing()), arg("warnings", report.issues().size() - report.skipped())};
    }
}
