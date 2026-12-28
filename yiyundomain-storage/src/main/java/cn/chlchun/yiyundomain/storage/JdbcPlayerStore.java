/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 玩家资料（名称、最后在线）与选区/编辑草稿。所有方法都会访问数据库，只能在 IO 线程上调用。
public final class JdbcPlayerStore {

    private final Database database;
    private final Dialect dialect;

    public JdbcPlayerStore(Database database) {
        this.database = database;
        this.dialect = database.dialect();
    }

    /// 保存过的玩家资料。
    ///
    /// @param tier 上次在线时适用的限额档案；没有记录时为空
    public record Profile(String name, Instant lastSeen, String locale, Preferences preferences, @Nullable String tier) {

        public Profile with(Preferences changed) {
            return new Profile(name, lastSeen, locale, changed, tier);
        }

        public Profile seen(Instant at) {
            return new Profile(name, at, locale, preferences, tier);
        }
    }

    /// 全部玩家的资料。
    public Map<UUID, Profile> profiles() throws StoreException {
        return database.transaction("加载玩家资料", connection -> {
            Map<UUID, Profile> profiles = new HashMap<>();
            try (PreparedStatement statement = connection.prepareStatement("SELECT * FROM yiyundomain_player");
                 ResultSet row = statement.executeQuery()) {
                while (row.next()) {
                    String locale = row.getString("locale");
                    profiles.put(Objects.requireNonNull(dialect.getUuid(row, "id")), new Profile(
                            row.getString("last_name"), Instant.ofEpochMilli(row.getLong("last_seen")),
                            locale == null ? "" : locale, RecordJson.preferences(row.getString("preferences")), row.getString("tier")));
                }
            }
            return profiles;
        });
    }

    /// 保存个人偏好。玩家资料在进服时已经建立。
    public void savePreferences(UUID player, Preferences preferences) throws StoreException {
        database.transaction("保存个人偏好", connection -> {
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE yiyundomain_player SET preferences = ? WHERE id = ?")) {
                update.setString(1, RecordJson.preferences(preferences));
                dialect.setUuid(update, 2, player);
                update.executeUpdate();
            }
            return null;
        });
    }

    public void seen(UUID player, String name, String locale, @Nullable String tier, Instant at) throws StoreException {
        String suffix = switch (dialect) {
            case SQLITE, POSTGRESQL -> " ON CONFLICT (id) DO UPDATE SET last_name = excluded.last_name, last_seen = excluded.last_seen, "
                    + "locale = excluded.locale, tier = excluded.tier WHERE excluded.last_seen >= yiyundomain_player.last_seen";
            case MYSQL, MARIADB -> " ON DUPLICATE KEY UPDATE last_name = IF(last_seen <= ?, ?, last_name), "
                    + "locale = IF(last_seen <= ?, ?, locale), tier = IF(last_seen <= ?, ?, tier), last_seen = GREATEST(last_seen, ?)";
        };
        database.transaction("保存玩家资料", connection -> {
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO yiyundomain_player (last_name, last_seen, locale, tier, id) VALUES (?, ?, ?, ?, ?)" + suffix)) {
                insert.setString(1, name);
                insert.setLong(2, at.toEpochMilli());
                insert.setString(3, locale);
                insert.setString(4, tier);
                dialect.setUuid(insert, 5, player);
                if (dialect == Dialect.MYSQL || dialect == Dialect.MARIADB) {
                    insert.setLong(6, at.toEpochMilli());
                    insert.setString(7, name);
                    insert.setLong(8, at.toEpochMilli());
                    insert.setString(9, locale);
                    insert.setLong(10, at.toEpochMilli());
                    insert.setString(11, tier);
                    insert.setLong(12, at.toEpochMilli());
                }
                insert.executeUpdate();
            }
            return null;
        });
    }

    /// 加入从其他插件导入的玩家。已经存在的不变。
    public void adopt(Map<UUID, Profile> players) throws StoreException {
        if (players.isEmpty()) {
            return;
        }
        String suffix = switch (dialect) {
            case SQLITE, POSTGRESQL -> " ON CONFLICT (id) DO NOTHING";
            case MYSQL, MARIADB -> " ON DUPLICATE KEY UPDATE id = id";
        };
        database.transaction("导入玩家资料", connection -> {
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO yiyundomain_player (last_name, last_seen, locale, tier, preferences, id) VALUES (?, ?, ?, ?, ?, ?)" + suffix)) {
                int pending = 0;
                for (Map.Entry<UUID, Profile> player : players.entrySet()) {
                    Profile profile = player.getValue();
                    insert.setString(1, profile.name());
                    insert.setLong(2, profile.lastSeen().toEpochMilli());
                    insert.setString(3, profile.locale().isEmpty() ? null : profile.locale());
                    insert.setString(4, profile.tier());
                    insert.setString(5, RecordJson.preferences(profile.preferences()));
                    dialect.setUuid(insert, 6, player.getKey());
                    insert.addBatch();
                    if (++pending == 1000) {
                        insert.executeBatch();
                        pending = 0;
                    }
                }
                if (pending != 0) {
                    insert.executeBatch();
                }
            }
            return null;
        });
    }

    public List<Draft> drafts(UUID player, ServerId server) throws StoreException {
        return database.transaction("加载草稿", connection -> {
            List<Draft> drafts = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT * FROM yiyundomain_draft WHERE player_id = ? AND server_id = ?")) {
                dialect.setUuid(statement, 1, player);
                statement.setString(2, server.value());
                try (ResultSet row = statement.executeQuery()) {
                    while (row.next()) {
                        UUID domain = dialect.getUuid(row, "domain_id");
                        drafts.add(new Draft(Objects.requireNonNull(dialect.getUuid(row, "world_id")),
                                domain == null ? null : new DomainId(domain), row.getLong("base_version"),
                                new Cuboid(row.getInt("min_x"), row.getInt("min_y"), row.getInt("min_z"),
                                        row.getInt("max_x"), row.getInt("max_y"), row.getInt("max_z")), RecordJson.workspace(row.getString("workspace"))));
                    }
                }
            }
            return drafts;
        });
    }

    /// 用给定的草稿替换玩家在这台服务器上的全部草稿。每种（新建选区、编辑领地）最多一份。
    public void replaceDrafts(UUID player, ServerId server, List<Draft> drafts, Instant at) throws StoreException {
        database.transaction("保存草稿", connection -> {
            try (PreparedStatement delete = connection.prepareStatement(
                    "DELETE FROM yiyundomain_draft WHERE player_id = ? AND server_id = ?")) {
                dialect.setUuid(delete, 1, player);
                delete.setString(2, server.value());
                delete.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO yiyundomain_draft (player_id, "
                    + "server_id, kind, world_id, domain_id, base_version, min_x, min_y, min_z, max_x, max_y, max_z, "
                    + "updated_at, workspace) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                for (Draft draft : drafts) {
                    Cuboid b = draft.bounds();
                    dialect.setUuid(insert, 1, player);
                    insert.setString(2, server.value());
                    insert.setInt(3, draft.domain() == null ? 0 : 1);
                    dialect.setUuid(insert, 4, draft.world());
                    dialect.setUuid(insert, 5, draft.domain() == null ? null : draft.domain().value());
                    insert.setLong(6, draft.baseVersion());
                    int[] bounds = {b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()};
                    for (int i = 0; i < bounds.length; i++) {
                        insert.setInt(7 + i, bounds[i]);
                    }
                    insert.setLong(13, at.toEpochMilli());
                    insert.setString(14, RecordJson.workspace(draft.workspace()));
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            return null;
        });
    }
}
