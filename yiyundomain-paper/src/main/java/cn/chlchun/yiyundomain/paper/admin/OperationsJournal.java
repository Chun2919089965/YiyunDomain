package cn.chlchun.yiyundomain.paper.admin;

import java.io.IOException;
import java.io.UncheckedIOException;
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

public final class OperationsJournal {
    private final Path directory;
    private final Executor executor;
    private final ArrayDeque<Entry> queued = new ArrayDeque<>();

    private record Entry(Instant at, String actor, String action, String result) { }

    public OperationsJournal(Path data, Executor executor) {
        directory = data.resolve("operations");
        this.executor = executor;
    }

    private Path root() throws IOException {
        if (Files.isSymbolicLink(directory)) { throw new IOException("运维目录不能是链接"); }
        return Files.createDirectories(directory);
    }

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
        LocalDate date = at.atOffset(java.time.ZoneOffset.UTC).toLocalDate();
        Files.writeString(root().resolve("audit-" + date + ".log"), at + " " + token(actor) + " " + token(action) + " " + token(result) + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
    }

    public List<String> recent(LocalDate date, String filter) throws IOException {
        Path file = root().resolve("audit-" + date + ".log");
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { return List.of(); }
        var found = new ArrayDeque<String>();
        try (var lines = Files.lines(file)) {
            lines.filter(line -> line.contains(filter)).forEach(line -> {
                if (found.size() == 50) { found.removeLast(); }
                found.addFirst(line);
            });
        }
        return List.copyOf(found);
    }

    public synchronized void lock(UUID operation) {
        try {
            Path file = root().resolve(operation + ".lock");
            if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                Files.writeString(file, Instant.now().toString(), StandardOpenOption.CREATE_NEW, StandardOpenOption.SYNC);
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    public synchronized List<String> pending() throws IOException {
        try (var files = Files.list(root())) {
            return files.map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".lock"))
                    .map(name -> name.substring(0, name.length() - 5)).sorted(Comparator.naturalOrder()).toList();
        }
    }

    public synchronized void acknowledge(UUID operation, String evidence) throws IOException {
        if (!evidence.matches("[a-zA-Z0-9_./:-]{3,96}")) { throw new IOException("凭证编号格式无效"); }
        Path lock = root().resolve(operation + ".lock");
        if (!Files.isRegularFile(lock, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("故障锁不存在"); }
        append(Instant.now(), "console", "finance.ack." + operation, evidence);
        Files.move(lock, lock.resolveSibling(operation + ".reviewed"));
    }
}
