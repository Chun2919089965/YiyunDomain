package cn.chlchun.yiyundomain.paper.admin;

import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.paper.config.BackupPolicy;
import cn.chlchun.yiyundomain.storage.Database;
import cn.chlchun.yiyundomain.storage.DatabaseSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackupArchiveTest {
    @Test
    void newestBackupWithinADayIsNotChosenByRandomUuid(@TempDir Path root) throws Exception {
        Path folder = Files.createDirectories(root.resolve("data/backups"));
        Path first = Files.createFile(folder.resolve("manual-2026-12-29-ffffffff-ffff-ffff-ffff-ffffffffffff.zip"));
        Path last = Files.createFile(folder.resolve("daily-2026-12-29-00000000-0000-0000-0000-000000000000.zip"));
        Files.setLastModifiedTime(first, java.nio.file.attribute.FileTime.fromMillis(10000));
        Files.setLastModifiedTime(last, java.nio.file.attribute.FileTime.fromMillis(20000));
        try (var database = Database.open(DatabaseSettings.sqlite(root.resolve("data.db")))) {
            assertEquals(last.getFileName().toString(), new BackupArchive(root, database, "test").list().getFirst());
        }
    }

    @Test
    void invalidArchivePathsAndOversizedSettingsLeaveNoStagingDirectory(@TempDir Path root) throws Exception {
        Path directory = Files.createDirectories(root.resolve("data/backups"));
        try (var database = Database.open(DatabaseSettings.sqlite(root.resolve("data.db")))) {
            var archive = new BackupArchive(root, database, "test");
            for (String entry : java.util.List.of("../outside.yml", "ui/../../outside.yml", "large.yml")) {
                String file = "manual-2026-12-28-" + java.util.UUID.randomUUID() + ".zip";
                try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(directory.resolve(file)))) {
                    zip.putNextEntry(new java.util.zip.ZipEntry("manifest.properties"));
                    zip.closeEntry();
                    zip.putNextEntry(new java.util.zip.ZipEntry(entry));
                    if (entry.equals("large.yml")) { zip.write(new byte[16_777_217]); }
                    zip.closeEntry();
                }
                assertThrows(IOException.class, () -> archive.inspect(file, true));
            }
            assertFalse(Files.exists(directory.resolve("outside.yml")));
            try (var files = Files.list(directory)) { assertFalse(files.anyMatch(Files::isDirectory)); }
        }
    }

    @Test
    void refusesOldDatabaseAndIncidentPathsWithoutStagingOrChangingLiveData(@TempDir Path root) throws Exception {
        var journal = new OperationsJournal(root, Runnable::run);
        var pending = java.util.UUID.randomUUID();
        journal.lock(pending);
        var policy = new BackupPolicy(true, "04:00", 1, 0, 0, false);
        Path directory = root.resolve("data/backups");
        try (var database = Database.open(DatabaseSettings.sqlite(root.resolve("data/data.db")))) {
            var archive = new BackupArchive(root, database, "test");
            for (var entry : java.util.Map.of("data/data.db", "data.db",
                    OperationsJournal.PENDING + "/" + pending + ".lock", "operations/" + pending + ".lock").entrySet()) {
                String current = archive.create(policy, java.time.LocalDate.now(), false);
                String name = "manual-2026-12-28-" + java.util.UUID.randomUUID() + ".zip";
                try (var input = new java.util.zip.ZipInputStream(Files.newInputStream(directory.resolve(current)));
                     var output = new java.util.zip.ZipOutputStream(Files.newOutputStream(directory.resolve(name)))) {
                    for (var file = input.getNextEntry(); file != null; file = input.getNextEntry()) {
                        output.putNextEntry(new java.util.zip.ZipEntry(file.getName().replace(entry.getKey(), entry.getValue())));
                        if (file.getName().equals("manifest.properties")) {
                            var encoding = java.nio.charset.StandardCharsets.ISO_8859_1;
                            String manifest = new String(input.readAllBytes(), encoding);
                            output.write(manifest.replace(entry.getKey(), entry.getValue()).getBytes(encoding));
                        } else { input.transferTo(output); }
                        output.closeEntry();
                    }
                }
                var error = assertThrows(IOException.class, () -> archive.inspect(name, true));
                assertEquals("无效文件路径", error.getMessage());
            }
            assertEquals(java.util.List.of(pending.toString()), journal.pending());
            try (var files = Files.list(directory)) { assertFalse(files.anyMatch(Files::isDirectory)); }
        }
    }

    @Test
    void stagedRestoreKeepsFinancialLocksEvenWithoutSettingsAndDoesNotTouchLiveLocks(@TempDir Path root) throws Exception {
        var journal = new OperationsJournal(root, Runnable::run);
        var pending = java.util.UUID.randomUUID();
        journal.lock(pending);
        Files.writeString(root.resolve("config.yml"), "private: true");
        try (var database = Database.open(DatabaseSettings.sqlite(root.resolve("data.db")))) {
            var archive = new BackupArchive(root, database, "test");
            String name = archive.create(new BackupPolicy(true, "04:00", 1, 0, 0, false), java.time.LocalDate.now(), false);
            journal.lock(java.util.UUID.randomUUID());
            String description = archive.inspect(name, true);
            Path restored = root.resolve("data/backups").resolve(description.substring(description.lastIndexOf(' ') + 1));
            assertEquals(java.util.List.of(pending.toString()), new OperationsJournal(restored, Runnable::run).pending());
            assertEquals(2, journal.pending().size());
            assertFalse(Files.exists(restored.resolve("config.yml")));
        }
    }

    @Test
    void verifiesRestoresAndRotatesOnlyScheduledBackups(@TempDir Path root) throws Exception {
        var policy = new BackupPolicy(true, "04:00", 1, 0, 0, true);
        var now = LocalDateTime.of(2026, 12, 28, 4, 0);
        Files.writeString(root.resolve("config.yml"), "language: en_US");
        try (var database = Database.open(DatabaseSettings.sqlite(root.resolve("data.db")))) {
            var archive = new BackupArchive(root, database, "test");
            archive.scheduled(policy, now.minusMinutes(1));
            assertTrue(archive.list().isEmpty());
            archive.scheduled(policy, now);
            new BackupArchive(root, database, "test").scheduled(policy, now.plusMinutes(1));
            assertEquals(1, archive.list().size());
            String manual = archive.create(policy, now.toLocalDate(), false);
            archive.scheduled(policy, now.plusDays(1));
            assertEquals(2, archive.list().size());
            String description = archive.inspect(manual, true);
            Path restored = root.resolve("data/backups").resolve(description.substring(description.lastIndexOf(' ') + 1));
            assertEquals("language: en_US", Files.readString(restored.resolve("config.yml")));
            assertEquals(1, Database.verifyBackup(restored.resolve("data/data.db")));
            assertThrows(IOException.class, () -> archive.inspect("../data.db", false));
            Files.writeString(root.resolve("data/backups").resolve(manual), "broken");
            assertThrows(IOException.class, () -> archive.inspect(manual, true));
        }
    }
}
