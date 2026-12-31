package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.paper.config.MainConfig.AuditSection;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class OperationsJournal {
    static final String PENDING = "data/recovery/pending";
    private final Path logs;
    private final Path pending;
    private final Supplier<AuditSection> settings;
    private final Object archives = new Object();
    private final Executor executor;
    private final ArrayDeque<Entry> queued = new ArrayDeque<>();

    private record Entry(Instant at, String actor, String action, String result) { }

    public OperationsJournal(Path data, Executor executor) {
        this(data, executor, () -> new AuditSection(false, 30, true, ""));
    }

    public OperationsJournal(Path data, Executor executor, Supplier<AuditSection> settings) {
        logs = data.resolve("data/logs");
        pending = data.resolve(PENDING);
        this.settings = settings;
        this.executor = executor;
    }

    static Path checked(Path directory) throws IOException {
        if (Files.isSymbolicLink(directory.getParent()) || Files.isSymbolicLink(directory)) {
            throw new IOException("运维目录不能是链接：" + directory);
        }
        return directory;
    }

    public LocalDate today() { return LocalDate.now(settings.get().zone()); }

    private static String token(String input) {
        return input.substring(0, Math.min(input.length(), 128)).replaceAll("[^a-zA-Z0-9_:@.+/-]", "_");
    }

    public void record(String actor, String action, String result) {
        synchronized (queued) {
            queued.addLast(new Entry(Instant.now(), actor, action, result));
            if (queued.size() > 1) { return; }
        }
        try { executor.execute(this::drain); }
        catch (java.util.concurrent.RejectedExecutionException stopping) { drain(); }
    }

    private void drain() {
        Entry entry;
        synchronized (queued) { entry = queued.getFirst(); }
        while (entry != null) {
            try { append(entry.at(), entry.actor(), entry.action(), entry.result()); }
            catch (IOException | RuntimeException failure) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.ERROR, "无法记录管理员审计", failure);
            }
            synchronized (queued) {
                queued.removeFirst();
                entry = queued.peekFirst();
            }
        }
    }

    private synchronized void append(Instant at, String actor, String action, String result) throws IOException {
        var local = at.atZone(settings.get().zone()).toOffsetDateTime();
        Path file = Files.createDirectories(checked(logs)).resolve("audit-" + local.toLocalDate() + ".log");
        Files.writeString(file, local + " " + token(actor) + " " + token(action) + " " + token(result) + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
    }

    public List<String> recent(LocalDate date, String filter) throws IOException {
        synchronized (archives) { return read(date, filter); }
    }

    private List<String> read(LocalDate date, String filter) throws IOException {
        var found = new ArrayDeque<String>();
        for (String suffix : List.of(".log.gz", ".log")) {
            Path file = checked(logs).resolve("audit-" + date + suffix);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { continue; }
            try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
                 var reader = new BufferedReader(new InputStreamReader(suffix.endsWith("gz") ? new GZIPInputStream(input) : input, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.contains(filter)) { continue; }
                    if (found.size() == 50) { found.removeLast(); }
                    found.addFirst(line);
                }
            }
        }
        return List.copyOf(found);
    }

    public void maintain() throws IOException {
        synchronized (archives) { rotate(); }
    }

    private void rotate() throws IOException {
        if (Files.notExists(checked(logs))) { return; }
        var policy = settings.get();
        LocalDate today = LocalDate.now(policy.zone());
        try (var files = Files.list(logs)) {
            for (Path file : files.toList()) {
                if (!policy.equals(settings.get())) { return; }
                String name = file.getFileName().toString();
                if (!name.matches("audit-\\d{4}-\\d{2}-\\d{2}\\.log(?:\\.gz)?") || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { continue; }
                LocalDate date;
                try { date = LocalDate.parse(name.substring(6, 16)); }
                catch (java.time.DateTimeException invalid) { continue; }
                if (!date.isBefore(today)) { continue; }
                if (policy.retentionDays() > 0 && !date.isAfter(today.minusDays(policy.retentionDays()))) {
                    synchronized (this) { Files.delete(file); }
                } else if (policy.compress() && name.endsWith(".log")) {
                    compress(file);
                }
            }
        }
    }

    private void compress(Path file) throws IOException {
        Path archive = file.resolveSibling(file.getFileName() + ".gz");
        if (Files.exists(archive, LinkOption.NOFOLLOW_LINKS)) { return; }
        Path temporary = Files.createTempFile(logs, ".audit-", ".tmp");
        try {
            long copied;
            try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
                 var output = new GZIPOutputStream(Files.newOutputStream(temporary))) {
                copied = input.transferTo(output);
            }
            synchronized (this) {
                if (Files.size(file) != copied) { return; }
                Files.move(temporary, archive);
                Files.delete(file);
            }
        } finally { Files.deleteIfExists(temporary); }
    }

    public synchronized void lock(UUID operation) {
        try {
            Path file = Files.createDirectories(checked(pending)).resolve(operation + ".lock");
            if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                Files.writeString(file, Instant.now().toString(), StandardOpenOption.CREATE_NEW, StandardOpenOption.SYNC);
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    public synchronized List<String> pending() throws IOException {
        if (Files.notExists(checked(pending), LinkOption.NOFOLLOW_LINKS)) { return List.of(); }
        try (var files = Files.list(pending)) {
            return files.map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".lock"))
                    .map(name -> name.substring(0, name.length() - 5)).sorted(Comparator.naturalOrder()).toList();
        }
    }

    public synchronized void acknowledge(UUID operation, String evidence) throws IOException {
        if (!evidence.matches("[a-zA-Z0-9_./:-]{3,96}")) { throw new IOException("凭证编号格式无效"); }
        Path lock = checked(pending).resolve(operation + ".lock");
        if (!Files.isRegularFile(lock, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("故障锁不存在"); }
        Path reviewed = Files.createDirectories(checked(pending.resolveSibling("reviewed")));
        append(Instant.now(), "console", "finance.ack." + operation, evidence);
        Files.move(lock, reviewed.resolve(operation + ".reviewed"));
    }
}
