package cn.chlchun.yiyundomain.paper.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.Baseline;
import cn.chlchun.yiyundomain.paper.admin.OperationsJournal;
import cn.chlchun.yiyundomain.paper.session.AccessSettings;
import cn.chlchun.yiyundomain.storage.Database;
import cn.chlchun.yiyundomain.storage.DatabaseSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataLayoutTest {
    @TempDir Path root;

    private void prepare() throws Exception { DataLayout.prepare(root, getClass().getClassLoader()); }

    private void write(String name, String text) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @Test void newInstallDoesNotCreateUnusedDirectoriesOrBypassTheBaseline() throws Exception {
        prepare();
        prepare();
        assertTrue(Files.isRegularFile(root.resolve("data/baseline.txt")));
        var journal = new OperationsJournal(root, Runnable::run);
        assertTrue(journal.pending().isEmpty());
        assertTrue(journal.recent(journal.today(), "").isEmpty());
        try (var files = Files.list(root.resolve("data"))) { assertEquals(1, files.count()); }
        write("data.db", "old");
        assertThrows(IOException.class, this::prepare);
    }

    @Test void refusesPreviousV1WithoutTouchingDatabaseSettingsOrIncidents() throws Exception {
        Baseline.verify(root);
        write("storage.yml", "database: {type: SQLITE}\n");
        try (var database = Database.open(DatabaseSettings.sqlite(root.resolve("data.db")));
             var connection = database.shared().getConnection(); var query = connection.createStatement()) {
            query.execute("CREATE TABLE yiyundomain_test_saved AS SELECT 42 AS value");
        }
        byte[] original = Files.readAllBytes(root.resolve("data.db"));
        String lock = "operations/" + UUID.randomUUID() + ".lock";
        write(lock, "incident");
        write("config.yml", "language: en_US\n");
        write("backup.yml", "enabled: false\n");
        assertTrue(assertThrows(IOException.class, this::prepare).getMessage().contains("data/baseline.txt"));
        assertFalse(Files.exists(root.resolve("data")));
        assertTrue(Files.isRegularFile(root.resolve("baseline.txt")));
        assertEquals("incident", Files.readString(root.resolve(lock)));
        assertEquals("language: en_US\n", Files.readString(root.resolve("config.yml")));
        assertEquals("enabled: false\n", Files.readString(root.resolve("backup.yml")));
        org.junit.jupiter.api.Assertions.assertArrayEquals(original, Files.readAllBytes(root.resolve("data.db")));
    }

    @Test void refusesUnmarkedOrMixedLayoutsWithoutWritingDefaults() throws Exception {
        write("config.yml", "language: en_US");
        assertThrows(IOException.class, this::prepare);
        assertFalse(Files.exists(root.resolve("data")));
        assertFalse(Files.exists(root.resolve("baseline.txt")));
        Baseline.verify(root.resolve("data"));
        for (String name : List.of("updates.yml", "access.yml", "backup.yml", "presentation.yml", "flags", "operations",
                "data.db-wal", ".layout-pending", ".config-upgrade-pending")) {
            write(name, "keep");
            assertThrows(IOException.class, this::prepare, name);
            assertEquals("keep", Files.readString(root.resolve(name)));
            Files.delete(root.resolve(name));
        }
        assertFalse(Files.exists(root.resolve("storage.yml")));
        assertFalse(Files.exists(root.resolve("data/data.db")));
    }

    @Test void missingOrEmptyLiveDatabaseNeverStartsAnEmptySqliteStore() throws Exception {
        prepare();
        write("storage.yml", "database: {type: MYSQL}");
        write("data/cache/config/config.yml", "language: en_US");
        prepare();
        write("storage.yml", "database: {type: SQLITE}");
        assertThrows(IOException.class, this::prepare);
        assertFalse(Files.exists(root.resolve("data/data.db")));
        write("data/data.db", "");
        assertThrows(IOException.class, this::prepare);
        Files.delete(root.resolve("storage.yml"));
        assertThrows(IOException.class, this::prepare);
        assertFalse(Files.exists(root.resolve("storage.yml")));
    }

    @Test void pendingLocksAloneAreEnoughToProtectAMissingDatabase() throws Exception {
        prepare();
        write("storage.yml", "database: {type: SQLITE}");
        var journal = new OperationsJournal(root, Runnable::run);
        var pending = UUID.randomUUID();
        journal.lock(pending);
        assertThrows(IOException.class, this::prepare);
        assertEquals(List.of(pending.toString()), journal.pending());
        assertFalse(Files.exists(root.resolve("data/data.db")));
    }

    @Test void currentMainSectionsAreReadTogetherWithoutLegacyFiles() throws Exception {
        prepare();
        write("config.yml", """
                audit: {log-denials: true}
                backup: {schedule: {time: '06:15'}, contents: {settings: false}}
                presentation: {messages: {wand.given: {channel: title}}}
                grants: {durations: [30m, 3h], allow-permanent: false}
                """);
        write("rules/access.yml", "bypass: {default-duration: 10m}\n");
        var files = new ConfigFiles(root, getClass().getClassLoader());
        assertTrue(ConfigFiles.map("config.yml", files.load("config.yml"), MainConfig.class).audit().logDenials());
        assertEquals("06:15", BackupPolicy.load(files).daily());
        assertFalse(BackupPolicy.load(files).includeSettings());
        assertEquals("title", files.mainSection("presentation").node("messages", "wand.given", "channel").getString());
        var access = AccessSettings.load(files);
        assertEquals(List.of(30, 180), access.durations());
        assertFalse(access.permanent());
        assertEquals(10, access.minutes());
        assertTrue(files.warnings().isEmpty(), files.warnings().toString());
        for (String name : List.of("access.yml", "backup.yml", "presentation.yml", "updates.yml")) {
            assertFalse(Files.exists(root.resolve(name)));
        }
    }
}
