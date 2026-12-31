package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.paper.config.BackupPolicy;
import cn.chlchun.yiyundomain.storage.Database;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.WeekFields;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class BackupArchive {
    private static final String INCIDENT = OperationsJournal.PENDING + "/[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\.lock";
    private static final String DATABASE = "data/data.db";
    private static final String NAME = "(?:daily|manual)-[0-9]{4}-[0-9]{2}-[0-9]{2}-[a-f0-9-]{36}\\.zip";
    private final Path data;
    private final Path directory;
    private final Database database;
    private final String build;
    private final AtomicBoolean busy = new AtomicBoolean();
    private LocalDate last;

    public BackupArchive(Path data, Database database, String build) {
        this.data = data;
        this.directory = data.resolve("data/backups");
        this.database = database;
        this.build = build;
    }

    public List<String> list() throws IOException {
        if (Files.isSymbolicLink(directory)) { throw new IOException("备份路径不能是链接"); }
        if (Files.notExists(directory)) { return List.of(); }
        record Archive(String name, String day, java.nio.file.attribute.FileTime modified) { }
        var archives = new java.util.ArrayList<Archive>();
        try (var files = Files.list(directory)) {
            for (var file : files.toList()) {
                var name = file.getFileName().toString();
                if (!name.matches(NAME) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { continue; }
                int start = name.indexOf('-') + 1;
                archives.add(new Archive(name, name.substring(start, start + 10), Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS)));
            }
        }
        return archives.stream().sorted(Comparator.comparing(Archive::day).thenComparing(Archive::modified)
                .thenComparing(Archive::name).reversed()).map(Archive::name).toList();
    }

    public synchronized String scheduled(BackupPolicy policy, LocalDateTime now) throws IOException, StoreException {
        LocalDate today = now.toLocalDate();
        if (!policy.enabled() || today.equals(last) || now.toLocalTime().isBefore(LocalTime.parse(policy.daily()))) { return ""; }
        String created = "";
        if (list().stream().noneMatch(name -> name.startsWith("daily-" + today + "-"))) {
            created = create(policy, today, true);
        }
        last = today;
        for (String name : expired(list(), policy)) { Files.deleteIfExists(directory.resolve(name)); }
        return created;
    }

    static List<String> expired(List<String> newestFirst, BackupPolicy policy) {
        Set<LocalDate> days = new HashSet<>();
        Set<LocalDate> weeks = new HashSet<>();
        Set<YearMonth> months = new HashSet<>();
        return newestFirst.stream().filter(name -> name.startsWith("daily-"))
                .filter(name -> {
                    LocalDate date = LocalDate.parse(name.substring(6, 16));
                    boolean keep = days.size() < policy.keepDaily() && days.add(date);
                    keep |= weeks.size() < policy.keepWeekly() && weeks.add(date.with(WeekFields.ISO.dayOfWeek(), 1));
                    keep |= months.size() < policy.keepMonthly() && months.add(YearMonth.from(date));
                    return !keep;
                }).toList();
    }

    public String create(BackupPolicy policy, LocalDate date, boolean scheduled) throws IOException, StoreException {
        if (!busy.compareAndSet(false, true)) { throw new IOException("备份任务正在运行"); }
        try {
            if (Files.isSymbolicLink(directory)) { throw new IOException("备份路径不能是链接"); }
            Files.createDirectories(directory);
            String name = (scheduled ? "daily-" : "manual-") + date + "-" + UUID.randomUUID() + ".zip";
            Path snapshot = directory.resolve(name + ".db.tmp");
            Path pending = Files.createTempFile(directory, ".archive-", ".tmp");
            try {
                database.backup(snapshot);
                Properties manifest = new Properties();
                manifest.setProperty("build", build);
                manifest.setProperty("created", java.time.Instant.now().toString());
                manifest.setProperty("source", scheduled ? "daily" : "manual");
                manifest.setProperty("schema", Integer.toString(Database.verifyBackup(snapshot)));
                try (var output = new ZipOutputStream(Files.newOutputStream(pending))) {
                    add(output, manifest, DATABASE, snapshot);
                    Path operations = OperationsJournal.checked(data.resolve(OperationsJournal.PENDING));
                    if (!Files.notExists(operations, LinkOption.NOFOLLOW_LINKS)) {
                        if (!Files.isDirectory(operations, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("无效运维目录"); }
                        try (var files = Files.list(operations)) {
                            for (Path lock : files.filter(path -> path.getFileName().toString().endsWith(".lock")).toList()) {
                                String entry = OperationsJournal.PENDING + "/" + lock.getFileName();
                                if (!entry.matches(INCIDENT)) { throw new IOException("未知故障锁"); }
                                add(output, manifest, entry, lock);
                            }
                        }
                    }
                    if (policy.includeSettings()) {
                        try (var files = Files.walk(data, 1)) {
                            for (Path file : files.filter(file -> file.toString().endsWith(".yml")).toList()) {
                                add(output, manifest, file.getFileName().toString(), file);
                            }
                        }
                    }
                    for (String folder : List.of("advanced", "rules", "lang", "ui")) {
                        if (!(folder.equals("ui") ? policy.interfaces() : folder.equals("lang") ? policy.languages() : policy.includeSettings())) { continue; }
                        Path root = data.resolve(folder);
                        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) { continue; }
                        try (var files = Files.walk(root)) {
                            for (Path file : files.filter(path -> path.toString().endsWith(".yml") || path.toString().endsWith(".properties")).toList()) {
                                add(output, manifest, data.relativize(file).toString().replace('\\', '/'), file);
                            }
                        }
                    }
                    output.putNextEntry(new ZipEntry("manifest.properties"));
                    manifest.store(output, null);
                    output.closeEntry();
                }
                verify(pending, false);
                Files.move(pending, directory.resolve(name));
                return name;
            } finally {
                Files.deleteIfExists(snapshot);
                Files.deleteIfExists(pending);
            }
        } finally { busy.set(false); }
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }

    private static void add(ZipOutputStream output, Properties manifest, String name, Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { throw new IOException("非普通配置文件：" + name); }
        output.putNextEntry(new ZipEntry(name));
        try (var input = new DigestInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), digest())) {
            input.transferTo(output);
            manifest.setProperty("sha256." + name, HexFormat.of().formatHex(input.getMessageDigest().digest()));
        }
        output.closeEntry();
    }

    public String inspect(String name, boolean stage) throws IOException, StoreException {
        if (!busy.compareAndSet(false, true)) { throw new IOException("备份任务正在运行"); }
        try {
            if (!name.matches(NAME) || !list().contains(name)) { throw new IOException("未知备份"); }
            return verify(directory.resolve(name), stage);
        } finally { busy.set(false); }
    }

    private String verify(Path file, boolean stage) throws IOException, StoreException {
        Path work = Files.createTempDirectory(directory, "restore-");
        boolean keep = false;
        try (var archive = new ZipFile(file.toFile())) {
            if (Files.getFileStore(work).supportsFileAttributeView(PosixFileAttributeView.class)) {
                Files.setPosixFilePermissions(work, PosixFilePermissions.fromString("rwx------"));
            }
            Properties manifest = new Properties();
            var metadata = archive.getEntry("manifest.properties");
            if (metadata == null || metadata.getSize() < 0 || metadata.getSize() > 4_194_304L || archive.size() > 10_000) {
                throw new IOException("无效清单或文件数超过上限");
            }
            try (var input = archive.getInputStream(metadata)) {
                byte[] bytes = input.readNBytes((int) metadata.getSize() + 1);
                if (bytes.length != metadata.getSize()) { throw new IOException("清单长度不符"); }
                manifest.load(new java.io.ByteArrayInputStream(bytes));
            }
            var names = new HashSet<String>();
            long remaining = Files.getFileStore(work).getUsableSpace() - 67_108_864L;
            int count = 0;
            for (ZipEntry entry : archive.stream().toList()) {
                String name = entry.getName();
                if (!names.add(name) || entry.isDirectory()) { throw new IOException("重复或无效的文件"); }
                if (name.equals("manifest.properties")) { continue; }
                boolean databaseEntry = name.equals(DATABASE);
                if (name.contains("\\") || name.contains(":") || name.contains("..") || name.startsWith("/") || name.contains("//")
                        || name.startsWith("./") || name.contains("/./") || name.length() > 512 || name.chars().anyMatch(Character::isISOControl)
                        || !(databaseEntry || name.endsWith(".yml") || name.endsWith(".properties") || name.matches(INCIDENT))) {
                    throw new IOException("无效文件路径");
                }
                Path target = work.resolve(name).normalize();
                if (!target.startsWith(work) || entry.getSize() < 0 || entry.getSize() > remaining
                        || !databaseEntry && entry.getSize() > 16_777_216L) {
                    throw new IOException("备份大小或路径无效");
                }
                remaining -= entry.getSize();
                Files.createDirectories(target.getParent());
                try (var input = new DigestInputStream(archive.getInputStream(entry), digest());
                     var output = Files.newOutputStream(target, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                    byte[] buffer = new byte[65536];
                    long left = entry.getSize();
                    while (left > 0) {
                        int size = input.read(buffer, 0, (int) Math.min(buffer.length, left));
                        if (size < 0) { throw new IOException("文件被截断"); }
                        output.write(buffer, 0, size);
                        left -= size;
                    }
                    if (input.read() != -1 || !HexFormat.of().formatHex(input.getMessageDigest().digest())
                            .equals(manifest.getProperty("sha256." + name))) { throw new IOException("文件校验失败：" + name); }
                }
                count++;
            }
            if (!names.contains(DATABASE) || manifest.stringPropertyNames().stream().filter(key -> key.startsWith("sha256.")).count() != count
                    || !Integer.toString(Database.verifyBackup(work.resolve(DATABASE))).equals(manifest.getProperty("schema"))) {
                throw new IOException("清单与备份不符");
            }
            keep = stage;
            return manifest.getProperty("build") + " / V" + manifest.getProperty("schema") + " / " + manifest.getProperty("created")
                    + (stage ? " / " + work.getFileName() : "");
        } finally {
            if (!keep) {
                try (var files = Files.walk(work)) {
                    for (Path path : files.sorted(Comparator.reverseOrder()).toList()) { Files.deleteIfExists(path); }
                }
            }
        }
    }
}
