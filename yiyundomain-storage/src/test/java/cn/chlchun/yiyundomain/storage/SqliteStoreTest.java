/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class SqliteStoreTest extends StoreContract {

    @TempDir
    private Path directory;

    @Override
    DatabaseSettings freshDatabase() {
        return DatabaseSettings.sqlite(directory.resolve("data.db"));
    }

    @Test
    void preferencesFollowTheServerUntilExplicitlyChanged() {
        var preferences = RecordJson.preferences("""
                {"ui":"DIALOG","borders":false,"greetings":true}
                """);
        assertEquals(new Preferences(Preferences.Ui.DIALOG, false, true, Preferences.Terrain.AUTO), preferences);
        assertEquals("auto", preferences.language());
        assertEquals(Preferences.Labels.FULL, preferences.labels());
        var compact = preferences.withLabels(Preferences.Labels.COMPACT).withLanguage("en_US").withTerrain(Preferences.Terrain.ON);
        assertEquals(Preferences.Labels.COMPACT, RecordJson.preferences(RecordJson.preferences(compact)).labels());
        assertEquals("ja_JP", RecordJson.preferences(RecordJson.preferences(preferences.withLanguage("ja_JP").withBorders(true))).language());
        var changed = preferences.withTerrain(Preferences.Terrain.ON).withUi(Preferences.Ui.CHEST).withBorders(true).withGreetings(false);
        assertEquals(new Preferences(Preferences.Ui.CHEST, true, false, Preferences.Terrain.ON),
                RecordJson.preferences(RecordJson.preferences(changed)));
    }

    private static String script(Dialect dialect) throws Exception {
        String path = dialect.migrations().substring("classpath:".length()) + "/V1__domain_storage.sql";
        try (var stream = SqliteStoreTest.class.getClassLoader().getResourceAsStream(path)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        }
    }

    @ParameterizedTest
    @EnumSource(Dialect.class)
    void allDialectsStoreFlatProtectionIndependentlyOfHeight(Dialect dialect) throws Exception {
        String sql = script(dialect);
        assertEquals(42, sql.lines().filter(line -> line.startsWith("CREATE TABLE ")).count());
        assertFalse(sql.matches("(?is).*\\bVIEW\\b.*"));
        for (String table : StorageBaseline.TABLES) {
            assertTrue(sql.contains("CREATE TABLE yiyundomain_" + table + " ("), table);
        }
        assertFalse(sql.lines().anyMatch(line -> line.matches("^(INSERT|UPDATE|DELETE) .*")));
        assertTrue(sql.contains("is_flat SMALLINT NOT NULL CHECK (is_flat IN (0, 1))"));
        assertTrue(sql.contains("workspace "));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CREATE TABLE yiyundomain_spent (domain_id BLOB PRIMARY KEY)",
            "DROP TABLE yiyundomain_authority_binding",
            "DROP TABLE yiyundomain_addon_player_data",
            "DROP TABLE yiyundomain_payment_review",
            "DROP TABLE yiyundomain_inbox",
            "DROP TABLE yiyundomain_schema_history",
            "UPDATE yiyundomain_schema_history SET checksum = checksum + 1 WHERE version = '1'",
            "UPDATE yiyundomain_schema_history SET script = 'V1__initial_schema.sql' WHERE version = '1'",
            "UPDATE yiyundomain_schema_history SET success = 0 WHERE version = '1'",
            "UPDATE yiyundomain_schema_history SET version = '2' WHERE version = '1'",
            "INSERT INTO yiyundomain_schema_history (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success) VALUES (2, '2', 'extra', 'SQL', 'V2__extra.sql', 1, 'test', 0, 1)"
    })
    void rejectsIncompatibleSchemasWithoutChangingData(String change) throws Exception {
        Path source = directory.resolve("incompatible.db");
        DatabaseSettings settings = DatabaseSettings.sqlite(source);
        try (var database = Database.open(settings); var connection = database.shared().getConnection();
             var statement = connection.createStatement()) {
            statement.execute("INSERT INTO yiyundomain_flag (id, flag_key) VALUES (420, 'test:example')");
            statement.execute(change);
        }
        byte[] original = Files.readAllBytes(source);
        assertThrows(StoreException.class, () -> Database.verifyBackup(source));
        var failure = assertThrows(StoreException.class, () -> Database.open(settings));
        assertTrue(failure.getMessage().contains("不兼容"));
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    @Test
    void refusesUnmanagedTablesBeforeChangingJournalMode() throws Exception {
        Path source = directory.resolve("unmanaged.db");
        var settings = DatabaseSettings.sqlite(source);
        try (var connection = DriverManager.getConnection(settings.jdbcUrl()); var statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode = DELETE");
            statement.execute("CREATE TABLE yiyundomain_domain (id INTEGER PRIMARY KEY)");
            statement.executeUpdate("INSERT INTO yiyundomain_domain VALUES (42)");
        }
        byte[] original = Files.readAllBytes(source);
        assertThrows(StoreException.class, () -> Database.open(settings));
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    @Test
    void payloadIsCompressedOnlyWhenUsefulAndCorruptionIsRejected() throws Exception {
        String json = "领地记录".repeat(800);
        HistoryPayload payload;
        try (var encoder = new HistoryPayload.Encoder()) {
            payload = encoder.encode(json);
            assertEquals(1, payload.codec());
            assertEquals(json, payload.decode());
            assertEquals(0, encoder.encode("{}").codec());
            assertEquals(json + "2", encoder.encode(json + "2").decode());
        }
        assertThrows(java.sql.SQLException.class, () -> new HistoryPayload(99, payload.bytes()).decode());
        assertThrows(java.sql.SQLException.class, () -> new HistoryPayload(1, new byte[] {1, 2}).decode());
    }

    @Test
    void backupVerificationRejectsAnImpossibleSyncCursorWithoutWriting() throws Exception {
        Path source = directory.resolve("invalid-cursor.db");
        try (var db = Database.open(DatabaseSettings.sqlite(source)); var connection = db.shared().getConnection();
             var statement = connection.createStatement()) {
            statement.execute("INSERT INTO yiyundomain_sync_cursor (consumer, origin, last_seq) VALUES ('hub', 'town', 5)");
        }
        byte[] before = Files.readAllBytes(source);
        assertThrows(StoreException.class, () -> Database.verifyBackup(source));
        assertArrayEquals(before, Files.readAllBytes(source));
    }

    @Test
    void backupRefusesCorruptionAndNeverOverwritesAnotherFile() throws Exception {
        Path existing = Files.writeString(directory.resolve("existing.db"), "not a database");
        assertThrows(StoreException.class, () -> Database.verifyBackup(existing));
        assertThrows(StoreException.class, () -> Database.verifyBackup(directory.resolve("missing.db")));
        try (var source = Database.open(DatabaseSettings.sqlite(directory.resolve("backup-source.db")))) {
            assertThrows(StoreException.class, () -> source.backup(existing));
            assertEquals("not a database", Files.readString(existing));
            Path copy = directory.resolve("verified.db");
            source.backup(copy);
            assertEquals(1, Database.verifyBackup(copy));
            try (var recovered = Database.open(DatabaseSettings.sqlite(copy))) { assertUnifiedBaseline(recovered); }
        }
    }

    @Test
    void reopeningAnExistingDatabaseIsANoOp() throws Exception {
        DatabaseSettings settings = DatabaseSettings.sqlite(directory.resolve("again.db"));
        try (var connection = DriverManager.getConnection(settings.jdbcUrl()); var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE another_plugin (id INT)");
            statement.executeUpdate("INSERT INTO another_plugin VALUES (42)");
        }
        Database.open(settings).close();
        try (Database again = Database.open(settings)) {
            assertUnifiedBaseline(again);
            assertEquals(0, new JdbcDomainStore(again).loadAll().size());
            assertFalse(Files.exists(directory.resolve("backups")));
            try (var connection = again.shared().getConnection(); var statement = connection.createStatement();
                 var rows = statement.executeQuery("PRAGMA journal_mode")) {
                assertTrue(rows.next());
                assertEquals("wal", rows.getString(1));
            }
            try (var connection = again.shared().getConnection(); var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT id FROM another_plugin")) {
                assertTrue(rows.next());
                assertEquals(42, rows.getInt(1));
            }
        }
    }
}
