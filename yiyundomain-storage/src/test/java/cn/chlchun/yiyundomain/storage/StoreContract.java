/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;


import cn.chlchun.yiyundomain.core.model.Authority;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.CAROL;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.DomainHistory;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.economy.Policies;
import cn.chlchun.yiyundomain.core.economy.PricePolicy;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.economy.UpkeepPolicy;
import cn.chlchun.yiyundomain.core.economy.InactivityPolicy;
import cn.chlchun.yiyundomain.core.mail.MailPolicy;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.FlagCleanup;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.RentalService;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.testing.TestTreasury;
import java.time.Clock;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagRegistry;
import cn.chlchun.yiyundomain.core.lifecycle.Holds;
import cn.chlchun.yiyundomain.core.lifecycle.LifecyclePlanner;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.LeasePlan;
import cn.chlchun.yiyundomain.core.model.MarketListing;
import cn.chlchun.yiyundomain.core.model.RenewalLimit;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import cn.chlchun.yiyundomain.core.network.CommitEncoder;
import cn.chlchun.yiyundomain.core.network.OutboxMessage;
import cn.chlchun.yiyundomain.core.network.ServerRecord;
import cn.chlchun.yiyundomain.core.network.Ticket;
import cn.chlchun.yiyundomain.core.network.WorldRecord;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainStore.ConflictException;
import cn.chlchun.yiyundomain.core.service.DomainStore.PaymentState;
import cn.chlchun.yiyundomain.core.service.DomainStore.Step;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.service.HistoryEntry;
import cn.chlchun.yiyundomain.core.service.Revision;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// 同一套仓储测试，在每种数据库上各跑一遍。
abstract class StoreContract {

    private DatabaseSettings settings;
    private Database database;
    private JdbcDomainStore store;

    @Test
    void maintenanceQueriesRunWithoutDatabaseViews() throws Exception {
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement();
             var stream = StoreContract.class.getResourceAsStream("/storage-queries.sql")) {
            String schema = database.dialect() == Dialect.POSTGRESQL ? connection.getSchema() : null;
            try (var views = connection.getMetaData().getTables(connection.getCatalog(), schema, "yiyundomain_%", new String[]{"VIEW"})) {
                assertFalse(views.next());
            }
            String[] queries = new String(stream.readAllBytes(), StandardCharsets.UTF_8).strip().split(";");
            assertEquals(7, queries.length);
            for (String query : queries) {
                assertTrue(query.stripLeading().startsWith("SELECT "));
                try (var rows = statement.executeQuery(query)) {
                    assertFalse(rows.next());
                }
            }
        }
    }

    @Test
    void geometryAndOwnerGroupsPersistWithOptimisticUpdates() throws Exception {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        Domain expanded = town.amend(editor -> editor.shape(town.shape().add("garden", column(10, 0, 19, 4))));
        Actor actor = Actor.player(ALICE, "Alice");
        Commit create = new Commit(ChangeSet.upsert(DomainRecord.of(expanded)), new HistoryEntry(town.id(), actor, "create", NOW));
        store.commit(Fixtures.empty(), create);
        assertEquals(expanded.shape(), store.loadAll().getFirst().domain().shape());
        var group = new Authority.Estate(UUID.randomUUID(), "estate", 1, Set.of(Authority.Plot.of(expanded)));
        var grant = new Authority.Binding(null, 0, group.id(), "player:" + BOB, null, BuiltinFlags.BUILD_BREAK, Long.MAX_VALUE);
        var snapshot = Fixtures.empty().apply(create.changes());
        var book = snapshot.roles(ALICE).withAuthority(Authority.EMPTY.update(group, false).grant(List.of(grant))).withVersion(1);
        var grouped = commit(snapshot, ChangeSet.builder().roles(book).build(), "group");
        assertEquals(List.of(book), store.loadRoles(List.of(ALICE)));
        var diagnostics = new StorageDiagnostics(database);
        assertEquals(1, diagnostics.analyze().bindings());
        assertEquals(2, diagnostics.analyze().regions());
        assertTrue(diagnostics.analyze().payloadBytes() > 0);
        assertEquals(0, diagnostics.check().invalidGrants());
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement()) {
            assertEquals(1, statement.executeUpdate("UPDATE yiyundomain_group_domain SET owner_since = owner_since - 1"));
        }
        assertEquals(1, diagnostics.check().invalidGrants());
        Domain reduced = expanded.update(NOW, editor -> editor.shape(expanded.shape().remove(1)).owner(BOB).ownerSince(NOW));
        var retired = book.withAuthority(book.authority().retire(expanded, List.of(), null)).withVersion(2);
        commit(grouped, ChangeSet.builder().upsert(DomainRecord.of(reduced)).roles(retired).build(), "transfer");
        assertEquals(reduced.shape(), store.loadAll().getFirst().domain().shape());
        assertEquals(List.of(retired), store.loadRoles(List.of(ALICE)));
        assertTrue(retired.authority().group(group.id()).plots().isEmpty());
        assertEquals(2, retired.authority().group(group.id()).version());
        assertEquals(0, diagnostics.check().invalidGrants());
        assertThrows(ConflictException.class, () -> commit(grouped, ChangeSet.builder().roles(book.withVersion(2)).build(), "stale"));
        assertEquals(1, store.loadAll().size());
    }

    @Test
    void flatParentAndSameFootprintFloorSurviveHistoryAndDiagnostics() throws Exception {
        var base = top("estate", ALICE, column(0, 0, 9, 9));
        var town = base.amend(edit -> edit.shape(base.shape().asFlat(-64, 319)));
        var room = child("sky", town, town.bounds().withHeight(800, 810));
        var record = DomainRecord.of(town);
        assertEquals(town.shape(), HistoryJson.revision(record, HistoryJson.flatten(record)).shape());
        var changes = ChangeSet.upsertAll(List.of(record, DomainRecord.of(room)));
        var saved = commit(Fixtures.empty(), changes, "create");
        assertStored(saved);
        assertEquals(0, new StorageDiagnostics(database).check().hierarchyErrors());
    }

    @Test
    void diagnosticsCheckRealParentCoverageRatherThanItsEnvelope() throws Exception {
        Domain base = top("town", ALICE, column(0, 0, 7, 15));
        Domain town = base.amend(edit -> edit.shape(base.shape().add("annex", column(8, 0, 15, 7))));
        Domain crossing = child("crossing", town, column(5, 1, 11, 4));
        var changes = ChangeSet.builder().upsert(DomainRecord.of(town)).upsert(DomainRecord.of(crossing)).build();
        store.commit(Fixtures.empty(), new Commit(changes, new HistoryEntry(town.id(), Actor.system(), "create", NOW)));
        var diagnostics = new StorageDiagnostics(database);
        assertEquals(0, diagnostics.check().hierarchyErrors());
        database.transaction("move", connection -> {
            try (var statement = connection.prepareStatement("UPDATE yiyundomain_region SET min_z = 9, max_z = 12 WHERE domain_id = ?")) {
                database.dialect().setUuid(statement, 1, crossing.id().value());
                return statement.executeUpdate();
            }
        });
        assertEquals(1, diagnostics.check().hierarchyErrors());
    }

    @Test
    void coreWritesDoNotRequirePlayerStatistics() throws Exception {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        Actor player = Actor.player(ALICE, "Alice");
        DomainSnapshot empty = Fixtures.empty();
        Commit create = new Commit(ChangeSet.upsert(DomainRecord.of(town)), new HistoryEntry(town.id(), player, "create", NOW));
        assertThrows(StoreException.class, () -> store.commitAll(List.of(new Step(empty, create), new Step(empty, create))));
        assertTrue(store.loadAll().isEmpty());
        store.commit(empty, create);
        assertEquals(town.id(), store.loadAll().getFirst().domain().id());
        try (var connection = database.shared().getConnection();
             var tables = connection.getMetaData().getTables(connection.getCatalog(), null, "yiyundomain_stat%", null)) {
            while (tables.next()) {
                assertFalse(Set.of("yiyundomain_stat_operation", "yiyundomain_stat_player", "yiyundomain_statistic")
                        .contains(tables.getString("TABLE_NAME")));
            }
        }
    }

    /// 每个测试一个干净的数据库。
    abstract DatabaseSettings freshDatabase() throws Exception;

    @BeforeEach
    void open() throws Exception {
        settings = freshDatabase();
        database = Database.open(settings);
        store = new JdbcDomainStore(database);
    }

    @AfterEach
    void close() {
        database.close();
    }

    static void assertUnifiedBaseline(Database database) throws Exception {
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT version, script, checksum FROM yiyundomain_schema_history WHERE type = 'SQL' ORDER BY installed_rank")) {
            assertTrue(rows.next());
            assertEquals("1", rows.getString(1));
            assertEquals("V1__domain_storage.sql", rows.getString(2));
            assertTrue(rows.getInt(3) != 0);
            assertFalse(rows.next());
        }
    }

    @Test
    void privatePlayerDocumentsRejectConflictsDowngradesAndStaleRecreation() throws Exception {
        var data = new JdbcAddonPlayerData(database, "Guide-Test");
        var other = new JdbcAddonPlayerData(database, "guide_test");
        var saved = java.util.Optional.of("进度😀");
        assertEquals(0, data.read(ALICE).revision());
        assertTrue(data.compareAndSet(ALICE, 0, 2, saved));
        assertFalse(data.compareAndSet(ALICE, 0, 2, saved));
        assertEquals(saved, new JdbcAddonPlayerData(database, "guide-test").read(ALICE).value());
        assertTrue(data.read(BOB).value().isEmpty());
        assertTrue(other.read(ALICE).value().isEmpty());
        assertFalse(data.compareAndSet(ALICE, 1, 1, java.util.Optional.empty()));
        assertTrue(data.compareAndSet(ALICE, 1, 2, java.util.Optional.empty()));
        assertEquals(2, data.read(ALICE).revision());
        assertTrue(data.read(ALICE).value().isEmpty());
        assertFalse(data.compareAndSet(ALICE, 0, 2, saved));
        assertTrue(data.compareAndSet(ALICE, 2, 3, saved));
        assertEquals(3, data.read(ALICE).schema());
        assertThrows(IllegalArgumentException.class, () -> new JdbcAddonPlayerData(database, ":reserved"));
        assertThrows(IllegalArgumentException.class, () -> data.compareAndSet(ALICE, 3, 3, java.util.Optional.of("地".repeat(11000))));
        assertThrows(IllegalArgumentException.class, () -> data.compareAndSet(ALICE, 3, 0, saved));
        assertEquals(3, data.read(ALICE).revision());
    }

    @Test
    void concurrentPlayerDocumentWritersHaveExactlyOneWinner() throws Exception {
        var data = new JdbcAddonPlayerData(database, "example");
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            for (long revision : List.of(0L, 1L)) {
                var start = new java.util.concurrent.CyclicBarrier(4);
                var results = new ArrayList<java.util.concurrent.Future<Boolean>>();
                for (int index = 0; index < 4; index++) {
                    var value = java.util.Optional.of("attempt-" + index);
                    results.add(workers.submit(() -> {
                        start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                        return data.compareAndSet(ALICE, revision, 1, value);
                    }));
                }
                int winners = 0;
                for (var result : results) { if (result.get()) { winners++; } }
                assertEquals(1, winners);
                assertEquals(revision + 1, data.read(ALICE).revision());
            }
        }
    }

    @Test
    void repairOnlyTouchesTheDestinationCopy(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var town = top("repair", ALICE, column(0, 0, 9, 9));
        commit(Fixtures.empty(), ChangeSet.upsert(DomainRecord.of(town)), "create");
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE yiyundomain_domain SET footprint_area=77");
        }
        var mapping = OfflineTransfer.mapping(new java.util.Properties());
        var destination = DatabaseSettings.sqlite(directory.resolve("fixed.db"));
        assertThrows(java.sql.SQLException.class, () -> OfflineTransfer.transfer(settings, destination, mapping, true));
        OfflineTransfer.transfer(settings, destination, mapping, true, true);
        assertEquals(1, new StorageDiagnostics(database).check().hierarchyErrors());
        try (var fixed = Database.open(destination)) {
            assertEquals(town, new JdbcDomainStore(fixed).loadAll().getFirst().domain());
            assertEquals(0, new StorageDiagnostics(fixed).check().hierarchyErrors());
        }
    }

    @Test
    void integrityCheckRejectsOverlappingSiblingsButAllowsNestedDomains() throws Exception {
        Domain parent = top("outer", ALICE, column(0, 0, 20, 20));
        Domain nested = child("inner", parent, column(2, 2, 9, 9));
        Domain other = top("other", BOB, column(7, 7, 23, 23));
        var saved = commit(Fixtures.empty(), ChangeSet.upsertAll(List.of(DomainRecord.of(parent), DomainRecord.of(nested))), "create");
        assertEquals(0, new StorageDiagnostics(database).check().hierarchyErrors());
        store.commit(saved, new Commit(ChangeSet.upsert(DomainRecord.of(other)), history("create")));
        assertEquals(2, new StorageDiagnostics(database).check().hierarchyErrors());
    }

    @Test
    void newDatabaseHasOneCompleteBaseline() throws Exception {
        assertUnifiedBaseline(database);
        assertEquals(1, database.schemaVersion());
        assertEquals(0, count("yiyundomain_payment_review"));
        assertEquals(0, count("yiyundomain_addon_player_data"));
        database.close();
        try (var reopened = Database.open(settings)) {
            assertUnifiedBaseline(reopened);
        }
    }

    @Test
    void outOfBoundsTeleportIsReportedWithoutBlockingMigration() throws Exception {
        var town = top("town", ALICE, column(0, 0, 9, 9));
        commit(Fixtures.empty(), ChangeSet.upsert(DomainRecord.of(town)), "create");
        try (var connection = java.sql.DriverManager.getConnection(settings.jdbcUrl(), settings.user(), settings.password());
             var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE yiyundomain_domain SET tp_x=-0.1, tp_y=64, tp_z=1, tp_yaw=0, tp_pitch=0");
        }
        var check = new StorageDiagnostics(database).check();
        assertEquals(1, check.teleportWarnings());
        assertFalse(check.hasErrors());
    }

    @Test
    void offlineTransferCopiesWholeStoreAndRemapsOnlyKnownIdentityFields(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        Domain active = top("town", ALICE, column(0, 0, 9, 9));
        String marker = ALICE + ":" + NOW.toEpochMilli();
        Domain town = active.update(NOW, editor -> editor.state(cn.chlchun.yiyundomain.api.domain.DomainState.ARCHIVED, Set.of(), NOW)
                .attachments(active.attachments().put(Holds.NAMESPACE, "recycle", marker).put("addon", "recycle", marker)));
        var record = DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW));
        var team = new Authority.Team(UUID.randomUUID(), "team", Map.of(ALICE, Long.MAX_VALUE));
        var grant = Authority.Binding.at(town, "player:" + ALICE, null, BuiltinFlags.BUILD, Long.MAX_VALUE);
        var authority = Authority.EMPTY.update(team, false).grant(List.of(grant));
        var book = Fixtures.empty().roles(ALICE).withAuthority(authority).withVersion(1);
        commit(Fixtures.empty(), ChangeSet.builder().upsert(record).roles(book).build(), "create");
        new JdbcPlayerStore(database).seen(ALICE, "Alice", "zh_CN", null, NOW);
        var payload = java.util.Optional.of("private:" + ALICE);
        assertTrue(new JdbcAddonPlayerData(database, "example").compareAndSet(ALICE, 0, 1, payload));
        var properties = new java.util.Properties();
        properties.setProperty("player." + ALICE, CAROL.toString());
        var nextWorld = java.util.UUID.randomUUID();
        properties.setProperty("world." + WORLD, nextWorld.toString());
        var remap = OfflineTransfer.mapping(properties);
        var copy = directory.resolve("迁服 copy.db");
        var destination = DatabaseSettings.sqlite(copy);
        var preview = OfflineTransfer.transfer(settings, destination, remap, false);
        assertEquals(42, preview.size());
        assertEquals(1L, preview.get("addon_player_data"));
        assertEquals(1L, preview.get("domain"));
        assertFalse(java.nio.file.Files.exists(copy));
        assertEquals(preview, OfflineTransfer.transfer(settings, destination, remap, true));
        assertThrows(java.sql.SQLException.class, () -> OfflineTransfer.transfer(settings, destination, remap, true));
        try (var restored = Database.open(destination)) {
            var addon = new JdbcAddonPlayerData(restored, "example");
            assertEquals(payload, addon.read(CAROL).value());
            assertTrue(addon.read(ALICE).value().isEmpty());
            var migrated = new JdbcDomainStore(restored).loadAll().getFirst();
            var grants = new JdbcDomainStore(restored).loadRoles(List.of(CAROL)).getFirst().authority();
            assertEquals(Map.of(CAROL, Long.MAX_VALUE), grants.teams().getFirst().members());
            assertEquals("player:" + CAROL, grants.bindings().getFirst().source());
            assertEquals(CAROL, migrated.domain().owner());
            assertTrue(DomainService.recycled(migrated.domain()));
            assertEquals(marker, migrated.domain().attachments().get("addon", "recycle").orElseThrow());
            assertEquals(nextWorld, migrated.domain().world());
            assertEquals(record.members(), migrated.members());
            assertEquals(1, new StorageDiagnostics(restored).status().history());
            assertEquals("Alice", new JdbcPlayerStore(restored).profiles().get(CAROL).name());
        }
        assertEquals(town, store.loadAll().getFirst().domain());
        DatabaseSettings returned = settings.dialect() == Dialect.SQLITE
                ? DatabaseSettings.sqlite(directory.resolve("round-trip.db")) : freshDatabase();
        assertEquals(preview, OfflineTransfer.transfer(destination, returned, OfflineTransfer.mapping(new java.util.Properties()), true));
        try (var restored = Database.open(returned)) {
            DomainRecord migrated = new JdbcDomainStore(restored).loadAll().getFirst();
            assertEquals(CAROL, migrated.domain().owner());
            assertEquals(nextWorld, migrated.domain().world());
            assertEquals(record.members(), migrated.members());
            assertEquals(1, new StorageDiagnostics(restored).status().history());
        }
        properties.setProperty("player." + ALICE, BOB.toString());
        assertThrows(java.sql.SQLException.class, () -> OfflineTransfer.transfer(settings, destination, OfflineTransfer.mapping(properties), false));
    }

    @Test
    void reviewIsBoundToTheExactLedgerStateAndNeverChangesBalances() throws Exception {
        var diagnostics = new StorageDiagnostics(database);
        var charge = new Commit(ChangeSet.builder().build(), SideEffects.NONE,
                List.of(new Payment("review", ALICE, BOB, Money.of("1.23"), Money.ZERO, false)), history("review"));
        store.reservePayments(List.of(charge));
        var original = diagnostics.pending(0, 1).getFirst();
        var now = original.updated().plusSeconds(301);
        assertTrue(diagnostics.requiresReview(now));
        assertThrows(IllegalArgumentException.class, () -> diagnostics.review(original.operation(), 0, original.state(),
                original.updated(), "admin", "receipt", original.updated()));
        assertFalse(diagnostics.review(original.operation(), 0, original.state(), original.updated().minusMillis(1), "admin", "receipt", now));
        assertTrue(diagnostics.review(original.operation(), 0, original.state(), original.updated(), "admin", "receipt", now));
        assertFalse(diagnostics.review(original.operation(), 0, original.state(), original.updated(), "admin", "receipt", now));
        assertFalse(diagnostics.requiresReview(now));
        assertEquals(1, count("yiyundomain_payment"));
        store.paymentState(original.operation(), 0, cn.chlchun.yiyundomain.core.service.DomainStore.PaymentState.UNCERTAIN);
        assertTrue(diagnostics.requiresReview(now));
    }

    @Test
    void reopeningPreservesFlatDomainsWorkspacesAndLedger() throws Exception {
        assertUnifiedBaseline(database);
        Domain town = top("town", ALICE, column(0, 0, 9, 9)).amend(editor -> editor.shape(
                cn.chlchun.yiyundomain.api.domain.DomainShape.flat(column(0, 0, 9, 9))));
        Payment payment = new Payment("refund", ALICE, BOB, Money.of("1.23"), Money.ZERO, true);
        Commit charge = new Commit(ChangeSet.upsert(DomainRecord.of(town)), SideEffects.NONE, List.of(payment),
                new HistoryEntry(town.id(), Actor.system(), "refund", NOW));
        store.reservePayments(List.of(charge));
        store.commit(Fixtures.empty(), charge);
        var ledger = new StorageDiagnostics(database).pending(0, 10);
        assertEquals(1, ledger.size());
        var shape = town.shape().add("扩建", column(10, 0, 14, 6));
        var draft = new Draft(WORLD, town.id(), town.version(), shape.envelope(), new Draft.Workspace(shape, null));
        new JdbcPlayerStore(database).replaceDrafts(ALICE, SERVER, List.of(draft), NOW);
        database.close();
        try (var upgraded = Database.open(settings)) {
            assertUnifiedBaseline(upgraded);
            assertEquals(town, new JdbcDomainStore(upgraded).loadAll().getFirst().domain());
            assertEquals(List.of(draft), new JdbcPlayerStore(upgraded).drafts(ALICE, SERVER));
            assertEquals(ledger, new StorageDiagnostics(upgraded).pending(0, 10));
        }
        try (var reopened = Database.open(settings)) {
            assertUnifiedBaseline(reopened);
        }
    }

    private DomainSnapshot commit(DomainSnapshot before, ChangeSet changes, String action) throws StoreException, ConflictException {
        return commit(before, changes, action, NOW);
    }

    private DomainSnapshot commit(DomainSnapshot before, ChangeSet changes, String action, Instant at) throws StoreException, ConflictException {
        DomainSnapshot after = before.apply(changes);
        store.commit(before, new Commit(changes, new HistoryEntry(Fixtures.newId(), Actor.player(ALICE, "Alice"), action,
                at)));
        assertStored(after);
        return after;
    }

    /// 成批发送的语句：结果和逐条发送一样，其中一条冲突时整个事务回滚，并指出是哪一块领地。
    @Test
    void largeCommitsAreSentInBatchesAndStillDetectConflicts() throws Exception {
        List<DomainRecord> many = new ArrayList<>();
        for (int i = 0; i < 1500; i++) {
            Domain domain = top("d" + i, ALICE, column(i * 20, 0, i * 20 + 9, 9));
            many.add(DomainRecord.of(domain).withMember(Member.of(domain.id(), BOB, NOW)));
        }
        DomainSnapshot created = commit(Fixtures.empty(), ChangeSet.upsertAll(many), "import");
        List<DomainRecord> frozen = many.stream().map(record -> record.withoutMember(BOB).withDomain(
                record.domain().update(NOW.plusSeconds(1), editor -> editor.displayName("x")))).toList();
        DomainSnapshot updated = commit(created, ChangeSet.upsertAll(frozen), "update");

        Domain victim = frozen.get(1200).domain();
        commit(updated, ChangeSet.upsert(DomainRecord.of(victim.update(NOW, editor -> editor.displayName("other server")))), "race");
        List<DomainRecord> stale = frozen.stream().map(record -> record.withDomain(
                record.domain().update(NOW, editor -> editor.displayName("y")))).toList();
        ConflictException conflict = assertThrows(ConflictException.class,
                () -> store.commit(updated, new Commit(ChangeSet.upsertAll(stale), history("stale"))));
        assertEquals(List.of(victim.id()), conflict.domains());
        assertTrue(store.loadAll().stream().noneMatch(record -> "y".equals(record.domain().displayName())));

        ChangeSet.Builder removals = ChangeSet.builder();
        many.stream().filter(record -> !record.domain().id().equals(victim.id())).forEach(record -> removals.remove(record.domain().id()));
        store.commit(updated, new Commit(removals.build(), history("delete")));
        assertEquals(1, store.loadAll().size());
    }

    @Test
    void aGroupOfCommitsIsWrittenCompletelyOrNotAtAll() throws Exception {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        DomainSnapshot empty = Fixtures.empty();
        Commit create = new Commit(ChangeSet.upsert(DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW))), history("create"));
        DomainSnapshot created = empty.apply(create.changes());
        // 同一组里先加后删同一行，也要按顺序执行。
        Domain renamed = town.update(NOW, editor -> editor.name("city"));
        Commit rename = new Commit(ChangeSet.upsert(DomainRecord.of(renamed)), history("rename"));
        DomainSnapshot after = created.apply(rename.changes());
        Domain other = top("town", BOB, column(20, 0, 29, 9));
        Commit reuse = new Commit(ChangeSet.upsert(DomainRecord.of(other)), history("create"));
        Commit clash = new Commit(ChangeSet.upsert(DomainRecord.of(top("CITY", BOB, column(40, 0, 49, 9)))), history("create"));
        assertThrows(StoreException.class, () -> store.commitAll(List.of(new Step(empty, create), new Step(created, rename),
                new Step(after, clash))));
        assertTrue(store.loadAll().isEmpty());
        store.commitAll(List.of(new Step(empty, create), new Step(created, rename), new Step(after, reuse)));
        assertStored(after.apply(reuse.changes()));
        assertEquals(3, count("yiyundomain_history"));
    }

    @Test
    void ruleAndUpkeepChangesKeepOtherRowsAndDetectConcurrentWrites() throws Exception {
        DomainRecord original = full();
        Domain domain = original.domain();
        DomainSnapshot start = commit(Fixtures.empty(), ChangeSet.upsert(original), "create");
        DomainRecord changed = original.withDomain(domain.withRules(RuleSet.builder().deny(BuiltinFlags.EXPLOSION).build(),
                RuleSet.builder().allow(BuiltinFlags.BUILD).build(), NOW.plusSeconds(1)))
                .withUpkeep(Upkeep.none(domain.id()).scheduled(NOW.plusSeconds(300)));
        DomainSnapshot current = commit(start, ChangeSet.upsert(changed), "rule");
        assertEquals(2, count("yiyundomain_history"));
        assertThrows(ConflictException.class, () -> store.commit(start, new Commit(ChangeSet.upsert(changed), history("stale"))));
        assertStored(current);
        JdbcNetworkStore network = new JdbcNetworkStore(database);
        assertEquals(Map.of(domain.id(), changed.domain().version()), network.versions());
        commit(current, ChangeSet.builder().remove(domain.id()).build(), "delete");
        assertTrue(network.versions().isEmpty());
    }

    @Test
    void groupedSchedulesRebindValuesAndRollBackOnStaleVersions() throws Exception {
        DomainRecord original = full();
        DomainId id = original.domain().id();
        DomainSnapshot start = commit(Fixtures.empty(), ChangeSet.upsert(original), "create");
        DomainRecord scheduled = original.withDomain(original.domain().update(NOW.plusSeconds(1), _ -> { }))
                .withUpkeep(Upkeep.none(id).scheduled(NOW.plusSeconds(10)).owing(Money.of("3"), NOW));
        Commit first = new Commit(ChangeSet.upsert(scheduled), history("upkeep.schedule"));
        DomainSnapshot pending = start.apply(first.changes());
        DomainRecord paid = scheduled.withDomain(scheduled.domain().update(NOW.plusSeconds(2), _ -> { }))
                .withUpkeep(Upkeep.none(id).scheduled(NOW.plusSeconds(20)));
        Commit next = new Commit(ChangeSet.upsert(paid), SideEffects.NONE, List.of(Payment.charge("upkeep", ALICE, Money.of("3"))),
                new HistoryEntry(id, Actor.system(), "upkeep", NOW.plusSeconds(2)));
        Step charge = new Step(pending, next);
        Step schedule = new Step(start, first);
        assertThrows(StoreException.class, () -> store.commitAll(List.of(schedule, charge, schedule)));
        assertStored(start);
        assertEquals(1, count("yiyundomain_history"));
        store.commitAll(List.of(schedule, charge));
        DomainSnapshot result = pending.apply(next.changes());
        assertStored(result);
        assertEquals(3, count("yiyundomain_history"));
        assertEquals(Map.of(id, paid.domain().version()), new JdbcNetworkStore(database).versions());
        assertThrows(ConflictException.class, () -> store.commit(start, first));
        DomainRecord cleared = paid.withUpkeep(null).withDomain(paid.domain().update(NOW.plusSeconds(3), _ -> { }));
        commit(result, ChangeSet.upsert(cleared), "upkeep.clear");
    }

    private static HistoryEntry history(String action) {
        return new HistoryEntry(Fixtures.newId(), Actor.system(), action, NOW);
    }

    @Test
    void cleanupRemovesOnlyUnusedRulesAndInvalidatesDictionaryCache() throws Exception {
        FlagKey spell = FlagKey.of("magic", "spell");
        FlagKey other = FlagKey.of("magic_extra", "spell");
        RuleSet mixed = RuleSet.builder().allow(spell).deny(other).allow(BuiltinFlags.BUILD_PLACE).build();
        RuleSet kept = RuleSet.builder().deny(other).allow(BuiltinFlags.BUILD_PLACE).build();
        Domain town = top("Town", ALICE, column(0, 0, 30, 30)).amend(editor -> editor.guestRules(mixed)
                .envRules(RuleSet.builder().deny(FlagKey.of("magic", "storm")).build()));
        Domain shop = child("Shop", town, column(2, 2, 7, 7)).withSettings(DomainSettings.INDEPENDENT, NOW);
        Lease lease = Lease.starting(BOB, mixed, NOW, NOW.plusSeconds(3600), false).withGuest(CAROL);
        Rental rental = Rental.terms(shop.id(), Money.of("10"), Duration.ofHours(1), 3, false, null, 2, false).with(lease);
        var single = Authority.Binding.at(town, "player:" + CAROL, null, spell, Long.MAX_VALUE);
        var retained = Authority.Binding.at(town, "player:" + CAROL, null, BuiltinFlags.BUILD_PLACE, Long.MAX_VALUE);
        RoleBook roles = new RoleBook(ALICE, 1, null, List.of(new MemberRole(RoleId.random(), "staff", "minecraft:book", mixed)),
                Authority.EMPTY.grant(List.of(single, retained)));
        ChangeSet changes = ChangeSet.builder().upsert(DomainRecord.of(town)).roles(roles)
                .upsert(DomainRecord.of(shop).withMember(Member.of(shop.id(), CAROL, NOW).withOverrides(mixed)).withRental(rental)).build();
        DomainRequest request = new DomainRequest(UUID.randomUUID(), DomainRequest.Kind.PERMISSION, town.id(), BOB, null,
                spell, "", DomainRequest.Status.PENDING, NOW, NOW.plusSeconds(90), null, null);
        Template template = new Template(TemplateId.random(), ALICE, "guest", mixed);
        SideEffects mail = SideEffects.builder().template(template).request(request).build();
        store.commit(Fixtures.empty(), new Commit(changes, mail, List.of(), history("create")));
        var diagnostics = new StorageDiagnostics(database);
        DomainWriter writer = new DomainWriter(store, Fixtures.empty().apply(changes), Clock.fixed(NOW, ZoneOffset.UTC), 16);
        writer.mailbox().apply(mail);
        writer.start();
        try {
            var review = FlagCleanup.inspect(writer.snapshot(), writer.mailbox(), diagnostics.flags().keys(), "magic");
            assertEquals(2, review.flags().size());
            assertEquals(new FlagCleanup.Usage(6, 1), review.flags().get(spell));
            assertEquals(7, review.rules());
            assertStored(writer.snapshot());
            assertTrue(FlagCleanup.clean(writer, Actor.system(), review).get().isOk());
            assertFalse(FlagCleanup.clean(writer, Actor.system(), review).get().isOk());
            assertStored(writer.snapshot());
            assertEquals(kept, writer.snapshot().domain(town.id()).guestRules());
            assertTrue(writer.snapshot().domain(town.id()).envRules().isEmpty());
            assertEquals(rental.with(lease.withRules(kept)), writer.snapshot().record(shop.id()).rental());
            assertEquals(kept, writer.snapshot().record(shop.id()).members().get(CAROL).overrides());
            assertEquals(kept, writer.snapshot().roles(ALICE).roles().getFirst().rules());
            assertEquals(List.of(retained), writer.snapshot().roles(ALICE).authority().bindings());
            assertEquals(kept, writer.mailbox().template(template.id()).rules());
            assertEquals(DomainRequest.Status.EXPIRED, writer.mailbox().request(request.id()).status());
            assertEquals(writer.mailbox().export(), store.loadMail());
            assertEquals(kept.values().keySet(), diagnostics.flags().keys());
            assertEquals(0, diagnostics.check().hierarchyErrors());
        } finally {
            assertTrue(writer.stop(Duration.ofSeconds(10)));
        }
        DomainSnapshot after = writer.snapshot();
        Domain restored = after.domain(town.id()).withRules(RuleSet.EMPTY, mixed, NOW);
        commit(after, ChangeSet.upsert(after.record(town.id()).withDomain(restored)), "restore");
        assertTrue(diagnostics.flags().keys().contains(spell));
    }

    @Test
    void cleanupRejectsChangedValuesReinstalledFlagsAndNetworkSnapshots() throws Exception {
        FlagKey key = FlagKey.of("magic", "spell");
        Domain town = top("Town", ALICE, column(0, 0, 9, 9)).amend(editor -> editor.guestRules(RuleSet.builder().allow(key).build()));
        var changes = ChangeSet.upsert(DomainRecord.of(town));
        DomainSnapshot original = commit(Fixtures.empty(), changes, "create");
        var preview = FlagCleanup.inspect(original, new Mailbox(), Set.of(key), key.namespace());
        Domain changed = town.amend(editor -> editor.guestRules(RuleSet.builder().deny(key).build()));
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        registry.register(FlagSpec.privilege(key).build());
        DomainSnapshot reinstalled = DomainSnapshot.empty(registry.freeze(Map.of()), WorldRules.NONE).apply(changes);
        DomainSnapshot network = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE, SERVER).apply(changes);
        for (var snapshot : List.of(Fixtures.snapshot(changed), reinstalled, network)) {
            var writer = new DomainWriter(store, snapshot, Clock.fixed(NOW, ZoneOffset.UTC), 4);
            writer.start();
            try {
                var result = FlagCleanup.clean(writer, Actor.system(), preview).get();
                String reason = snapshot.server() == null ? "stale" : "network";
                assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.flag_cleanup." + reason)), result.error());
                assertStored(original);
            } finally {
                assertTrue(writer.stop(Duration.ofSeconds(10)));
            }
        }
        assertThrows(StoreException.class, () -> store.commit(reinstalled, new Commit(ChangeSet.builder().remove(town.id()).build(),
                SideEffects.NONE, List.of(), history("flag-clean"), null, Set.of(key))));
        assertStored(original);
        assertEquals(Set.of(key), new StorageDiagnostics(database).flags().keys());
    }

    @Test
    void cleanupHandlesOrphanDictionaryRowsAndRollsBackOnSharedStorage() throws Exception {
        var key = FlagKey.of("unused", "fly");
        Domain town = top("Town", ALICE, column(0, 0, 9, 9)).amend(editor -> editor.guestRules(RuleSet.builder().deny(key).build()));
        DomainSnapshot before = commit(Fixtures.empty(), ChangeSet.upsert(DomainRecord.of(town)), "create");
        Domain cleared = town.withRules(RuleSet.EMPTY, RuleSet.EMPTY, NOW);
        DomainSnapshot empty = commit(before, ChangeSet.upsert(DomainRecord.of(cleared)), "clear");
        var diagnostics = new StorageDiagnostics(database);
        assertEquals(Set.of(key), diagnostics.flags().keys());
        Commit orphan = new Commit(ChangeSet.builder().build(), SideEffects.NONE, List.of(), history("flag-clean"), null, Set.of(key));
        assertFalse(orphan.isEmpty());
        store.commit(empty, orphan);
        assertTrue(diagnostics.flags().keys().isEmpty());
        assertThrows(StoreException.class, () -> store.commit(empty, new Commit(ChangeSet.builder().build(), SideEffects.NONE,
                List.of(), history("flag-clean"), null, Set.of(FlagKey.builtin("obsolete")))));
        var network = new JdbcNetworkStore(database);
        assertTrue(network.heartbeat(new ServerRecord(SERVER, "shared", UUID.randomUUID(), NOW, true, 1), null));
        assertTrue(diagnostics.flags().shared());
        Commit blocked = new Commit(ChangeSet.builder().remove(town.id()).build(), SideEffects.NONE, List.of(),
                history("flag-clean"), null, Set.of(key));
        assertThrows(StoreException.class, () -> store.commit(empty, blocked));
        assertStored(empty);
    }

    /// 重新加载的数据和内存中的快照完全相同。
    private void assertStored(DomainSnapshot expected) throws StoreException, ConflictException {
        assertEquals(new HashSet<>(expected.records()), new HashSet<>(store.loadAll()));
        assertEquals(new HashSet<>(expected.roleBooks()), new HashSet<>(store.loadRoles(null)));
    }

    private DomainRecord full() {
        Domain town = top("城镇_Town", ALICE, column(-100, -100, 99, 99)).update(NOW, e -> e
                .displayName("<gold>城镇 😀")
                .appearance(new Appearance("minecraft:chest", "描述 '引号' \\", "欢迎", null,
                        new Appearance.MapLook("庭院", "#AABBCC", "", 20, false, false, true, false, ALICE)))
                .teleport(new Position(1.25, 64.5, -3.75, 90.5f, -12.25f))
                .envRules(RuleSet.builder().allow(BuiltinFlags.EXPLOSION).build())
                .guestRules(RuleSet.builder().deny(BuiltinFlags.BUILD).allow(FlagKey.of("gone-addon", "spell")).build()));
        Domain withData = town.update(NOW, e -> e.attachments(town.attachments().put("addon", "a", "1")
                .put("addon", "b", "二").put("other", "a", "x".repeat(16000))));
        return DomainRecord.of(withData)
                .withMember(Member.of(town.id(), BOB, NOW).withRole(new RoleId("builder"))
                        .withOverrides(RuleSet.builder().deny(BuiltinFlags.CONTAINER_CHEST).build()))
                .withMember(new Member(town.id(), CAROL, null, true, RuleSet.EMPTY, NOW, NOW.plusSeconds(3600)));
    }

    @Test
    void everythingSurvivesARoundTrip() throws Exception {
        DomainRecord town = full();
        Domain flat = child("flat", town.domain(), box(0, 0, 0, 20, 20, 20)).withSettings(DomainSettings.INDEPENDENT, NOW);
        Rental lease = Rental.terms(flat.id(), Money.of("123.4500"), Duration.ofDays(7), 4, true, null, 2, true)
                .with(Lease.starting(BOB, RuleSet.builder().allow(BuiltinFlags.BUILD).build(), NOW, NOW.plusSeconds(60), true).withGuest(CAROL));
        SaleListing sale = new SaleListing(town.domain().id(), Money.of("99999999999.99"), BOB, true, NOW,
                NOW.plusSeconds(60));
        Upkeep upkeep = new Upkeep(town.domain().id(), NOW.plusSeconds(5), Money.of("12.34"), NOW, false);
        DomainSnapshot s = commit(Fixtures.empty(), ChangeSet.upsertAll(List.of(town.withSale(sale).withUpkeep(upkeep).withSpent(Money.of("1234.50")),
                DomainRecord.of(flat).withRental(lease))), "create");
        s = commit(s, ChangeSet.upsert(town.withUpkeep(upkeep.paid().exempt(true)).withSpent(Money.of("0.01"))), "update");
        commit(s, ChangeSet.upsert(town), "clear");
        assertEquals(1, count("yiyundomain_market_listing"));
        assertEquals(1, count("yiyundomain_rental"));
        assertEquals(0, count("yiyundomain_upkeep"));
        assertEquals(0, new StorageDiagnostics(database).check().invalidListings());
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM yiyundomain_lease");
        }
        assertEquals(0, count("yiyundomain_lease"));
        assertEquals(1, count("yiyundomain_lease_contract"));
        assertEquals(1, new StorageDiagnostics(database).check().invalidListings());
    }

    /// 身份册单独保存；别的服务器先改过时指出是谁的，整个事务回滚。
    @Test
    void rolesAreStoredPerPlayerAndDetectConflicts() throws Exception {
        DomainSnapshot empty = Fixtures.empty();
        var team = new cn.chlchun.yiyundomain.core.model.Authority.Team(UUID.randomUUID(), "Builders", Map.of(BOB, Long.MAX_VALUE));
        var authority = cn.chlchun.yiyundomain.core.model.Authority.EMPTY.update(team, false)
                .power("friend", cn.chlchun.yiyundomain.api.Management.INVITE, cn.chlchun.yiyundomain.api.flag.TriState.ALLOW)
                .bind(top("Farm", ALICE, column(10, 10, 30, 30)), team.key(), new RoleId("friend"));
        RoleBook first = empty.roles(ALICE).withAuthority(authority).with(new MemberRole(RoleId.random(), "工人 😀", "minecraft:brick",
                RuleSet.builder().allow(BuiltinFlags.BUILD).deny(FlagKey.of("gone-addon", "spell")).build())).withVersion(1);
        DomainSnapshot created = commit(empty, ChangeSet.builder().roles(first).build(), "role");
        RoleBook second = first.without(new RoleId("builder")).withNewcomer(RoleId.VISITOR).withVersion(2);
        commit(created, ChangeSet.builder().roles(second).build(), "role");
        assertEquals(List.of(second), store.loadRoles(List.of(ALICE, BOB)));
        assertEquals(Map.of(ALICE, 2L), new JdbcNetworkStore(database).roleVersions());

        Domain town = top("Town", ALICE, column(0, 0, 9, 9));
        for (DomainSnapshot stale : List.of(created, empty)) {
            RoleBook late = first.withVersion(stale.roles(ALICE).version() + 1);
            ConflictException conflict = assertThrows(ConflictException.class, () -> store.commit(stale,
                    new Commit(ChangeSet.builder().upsert(DomainRecord.of(town)).roles(late).build(), history("stale"))));
            assertEquals(Set.of(ALICE), conflict.owners());
            assertTrue(store.loadAll().isEmpty());
        }
    }

    /// 普通子领地第一次挂牌：在同一次修改里变成独立子领地。
    @Test
    void anOrdinarySubdomainCanBeListedForRent() throws StoreException, ConflictException {
        Domain town = top("Town", ALICE, column(0, 0, 63, 63));
        Domain flat = child("flat", town, column(5, 5, 10, 10));
        DomainSnapshot s = commit(Fixtures.empty(), ChangeSet.upsertAll(List.of(DomainRecord.of(town), DomainRecord.of(flat))), "create");
        Rental terms = Rental.terms(flat.id(), Money.of("10"), Duration.ofDays(7), 4, false, null, 0, false);
        DomainRecord listed = DomainRecord.of(flat.withSettings(DomainSettings.INDEPENDENT, NOW)).withRental(terms);
        s = commit(s, ChangeSet.upsert(listed), "rent.list");
        // 撤下挂牌，同时恢复继承。
        commit(s, ChangeSet.upsert(DomainRecord.of(listed.domain().withSettings(DomainSettings.DEFAULT, NOW))), "rent.withdraw");
        assertEquals(0, count("yiyundomain_rental"));
    }

    /// 收件箱、申请、模板和领地修改在同一个事务里：失败时一起回滚。
    @Test
    void mailAndTemplatesShareTheTransaction() throws StoreException, ConflictException {
        Domain town = top("Town", ALICE, column(0, 0, 9, 9));
        DomainRequest join = new DomainRequest(Fixtures.newId().value(), DomainRequest.Kind.JOIN, town.id(), BOB, null,
                null, "你好 😀", DomainRequest.Status.PENDING, NOW, NOW.plusSeconds(60), null, null);
        DomainRequest ask = new DomainRequest(Fixtures.newId().value(), DomainRequest.Kind.PERMISSION, town.id(), BOB,
                null, BuiltinFlags.BUILD, "", DomainRequest.Status.PENDING, NOW, NOW.plusSeconds(60), null, null);
        Notice notice = Notice.of("yiyundomain.notice.join").domain(town).player("player", BOB)
                .money("price", Money.of("1.50")).time("at", NOW).text("text", "a:b\"c");
        InboxEntry linked = InboxEntry.of(ALICE, notice, NOW).forRequest(join.id());
        InboxEntry offer = InboxEntry.of(CAROL, notice, NOW).forOffer(town.id());
        Template template = new Template(TemplateId.random(), ALICE, "朋友",
                RuleSet.builder().allow(BuiltinFlags.BUILD).deny(BuiltinFlags.CONTAINER).build());
        SideEffects effects = SideEffects.builder().request(join).request(ask).send(linked).send(offer)
                .template(template).build();
        HistoryEntry history = new HistoryEntry(town.id(), Actor.system(), "create", NOW);
        List<Payment> payments = List.of(Payment.transfer("sale", BOB, ALICE, Money.of("10"), Money.of("1")));

        Domain clash = top("tOWN", BOB, column(200, 0, 209, 9));
        assertThrows(StoreException.class, () -> store.commit(Fixtures.empty(), new Commit(ChangeSet.upsertAll(
                List.of(DomainRecord.of(town), DomainRecord.of(clash))), effects, payments, history)));
        assertTrue(store.loadMail().isEmpty());

        store.commit(Fixtures.empty(), new Commit(ChangeSet.upsert(DomainRecord.of(town)), effects, payments, history));
        Mailbox loaded = new Mailbox();
        loaded.apply(store.loadMail());
        assertEquals(List.of(linked), loaded.inbox(ALICE));
        assertEquals(List.of(offer), loaded.inbox(CAROL));
        assertEquals(Set.of(join, ask), Set.copyOf(loaded.requests()));
        assertEquals(List.of(template), loaded.templates(ALICE));

        var scope = SideEffects.builder().removeRequest(ask.id()).remove(offer).removeTemplate(template).build().scope();
        var partial = store.loadMail(scope);
        assertEquals(List.of(offer), partial.inbox());
        assertEquals(List.of(ask), partial.requests());
        assertEquals(List.of(template), partial.templates());

        DomainRequest resolved = join.resolved(DomainRequest.Status.APPROVED, ALICE, NOW.plusSeconds(1));
        store.commit(Fixtures.empty(), new Commit(ChangeSet.builder().build(), SideEffects.builder().request(resolved)
                .removeRequest(ask.id()).send(linked.asRead()).remove(offer).removeTemplate(template).build(),
                List.of(), history));
        Mailbox updated = new Mailbox();
        updated.apply(store.loadMail());
        assertEquals(List.of(linked.asRead()), updated.inbox(ALICE));
        assertTrue(updated.inbox(CAROL).isEmpty());
        assertEquals(List.of(resolved), List.copyOf(updated.requests()));
        assertTrue(updated.templates(ALICE).isEmpty());
        loaded.replace(scope, store.loadMail(scope));
        assertTrue(loaded.inbox(CAROL).isEmpty());
        assertTrue(loaded.templates(ALICE).isEmpty());
        assertNull(loaded.request(ask.id()));
        assertEquals(List.of(linked), loaded.inbox(ALICE));
        assertEquals(join, loaded.request(join.id()));
        assertEquals(0, count("yiyundomain_template_rule"));
        assertEquals(1, count("yiyundomain_history"));
    }

    @Test
    void updatesRemovalsAndRuleChangesAreWrittenIncrementally() throws StoreException, ConflictException {
        DomainRecord town = full();
        DomainSnapshot s = commit(Fixtures.empty(), ChangeSet.upsert(town), "create");
        s = commit(s, ChangeSet.upsert(town.withDomain(town.domain().withRules(RuleSet.EMPTY,
                RuleSet.builder().allow(BuiltinFlags.BUILD).build(), NOW))), "rule");
        s = commit(s, ChangeSet.upsert(s.record(town.domain().id()).withoutMember(CAROL)), "member.remove");
        DomainRecord open = s.record(town.domain().id());
        s = commit(s, Holds.settle(s, ChangeSet.upsert(open.withDomain(Holds.lock(open.domain(), NOW))), NOW), "freeze");
        assertEquals(Set.of(FreezeReason.ADMIN), s.domain(town.domain().id()).freezeReasons());
        s = commit(s, LifecyclePlanner.archive(s, town.domain().id(), NOW).changes(s), "archive");
        s = commit(s, LifecyclePlanner.delete(s, town.domain().id(), NOW).changes(s), "purge");
        assertEquals(0, s.size());
        assertEquals(6, count("yiyundomain_history"));
        for (String table : List.of("domain_rule", "member_rule", "member", "attachment")) {
            assertEquals(0, count("yiyundomain_" + table), table);
        }
    }

    @Test
    void namesAreUniqueIgnoringCaseAndFailedCommitsRollBack() throws StoreException, ConflictException {
        Domain a = top("Town", ALICE, column(0, 0, 9, 9));
        DomainSnapshot s = commit(Fixtures.empty(), ChangeSet.upsert(DomainRecord.of(a)), "create");
        Domain ok = top("other", BOB, column(100, 0, 109, 9));
        Domain clash = top("tOWN", BOB, column(200, 0, 209, 9));
        // 绕过快照的检查，直接验证数据库约束：第一条成功、第二条失败，整个事务都要回滚。
        ConflictException conflict = assertThrows(ConflictException.class, () -> store.commit(Fixtures.empty(),
                new Commit(ChangeSet.upsertAll(List.of(DomainRecord.of(ok), DomainRecord.of(clash))),
                        new HistoryEntry(ok.id(), Actor.system(), "create", NOW))));
        assertEquals(List.of(a.id()), conflict.domains());
        assertEquals("tOWN", conflict.name());
        assertStored(s);
        assertEquals(1, count("yiyundomain_history"));
        // 只有重音不同的名称是两个名称，各数据库行为一致。
        commit(s, ChangeSet.upsert(DomainRecord.of(top("tówn", BOB, column(300, 0, 309, 9)))), "create");
    }

    @Test
    void staleVersionsAreRejectedAsAWhole() throws StoreException, ConflictException {
        Domain a = top("a", ALICE, column(0, 0, 9, 9));
        Domain b = top("b", ALICE, column(100, 0, 109, 9));
        DomainSnapshot old = commit(Fixtures.empty(), ChangeSet.upsertAll(List.of(DomainRecord.of(a), DomainRecord.of(b))), "create");
        DomainSnapshot current = commit(old, ChangeSet.upsert(DomainRecord.of(b.update(NOW, e -> e.name("b2")))), "rename");
        // 另一台服务器还拿着旧版本：a 没有冲突，但同一次提交里的 b 有。
        ConflictException conflict = assertThrows(ConflictException.class, () -> store.commit(old, new Commit(
                ChangeSet.upsertAll(List.of(DomainRecord.of(a.update(NOW, e -> e.name("a2"))),
                        DomainRecord.of(b.update(NOW, e -> e.name("b3"))))),
                new HistoryEntry(a.id(), Actor.system(), "rename", NOW))));
        assertEquals(List.of(b.id()), conflict.domains());
        assertThrows(ConflictException.class, () -> store.commit(old, new Commit(
                ChangeSet.builder().remove(b.id()).build(), new HistoryEntry(b.id(), Actor.system(), "delete", NOW))));
        assertStored(current);
        assertEquals(List.of(current.record(b.id())), store.load(List.of(b.id(), Fixtures.newId())));
    }

    @Test
    void paidLeaseReopensWithTheSameEscrowAndSettlesExactlyOnce() throws Exception {
        DomainRecord town = full();
        Domain flat = child("paid", town.domain(), box(0, 0, 0, 20, 20, 20)).withSettings(DomainSettings.INDEPENDENT, NOW);
        DomainSnapshot initial = commit(Fixtures.empty(), ChangeSet.upsertAll(List.of(town, DomainRecord.of(flat))), "create");
        TestTreasury treasury = new TestTreasury();
        treasury.set(BOB, "100");
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        DomainWriter writer = new DomainWriter(store, initial, clock, 16, treasury, new Mailbox());
        DomainService service = new DomainService(writer, SERVER, DomainRules.defaults());
        TradePolicy policy = new TradePolicy(true, true, Money.ZERO, Money.of("2000"), BigDecimal.ZERO, Duration.ZERO,
                Duration.ofDays(7), false, Duration.ofHours(1), false, Duration.ofDays(7), Duration.ZERO, Duration.ofHours(1), false, true);
        service.policies(new Policies(PricePolicy.FREE, policy, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED, MailPolicy.DEFAULT, _ -> BigDecimal.ONE));
        RentalService rentals = new RentalService(service);
        LeasePlan plan = new LeasePlan(1, 0, null, true, Duration.ZERO, Duration.ZERO, false, Money.of("15"), Money.ZERO, true);
        Rental draft = Rental.terms(flat.id(), Money.of("20"), Duration.ofHours(1), 4, true, null, 0, false)
                .offered(MarketListing.open(NOW, Duration.ofDays(7), BOB), plan);
        Actor tenant = Actor.player(BOB, "Bob");
        writer.start();
        try {
            assertTrue(rentals.list(Actor.player(ALICE, "Alice"), draft).join().isOk());
            assertTrue(rentals.rent(tenant, writer.snapshot().record(flat.id()).rental(), 2, false).join().isOk());
            assertEquals(new StorageDiagnostics.Escrow(1, Money.of("15")), new StorageDiagnostics(database).escrow());
            assertFalse(new StorageDiagnostics(database).check().hasErrors());
            new HistoryStore(database).purge(null, Instant.now().plusSeconds(60), Instant.now().plusSeconds(60), 1);
            assertEquals(2, count("yiyundomain_payment"));
            assertEquals(1, count("yiyundomain_lease_contract"));
            assertEquals(0, treasury.balance(BOB).compareTo(new BigDecimal("45")));
            assertEquals(0, treasury.balance(ALICE).compareTo(new BigDecimal("40")));
            assertStored(writer.snapshot());
        } finally {
            assertTrue(writer.stop(Duration.ofSeconds(10)));
        }
        DomainSnapshot loaded = Fixtures.empty().apply(ChangeSet.upsertAll(store.loadAll()));
        DomainWriter restarted = new DomainWriter(store, loaded, clock, 16, treasury, new Mailbox());
        RentalService resumed = new RentalService(new DomainService(restarted, SERVER, DomainRules.defaults()));
        restarted.start();
        try {
            assertTrue(resumed.quit(tenant, flat.id()).join().isOk());
            assertFalse(resumed.quit(tenant, flat.id()).join().isOk());
            assertEquals(new StorageDiagnostics.Escrow(0, Money.ZERO), new StorageDiagnostics(database).escrow());
            assertEquals(0, treasury.balance(BOB).compareTo(new BigDecimal("60")));
            assertEquals(3, count("yiyundomain_payment"));
            assertTrue(new StorageDiagnostics(database).pending(0, 10).isEmpty());
            var invoice = new HistoryStore(database).invoices(BOB, 0, 1).getFirst();
            assertEquals(4000, invoice.amountMinor());
            assertEquals("SETTLED", invoice.status());
            assertEquals("rent.quit", invoice.endedBy());
        } finally {
            assertTrue(restarted.stop(Duration.ofSeconds(10)));
        }
    }

    @Test
    void leaseInvoicesSurviveRenewalClosureAndDeletionWithoutAppearingInOtherAccounts() throws Exception {
        DomainRecord town = full();
        Domain flat = child("ledger", town.domain(), box(0, 0, 0, 20, 20, 20)).withSettings(DomainSettings.INDEPENDENT, NOW);
        LeasePlan plan = new LeasePlan(1, 5, NOW.plusSeconds(20000), true, Duration.ofMinutes(15), Duration.ofMinutes(20), true,
                Money.of("23.45"), Money.of("50"), false);
        Rental offer = Rental.terms(flat.id(), Money.of("10.01"), Duration.ofHours(1), 4, true, null, 0, false)
                .offered(MarketListing.open(NOW, Duration.ofDays(2), BOB), plan);
        Lease lease = Lease.starting(BOB, RuleSet.EMPTY, NOW, NOW.plusSeconds(3600), true)
                .withLimit(new RenewalLimit(Money.of("100.10"), Money.of("50")));
        DomainRecord rented = DomainRecord.of(flat).withRental(offer.with(lease));
        DomainSnapshot signed = commit(Fixtures.empty(), ChangeSet.upsertAll(List.of(town, rented)), "rent");
        DomainRecord renewed = rented.withRental(offer.with(lease.renewed(NOW.plusSeconds(10800), Money.ZERO)))
                .withDomain(flat.update(NOW.plusSeconds(10), _ -> {}));
        DomainSnapshot paid = commit(signed, ChangeSet.upsert(renewed), "rent.renew", NOW.plusSeconds(10));
        commit(paid, ChangeSet.builder().remove(flat.id()).build(), "rent.quit", NOW.plusSeconds(20));
        HistoryStore history = new HistoryStore(database);
        var bills = history.invoices(BOB, 0, 10);
        assertEquals(2, bills.size());
        assertEquals(2002L, bills.getFirst().amountMinor());
        assertEquals(1001L, bills.getLast().amountMinor());
        assertNull(bills.getFirst().status());
        assertNull(bills.getLast().status());
        assertEquals(lease.contractId(), bills.getFirst().contract());
        assertEquals("rent.quit", bills.getFirst().endedBy());
        assertEquals(bills, history.invoices(ALICE, 0, 10));
        assertEquals(List.of(bills.getLast()), history.invoices(BOB, 1, 1));
        assertEquals(List.of(bills.getFirst()), history.invoicesAfter(BOB, null, 1));
        assertEquals(List.of(bills.getLast()), history.invoicesAfter(ALICE, bills.getFirst().cursor(), 10));
        assertTrue(history.invoicesAfter(BOB, bills.getLast().cursor(), 10).isEmpty());
        assertTrue(history.invoices(CAROL, 0, 10).isEmpty());
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE yiyundomain_lease_invoice SET payee_id = (SELECT tenant_id FROM yiyundomain_lease_contract)");
        }
        assertEquals(2, history.invoices(BOB, 0, 10).size());
        assertTrue(history.invoices(ALICE, 0, 10).isEmpty());
        history.purge(NOW.plusSeconds(21), null, null, 1);
        assertEquals(2, history.invoices(BOB, 0, 10).size());
        assertEquals(0, count("yiyundomain_history"));
        assertEquals(0, count("yiyundomain_market_listing"));
        assertEquals(0, new StorageDiagnostics(database).check().invalidListings());
        history.purge(NOW.plusSeconds(21));
        assertTrue(history.invoices(BOB, 0, 10).isEmpty());
        assertEquals(0, count("yiyundomain_lease_contract"));
    }

    @Test
    void rulesKeepTheirDictionaryIdsAndLeaseChildrenFollowTheLease() throws Exception {
        DomainRecord town = full();
        Domain flat = child("flat", town.domain(), box(0, 0, 0, 20, 20, 20)).withSettings(DomainSettings.INDEPENDENT, NOW);
        Lease lease = Lease.starting(BOB, RuleSet.builder().allow(BuiltinFlags.BUILD).build(), NOW, NOW.plusSeconds(60), true)
                .withGuest(CAROL);
        Rental terms = Rental.terms(flat.id(), Money.of("0.01"), Duration.ofDays(1), 2, true, null, 1, true);
        DomainRecord rented = DomainRecord.of(flat).withRental(terms.with(lease));
        DomainSnapshot start = commit(Fixtures.empty(), ChangeSet.upsertAll(List.of(town, rented)), "create");
        int flags = count("yiyundomain_flag");
        assertEquals(1, count("yiyundomain_lease_rule"));
        assertEquals(1, count("yiyundomain_lease_guest"));
        DomainRecord changed = rented.withRental(terms.with(lease.withRules(RuleSet.builder().deny(BuiltinFlags.BUILD).build())
                .withoutGuest(CAROL))).withDomain(flat.update(NOW.plusSeconds(1), _ -> { }));
        DomainSnapshot updated = commit(start, ChangeSet.upsert(changed), "update");
        assertEquals(0, count("yiyundomain_lease_guest"));
        DomainRecord vacant = changed.withRental(terms).withDomain(changed.domain().update(NOW.plusSeconds(2), _ -> { }));
        commit(updated, ChangeSet.upsert(vacant), "vacate");
        assertEquals(0, count("yiyundomain_lease_rule"));
        assertEquals(0, count("yiyundomain_lease"));
        assertEquals(1, count("yiyundomain_rental"));
        assertEquals(flags, count("yiyundomain_flag"));
        assertEquals(0, new StorageDiagnostics(database).check().hierarchyErrors());
    }

    @Test
    void replacedInstanceCannotWriteEvenBeforeItsNextHeartbeat() throws Exception {
        ServerRecord first = new ServerRecord(SERVER, "first", UUID.randomUUID(), NOW, true, 1);
        ServerRecord second = new ServerRecord(SERVER, "second", UUID.randomUUID(), NOW.plusSeconds(10), true, 1);
        JdbcNetworkStore network = new JdbcNetworkStore(database);
        assertTrue(network.heartbeat(first, null));
        assertTrue(network.heartbeat(second, first));
        assertFalse(network.heartbeat(first, first));
        JdbcDomainStore stale = new JdbcDomainStore(database, new CommitEncoder() {
            @Override
            public UUID instanceId() {
                return first.instance();
            }

            @Override
            public OutboxMessage encode(DomainSnapshot before, Commit commit) {
                throw new AssertionError("replaced instance must not publish");
            }
        });
        DomainSnapshot empty = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE, SERVER);
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        Commit create = new Commit(ChangeSet.upsert(DomainRecord.of(town)), history("create"));
        assertThrows(StoreException.class, () -> stale.commit(empty, create));
        assertTrue(store.loadAll().isEmpty());
    }

    @Test
    void anOptionalWithdrawalCanBeCoveredByTheServer() throws Exception {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        HistoryEntry entry = new HistoryEntry(town.id(), Actor.system(), "refund", NOW);
        Payment planned = new Payment("refund", ALICE, BOB, Money.of("1.23"), Money.ZERO, true);
        Commit charge = new Commit(ChangeSet.upsert(DomainRecord.of(town)), SideEffects.NONE, List.of(planned), entry);
        store.reservePayments(List.of(charge));
        Payment actual = new Payment("refund", null, BOB, planned.amount(), Money.ZERO, true);
        store.commit(Fixtures.empty(), charge.with(List.of(actual)));
        StorageDiagnostics diagnostics = new StorageDiagnostics(database);
        var line = diagnostics.pending(0, 1).getFirst();
        assertNull(line.payer());
        assertEquals(BOB, line.payee());
        assertEquals(PaymentState.COMMITTED, line.state());
        store.paymentState(entry.operationId(), 0, PaymentState.SETTLED);
        assertEquals(0, diagnostics.status().pending());
    }

    @Test
    void scopedQuotaRejectsAStaleOwnerSnapshot() throws Exception {
        DomainSnapshot empty = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE, SERVER);
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        Domain other = top("other", ALICE, column(22, 0, 29, 9));
        Commit first = new Commit(ChangeSet.upsert(DomainRecord.of(town)), SideEffects.NONE, List.of(), history("first"), ALICE);
        Commit second = new Commit(ChangeSet.upsert(DomainRecord.of(other)), SideEffects.NONE, List.of(), history("second"), ALICE);
        store.commit(empty, first);
        assertThrows(ConflictException.class, () -> store.commit(empty, second));
        assertEquals(1, store.loadAll().size());
        store.commit(empty.apply(first.changes()), second);
        assertEquals(2, store.loadAll().size());
    }

    @Test
    void aBatchPublishesEveryMessageOnlyAfterCommitAndDoesNotLeaveSequenceGaps() throws Exception {
        List<OutboxMessage> sent = new ArrayList<>();
        JdbcDomainStore sending = new JdbcDomainStore(database, new CommitEncoder() {
            @Override
            public OutboxMessage encode(DomainSnapshot before, Commit commit) {
                return new OutboxMessage(commit.history().operationId(), SERVER, commit.history().action(), NOW);
            }

            @Override
            public void committed(OutboxMessage message) {
                sent.add(message);
            }
        });
        DomainSnapshot empty = Fixtures.empty();
        Commit first = new Commit(ChangeSet.upsert(DomainRecord.of(top("one", ALICE, column(0, 0, 9, 9)))), history("first"));
        Commit second = new Commit(ChangeSet.upsert(DomainRecord.of(top("two", BOB, column(22, 0, 29, 9)))), history("second"));
        Step start = new Step(empty, first);
        assertThrows(StoreException.class, () -> sending.commitAll(List.of(start, start)));
        assertTrue(sent.isEmpty());
        sending.commitAll(List.of(start, new Step(empty.apply(first.changes()), second)));
        assertEquals(List.of("first", "second"), sent.stream().map(OutboxMessage::payload).toList());
        var delta = new JdbcNetworkStore(database).delta(new ServerId("peer"), 2);
        assertEquals(Map.of(SERVER, 2L), delta.heads());
        assertEquals(sent, delta.messages());
    }

    @Test
    void paymentFeesMustStayBetweenZeroAndTheAmount() throws Exception {
        var charge = new Commit(ChangeSet.builder().build(), SideEffects.NONE,
                List.of(Payment.transfer("rent", ALICE, BOB, Money.of("1.23"), Money.of("0.01"))), history("rent"));
        store.reservePayments(List.of(charge));
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement()) {
            assertEquals(1, statement.executeUpdate("UPDATE yiyundomain_payment SET fee_minor = 0"));
            assertEquals(1, statement.executeUpdate("UPDATE yiyundomain_payment SET fee_minor = amount_minor"));
            assertThrows(java.sql.SQLException.class, () -> statement.executeUpdate("UPDATE yiyundomain_payment SET fee_minor = -1"));
            assertThrows(java.sql.SQLException.class, () -> statement.executeUpdate("UPDATE yiyundomain_payment SET fee_minor = amount_minor + 1"));
            try (var rows = statement.executeQuery("SELECT fee_minor FROM yiyundomain_payment")) {
                assertTrue(rows.next());
                assertEquals(123L, rows.getLong(1));
            }
        }
    }

    @Test
    void paymentIntentsAreDurableAndFinalStatesCannotBeReplayed() throws Exception {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        HistoryEntry entry = new HistoryEntry(town.id(), Actor.system(), "test", NOW);
        Payment charge = Payment.transfer("rent", ALICE, BOB, Money.of("123.4500"), Money.of("1.01"));
        Commit commit = new Commit(ChangeSet.upsert(DomainRecord.of(town)), SideEffects.NONE, List.of(charge), entry);
        store.reservePayments(List.of(commit));
        assertThrows(StoreException.class, () -> store.reservePayments(List.of(commit)));
        store.commit(Fixtures.empty(), commit);
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT amount_minor, fee_minor, status FROM yiyundomain_payment")) {
            assertTrue(rows.next());
            assertEquals(12345L, rows.getLong("amount_minor"));
            assertEquals(101L, rows.getLong("fee_minor"));
            assertEquals("COMMITTED", rows.getString("status"));
            assertFalse(rows.next());
        }
        StorageDiagnostics diagnostics = new StorageDiagnostics(database);
        assertEquals(1, diagnostics.status().pending());
        assertEquals(1, diagnostics.status().domains());
        assertEquals(0, diagnostics.check().hierarchyErrors());
        assertEquals(database.dialect() == Dialect.SQLITE ? 0 : -1, diagnostics.check().foreignKeyErrors());
        assertEquals(charge.amount(), diagnostics.pending(0, 10).getFirst().amount());
        var report = diagnostics.finance(0, 10);
        assertEquals(1, report.pending());
        assertEquals(diagnostics.pending(0, 10), report.lines());
        assertTrue(diagnostics.finance(1, 10).lines().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> diagnostics.finance(0, 0));
        assertTrue(diagnostics.pending(1, 10).isEmpty());
        store.paymentState(entry.operationId(), 0, PaymentState.UNCERTAIN);
        assertThrows(StoreException.class, () -> store.paymentState(entry.operationId(), 0, PaymentState.SETTLED));
        new HistoryStore(database).purge(Instant.now().plusSeconds(1));
        try (var connection = database.shared().getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT payment.status, op.action FROM yiyundomain_payment payment "
                     + "JOIN yiyundomain_operation op ON op.id = payment.operation_id")) {
            assertTrue(rows.next());
            assertEquals("UNCERTAIN", rows.getString("status"));
            assertEquals("test", rows.getString("action"));
        }
    }

    @Test
    void networkTablesWork() throws StoreException, ConflictException {
        JdbcNetworkStore network = new JdbcNetworkStore(database);
        UUID first = UUID.randomUUID();
        ServerRecord record = new ServerRecord(SERVER, "生存 1", first, NOW, true, 1);
        assertTrue(network.heartbeat(record, null));
        assertTrue(network.heartbeat(record, record));
        ServerRecord other = new ServerRecord(SERVER, "other", UUID.randomUUID(), NOW.plusSeconds(1), true, 1);
        assertFalse(network.heartbeat(other, null));
        assertFalse(network.heartbeat(other, other));
        assertEquals(List.of(record), network.servers());
        network.leave(SERVER, UUID.randomUUID());
        assertEquals(List.of(record), network.servers(), "只清除自己这次启动的心跳");
        network.leave(SERVER, first);
        assertEquals(Instant.EPOCH, network.servers().getFirst().heartbeat());
        WorldRecord world = new WorldRecord(SERVER, WORLD, "world", new WorldBounds(-64, 319));
        network.worlds(SERVER, List.of(world));
        network.worlds(SERVER, List.of(world));
        assertEquals(List.of(world), network.worlds());
        network.forget(SERVER);
        assertTrue(network.servers().isEmpty() && network.worlds().isEmpty());

        // 发件箱和业务数据在同一个事务里。
        OutboxMessage message = new OutboxMessage(UUID.randomUUID(), SERVER, "内容 😀", NOW);
        JdbcDomainStore sending = new JdbcDomainStore(database, (_, _) -> message);
        Domain a = top("a", ALICE, column(0, 0, 9, 9));
        sending.commit(Fixtures.empty(), new Commit(ChangeSet.upsert(DomainRecord.of(a)),
                new HistoryEntry(a.id(), Actor.system(), "create", NOW)));
        assertEquals(List.of(message), network.unpublished(SERVER));
        network.published(List.of(message.id()), NOW);
        assertTrue(network.unpublished(SERVER).isEmpty());
        network.enqueue(message);
        assertEquals(List.of(message), network.outbox(NOW));
        ServerId consumer = new ServerId("consumer");
        var delta = network.delta(consumer, 1);
        assertEquals(List.of(message), delta.messages());
        assertEquals(Map.of(SERVER, 1L), delta.heads());
        assertTrue(network.delta(consumer, 0).gap());
        assertTrue(network.delta(SERVER, 1).messages().isEmpty());
        network.acknowledge(consumer, delta.heads());
        network.acknowledge(consumer, Map.of(SERVER, 0L));
        assertTrue(network.delta(consumer, 1).heads().isEmpty());
        network.purge(NOW.plusMillis(1));
        assertTrue(network.delta(new ServerId("late"), 1).gap());
        assertTrue(network.outbox(Instant.EPOCH).isEmpty());
        assertEquals(Map.of(a.id(), a.version()), network.versions());

        Ticket ticket = new Ticket(UUID.randomUUID(), ALICE, a.id(), SERVER, new ServerId("b"), Ticket.Action.RESIZE, true,
                Money.of("12.50"), NOW.plusSeconds(10));
        network.offer(new Ticket(UUID.randomUUID(), ALICE, a.id(), SERVER, SERVER, Ticket.Action.NONE, false, Money.ZERO, NOW));
        network.offer(ticket);
        assertNull(network.take(ALICE, SERVER), "旧票据已经被替换");
        assertEquals(ticket, network.take(ALICE, new ServerId("b")));
        assertNull(network.take(ALICE, new ServerId("b")));
        assertFalse(network.cancel(ticket.id()));
    }

    @Test
    void historyRecordsWhereAndHowAChangeWasMade() throws StoreException, ConflictException {
        Domain a = top("a", ALICE, column(0, 0, 9, 9));
        DomainSnapshot s = commit(Fixtures.empty(), ChangeSet.upsert(DomainRecord.of(a)), "create");
        Actor admin = Actor.player(BOB, "Bob").via(new ServerId("lobby"), Actor.Mode.STEWARD, true);
        ChangeSet rename = ChangeSet.upsert(DomainRecord.of(a.update(NOW, e -> e.name("a2"))));
        store.commit(s, new Commit(rename, new HistoryEntry(a.id(), admin, "rename", NOW.plusSeconds(1))));
        // 只有收支的操作（传送费）也有记录，只有排期变化的没有。
        DomainSnapshot renamed = s.apply(rename);
        store.commit(renamed, new Commit(ChangeSet.builder().build(), SideEffects.NONE,
                List.of(Payment.charge("teleport", ALICE, Money.of("5"))),
                new HistoryEntry(a.id(), Actor.player(ALICE, "Alice"), "teleport.fee", NOW.plusSeconds(2))));
        DomainRecord current = renamed.record(a.id());
        store.commit(renamed, new Commit(ChangeSet.upsert(current.withUpkeep(Upkeep.none(a.id()).scheduled(NOW))
                .withDomain(current.domain().update(NOW, _ -> { }))),
                new HistoryEntry(a.id(), Actor.system(), "upkeep.schedule", NOW.plusSeconds(3))));
        HistoryStore history = new HistoryStore(database);
        List<HistoryStore.Line> lines = history.lines(a.id(), 10);
        assertEquals(List.of("teleport.fee Alice s1 LOCAL [] false", "rename Bob lobby STEWARD [LOOK] true",
                "create Alice s1 LOCAL [LOOK, BOUNDS, INHERITANCE, OWNER, STATE] false"), lines.stream()
                .map(line -> line.action() + " " + line.actor() + " " + line.origin().value().replace(SERVER.value(), "s1") + " "
                        + line.mode() + " " + line.topics() + " " + line.reversible()).toList());
        assertEquals(1, history.lines(a.id(), 1).size());
        assertEquals(NOW.plusSeconds(2), lines.getFirst().at());
        var page = history.query(new DomainHistory.Query(a.id(), BOB, "rename", "lobby", NOW.plusSeconds(1), NOW.plusSeconds(2), 0, 10));
        assertEquals(1, page.size());
        assertEquals(lines.get(1).id(), page.getFirst().id());
        assertEquals(BOB, page.getFirst().actorId().orElseThrow());
        assertEquals("STEWARD", page.getFirst().mode());
        assertEquals(page, history.query(new DomainHistory.Query(null, null, null, null, NOW, null, 1, 1)));
        assertTrue(history.query(new DomainHistory.Query(null, BOB, null, null, null, NOW.plusSeconds(1), 0, 10)).isEmpty());
        assertTrue(history.query(new DomainHistory.Query(null, null, "' OR 1=1 --", null, null, null, 0, 10)).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new DomainHistory.Query(null, null, null, null, null, null, 0, 101));
        assertEquals(1, history.purge(NOW.plusSeconds(1)));
        assertEquals(2, history.lines(a.id(), 10).size());
    }

    /// 一条记录只存变化的部分；从现在往回推，能得到任何一次修改之前的内容。
    @Test
    void anyEarlierContentCanBeReconstructed() throws StoreException, ConflictException {
        HistoryStore history = new HistoryStore(database);
        DomainRecord first = full();
        DomainId id = first.domain().id();
        DomainSnapshot s = commit(Fixtures.empty(), ChangeSet.upsert(first), "create");
        DomainRecord second = first.withDomain(first.domain().update(NOW.plusSeconds(1), e -> e.name("City").teleport(null)
                .guestRules(RuleSet.builder().allow(BuiltinFlags.BUILD).build())));
        s = commit(s, ChangeSet.upsert(second), "edit", NOW.plusSeconds(1));
        DomainRecord third = second.withoutMember(BOB).withDomain(second.domain().update(NOW.plusSeconds(2),
                e -> e.bounds(column(-10, -10, 9, 9)).displayName(null)));
        s = commit(s, ChangeSet.upsert(third), "resize", NOW.plusSeconds(2));
        List<HistoryStore.Line> lines = history.lines(id, 10);
        assertEquals(List.of(true, true, false), lines.stream().map(HistoryStore.Line::reversible).toList());
        assertEquals(Set.of(HistoryStore.Topic.LOOK, HistoryStore.Topic.BOUNDS, HistoryStore.Topic.MEMBERS), lines.getFirst().topics());
        assertEquals(Revision.of(second), history.before(s.record(id), lines.get(0).id()));
        assertEquals(Revision.of(first), history.before(s.record(id), lines.get(1).id()));
        assertNull(history.before(s.record(id), lines.get(2).id()), "创建之前没有内容");
        assertTrue(payload(lines.get(1).id()).length() < 700, "只存变化的部分");

        // 换过主人之后，不能退回到更早。
        DomainRecord sold = third.withDomain(third.domain().withOwner(BOB, NOW.plusSeconds(3)));
        s = commit(s, ChangeSet.upsert(sold), "sale", NOW.plusSeconds(3));
        assertNull(history.before(s.record(id), lines.getFirst().id()));
        assertTrue(history.lines(id, 10).stream().noneMatch(HistoryStore.Line::reversible));
    }

    /// 连同子领地一起删除时，收支只记一次。
    @Test
    void paymentsAreRecordedOncePerCommit() throws StoreException, ConflictException {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain annex = child("annex", town, box(0, 0, 0, 9, 9, 9));
        Domain shed = child("shed", town, box(20, 0, 20, 29, 9, 29));
        DomainSnapshot s = commit(Fixtures.empty(), ChangeSet.upsertAll(List.of(DomainRecord.of(town), DomainRecord.of(annex),
                DomainRecord.of(shed))), "create");
        store.commit(s, new Commit(LifecyclePlanner.delete(s, town.id(), NOW).changes(s), SideEffects.NONE,
                List.of(Payment.refund("delete", ALICE, Money.of("5"))), new HistoryEntry(town.id(), Actor.system(), "delete", NOW.plusSeconds(1))));
        assertEquals(1, count("yiyundomain_payment"));
        assertEquals(2, count("yiyundomain_operation"));
        assertEquals(6, count("yiyundomain_history"));
        assertEquals(6, new HistoryStore(database).query(new DomainHistory.Query(null, null, null, null, null, null, 0, 10)).size());
    }

    private String payload(UUID line) throws StoreException {
        return database.transaction("读取", connection -> {
            try (var statement = connection.prepareStatement("SELECT payload_version, codec, payload FROM yiyundomain_history WHERE id = ?")) {
                database.dialect().setUuid(statement, 1, line);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    return HistoryPayload.read(rows);
                }
            }
        });
    }

    @Test
    void draftsAndPlayersPersist() throws StoreException, ConflictException {
        JdbcPlayerStore players = new JdbcPlayerStore(database);
        players.seen(ALICE, "Alice", "zh_cn", null, NOW);
        players.seen(ALICE, "Alice2", "en_us", "vip", NOW);
        players.seen(ALICE, "Alice2", "en_us", "vip", NOW);
        assertEquals(Map.of(ALICE, new JdbcPlayerStore.Profile("Alice2", NOW, "en_us", Preferences.DEFAULT, "vip")),
                players.profiles());
        Preferences chosen = new Preferences(Preferences.Ui.CHEST, false, true, Preferences.Terrain.OFF);
        players.savePreferences(ALICE, chosen);
        // 再次上线只更新名称和时间，不影响偏好。
        players.seen(ALICE, "Alice2", "en_us", "vip", NOW);
        players.seen(ALICE, "Old", "zh_cn", null, NOW.minusSeconds(60));
        var imported = new JdbcPlayerStore.Profile("Imported", NOW, "", Preferences.DEFAULT, null);
        players.adopt(Map.of(ALICE, imported, BOB, imported));
        assertEquals(imported, players.profiles().get(BOB));
        assertEquals(new JdbcPlayerStore.Profile("Alice2", NOW, "en_us", chosen, "vip"), players.profiles().get(ALICE));

        Draft selection = new Draft(WORLD, null, 0, box(-5, 0, 0, 9, 9, 9));
        Draft edit = new Draft(WORLD, Fixtures.newId(), 7, box(0, 0, 0, 20, 9, 9));
        players.replaceDrafts(ALICE, SERVER, List.of(selection, edit), NOW);
        assertEquals(Set.of(selection, edit), Set.copyOf(players.drafts(ALICE, SERVER)));
        players.replaceDrafts(ALICE, SERVER, List.of(selection), NOW);
        assertEquals(List.of(selection), players.drafts(ALICE, SERVER));
        var shape = cn.chlchun.yiyundomain.api.domain.DomainShape.of(selection.bounds()).add("扩建", box(10, 0, 0, 14, 5, 6));
        var composite = new Draft(WORLD, null, 0, shape.envelope(), new Draft.Workspace(shape, new Draft.Parent(Fixtures.newId(), 17)));
        players.replaceDrafts(ALICE, SERVER, List.of(composite, edit), Fixtures.NOW);
        assertEquals(Set.of(composite, edit), Set.copyOf(players.drafts(ALICE, SERVER)));
        assertTrue(players.drafts(BOB, SERVER).isEmpty());
    }

    @Test
    void roleAndTemplateEditsLeaveUnchangedRowsAlone() throws Exception {
        var roleId = RoleId.random();
        var templateId = TemplateId.random();
        var rules = RuleSet.builder().allow(BuiltinFlags.BUILD).deny(BuiltinFlags.CONTAINER).build();
        var role = new MemberRole(roleId, "guest", "minecraft:book", rules);
        var template = new Template(templateId, ALICE, "guest", rules);
        var team = new Authority.Team(UUID.randomUUID(), "Builders", Map.of(BOB, Long.MAX_VALUE));
        var book = new RoleBook(ALICE, 1, null, List.of(role), Authority.EMPTY.update(team, false));
        var initial = ChangeSet.builder().roles(book).build();
        store.commit(Fixtures.empty(), new Commit(initial, SideEffects.builder().template(template).build(), List.of(), history("setup")));
        if (settings.dialect() == Dialect.SQLITE) {
            try (var connection = database.shared().getConnection(); var statement = connection.createStatement()) {
                for (String table : List.of("role_rule", "template_rule", "template", "team_member")) {
                    statement.execute("CREATE TRIGGER preserve_" + table + " BEFORE DELETE ON yiyundomain_" + table
                            + " BEGIN SELECT RAISE(ABORT, 'unexpected delete'); END");
                }
                statement.execute("CREATE TRIGGER preserve_policy BEFORE UPDATE OF policy_json ON yiyundomain_role_book "
                        + "BEGIN SELECT RAISE(ABORT, 'unexpected policy rewrite'); END");
            }
        }
        var changed = RuleSet.builder().deny(BuiltinFlags.BUILD).deny(BuiltinFlags.CONTAINER).build();
        var next = book.with(new MemberRole(roleId, "helper", role.icon(), changed)).withVersion(2);
        var edited = new Template(templateId, ALICE, "helper", changed);
        store.commit(Fixtures.empty().apply(initial), new Commit(ChangeSet.builder().roles(next).build(),
                SideEffects.builder().template(edited).build(), List.of(), history("edit")));
        assertEquals(List.of(next), store.loadRoles(List.of(ALICE)));
        assertEquals(List.of(edited), store.loadMail().templates());
        assertEquals(1, count("yiyundomain_team_member"));
    }

    @Test
    void boundedPurgeKeepsOperationsForRemainingHistory() throws Exception {
        List<DomainRecord> records = new ArrayList<>();
        for (int index = 0; index < 19; index++) {
            records.add(DomainRecord.of(top("history" + index, ALICE, column(index * 10, 0, index * 10 + 4, 5))));
        }
        commit(Fixtures.empty(), ChangeSet.upsertAll(records), "create");
        var history = new HistoryStore(database);
        assertEquals(0, history.purge(null, null, null, 1));
        assertEquals(16, history.purge(NOW.plusMillis(1), null, null, 1));
        assertEquals(3, count("yiyundomain_history"));
        assertEquals(1, count("yiyundomain_operation"));
        assertEquals(3, history.purge(NOW.plusMillis(1), null, null, 1));
        assertEquals(0, count("yiyundomain_operation"));
        assertThrows(IllegalArgumentException.class, () -> history.purge(NOW, null, null, 0));
    }

    private int count(String table) throws StoreException, ConflictException {
        return database.transaction("count", connection -> {
            try (var statement = connection.prepareStatement("SELECT COUNT(*) FROM " + table);
                 var rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        });
    }
}
