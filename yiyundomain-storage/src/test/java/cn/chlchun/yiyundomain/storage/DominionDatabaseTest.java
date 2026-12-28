/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.transfer.ImportReport;
import cn.chlchun.yiyundomain.core.transfer.ForeignData;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// 读取 Dominion 的数据库：表结构按 Dominion 4.9.10 的迁移脚本描述重建，只含少量 flag 列。
class DominionDatabaseTest {

    private static final String OWNER = "00000000-0000-0000-0000-000000000a11";
    private static final String MEMBER = "00000000-0000-0000-0000-000000000b0b";

    @TempDir
    private Path directory;

    private DatabaseSettings create(String... statements) throws Exception {
        Path file = directory.resolve("dominion.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
        return DatabaseSettings.sqlite(file);
    }

    private static final String DOMAINS = "CREATE TABLE dominion (id INTEGER PRIMARY KEY AUTOINCREMENT, owner VARCHAR(36), "
            + "name TEXT, world_uid VARCHAR(36), x1 INT, y1 INT, z1 INT, x2 INT, y2 INT, z2 INT, parent_dom_id INT, "
            + "join_message TEXT, leave_message TEXT, tp_location TEXT, color TEXT, server_id INT, "
            + "tnt_explode BOOLEAN NOT NULL DEFAULT 0, place BOOLEAN NOT NULL DEFAULT 0, addon_magic BOOLEAN DEFAULT 1)";

    private ForeignData read(DatabaseSettings settings, @Nullable Integer server) throws Exception {
        try (DominionDatabase database = DominionDatabase.open(settings)) {
            return database.read(server, _ -> new ForeignData.TargetWorld(WORLD, WorldBounds.OVERWORLD));
        }
    }

    @Test
    void readsOnlyClaimsAndOwnerProfiles() throws Exception {
        DatabaseSettings settings = create(DOMAINS,
                "CREATE TABLE dominion_group (id INTEGER PRIMARY KEY, dom_id INT, name TEXT, name_colored TEXT, admin BOOLEAN, place BOOLEAN)",
                "CREATE TABLE dominion_member (id INTEGER PRIMARY KEY, player_uuid VARCHAR(36), dom_id INT, group_id INT, admin BOOLEAN, place BOOLEAN)",
                "CREATE TABLE privilege_template (id INTEGER PRIMARY KEY, creator VARCHAR(36), name TEXT, place BOOLEAN)",
                "CREATE TABLE player_name (id INTEGER PRIMARY KEY, uuid VARCHAR(36), last_known_name TEXT, last_join_at TIMESTAMP)",
                "INSERT INTO dominion VALUES (-1, '" + OWNER + "', 'root', '" + WORLD + "', -2147483648, -2147483648, -2147483648, "
                        + "2147483647, 2147483647, 2147483647, -1, '', '', 'default', '', -1, 0, 0, 0)",
                "INSERT INTO dominion VALUES (1, '" + OWNER + "', '城镇', '" + WORLD + "', 0, -64, 0, 16, 320, 16, -1, "
                        + "'hi', 'bye', '3:70:4:90.0:10.5', '#123456', 1, 1, 0, 1)",
                "INSERT INTO dominion VALUES (2, '" + OWNER + "', 'other-server', '" + WORLD + "', 0, 0, 0, 1, 1, 1, -1, "
                        + "'', '', 'default', '', 2, 0, 0, 0)",
                "INSERT INTO dominion VALUES (3, 'not-a-uuid', 'broken', '" + WORLD + "', 0, 0, 0, 1, 1, 1, -1, "
                        + "'', '', 'default', '', 1, 0, 0, 0)",
                "INSERT INTO dominion_group VALUES (5, 1, 'staff', '&cStaff', 1, 1)",
                "INSERT INTO dominion_member VALUES (1, '" + MEMBER + "', 1, 5, 0, 1)",
                "INSERT INTO dominion_member VALUES (2, '" + MEMBER + "', 2, -1, 0, 1)",
                "INSERT INTO privilege_template VALUES (1, '" + OWNER + "', 'builder', 1)",
                "INSERT INTO player_name VALUES (-1, '00000000-0000-0000-0000-000000000000', 'server', '1970-01-01 00:00:00')",
                "INSERT INTO player_name VALUES (1, '" + OWNER + "', 'Alice', '2026-01-02 03:04:05')",
                "INSERT INTO player_name VALUES (2, '" + MEMBER + "', 'Bob', '2026-01-02 03:04:05')");
        ForeignData data = read(settings, 1);

        assertEquals(1, data.issues().size());
        assertEquals("dominion:3", data.issues().getFirst().subject());
        assertEquals(1, data.domains().size());
        ForeignData.ForeignDomain town = data.domains().getFirst();
        assertEquals(Cuboid.ofCorners(0, -64, 0, 15, 319, 15), town.shape().envelope());
        assertNull(town.parent());
        assertEquals(new Position(3.5, 70, 4.5, 90, 10.5f), town.teleport());
        assertEquals("Alice", data.players().getFirst().name());
        assertEquals(1, data.players().size());
        assertEquals(OWNER, data.players().getFirst().id().toString());
        assertEquals(2, read(settings, null).domains().size());
    }

    /// 更早的版本：世界按名称记录，成员表叫 `player_privilege`，没有其他表。
    @Test
    void readsOldSchema() throws Exception {
        DatabaseSettings settings = create(
                "CREATE TABLE dominion (id INTEGER PRIMARY KEY, owner VARCHAR(36), name TEXT, world TEXT, x1 INT, y1 INT, z1 INT, "
                        + "x2 INT, y2 INT, z2 INT, parent_dom_id INT, join_message TEXT, leave_message TEXT, place BOOLEAN)",
                "CREATE TABLE player_privilege (id INTEGER PRIMARY KEY, player_uuid VARCHAR(36), dom_id INT, place BOOLEAN)",
                "INSERT INTO dominion VALUES (1, '" + OWNER + "', 'old', 'world', 0, 0, 0, 1, 1, 1, -1, 'a', 'b', 1)",
                "INSERT INTO player_privilege VALUES (1, '" + MEMBER + "', 1, 1)");
        ForeignData data = read(settings, null);
        assertEquals(WORLD, data.domains().getFirst().world().id());
        assertEquals(1, data.domains().getFirst().shape().volume());
        assertEquals(0, data.players().size());
        assertThrows(StoreException.class, () -> read(settings, 1));
    }

    @Test
    void missingProfileColumnsDoNotBlockOwnership() throws Exception {
        DatabaseSettings settings = create(DOMAINS, "CREATE TABLE player_name (uuid TEXT)",
                "INSERT INTO dominion(id,owner,name,world_uid,x1,y1,z1,x2,y2,z2,parent_dom_id) VALUES "
                        + "(1,'" + OWNER + "','town','" + WORLD + "',0,0,0,1,1,1,-1)");
        ForeignData data = read(settings, null);
        assertEquals(OWNER, data.domains().getFirst().owner().toString());
        assertEquals(WORLD.toString(), data.domains().getFirst().sourceWorld());
        assertEquals(ImportReport.Kind.PROFILE, data.issues().getFirst().kind());
    }

    @Test
    void neverWrites() throws Exception {
        DatabaseSettings settings = create(DOMAINS);
        byte[] before = Files.readAllBytes(directory.resolve("dominion.db"));
        read(settings, null);
        assertArrayEquals(before, Files.readAllBytes(directory.resolve("dominion.db")));
        assertThrows(StoreException.class, () -> DominionDatabase.open(DatabaseSettings.sqlite(directory.resolve("missing.db"))));
    }

    @Test
    void dropsBadTeleportButNotClaimAndRejectsEmptyBounds() throws Exception {
        DatabaseSettings settings = create(DOMAINS,
                "INSERT INTO dominion(id,owner,name,world_uid,x1,y1,z1,x2,y2,z2,parent_dom_id,tp_location) VALUES "
                        + "(1,'" + OWNER + "','ok','" + WORLD + "',0,0,0,1,1,1,-1,'bad'),"
                        + "(2,'" + OWNER + "','empty','" + WORLD + "',0,0,0,0,1,1,-1,'default')");
        ForeignData data = read(settings, null);
        assertEquals(1, data.domains().size());
        assertNull(data.domains().getFirst().teleport());
        assertEquals(ImportReport.Kind.TELEPORT, data.issues().getFirst().kind());
        assertEquals(ImportReport.Kind.BROKEN, data.issues().getLast().kind());
    }
}
