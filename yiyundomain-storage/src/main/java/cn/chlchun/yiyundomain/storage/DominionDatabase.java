/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.ForeignDomain;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.ForeignPlayer;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.TargetWorld;
import cn.chlchun.yiyundomain.core.transfer.ImportReport.Issue;
import cn.chlchun.yiyundomain.core.transfer.ImportReport.Kind;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.transfer.ForeignData;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/// 只读地读取 Dominion 的数据库（4.x，表结构 V1–V3）。不修改任何内容。
public final class DominionDatabase implements AutoCloseable {

    /// 顶层领地的 `parent_dom_id`，也是 Dominion 内部"根领地"的编号。
    private static final int ROOT = -1;

    private final Connection connection;

    private DominionDatabase(Connection connection) {
        this.connection = connection;
    }

    public static DominionDatabase open(DatabaseSettings settings) throws StoreException {
        try {
            Properties properties = new Properties();
            if (settings.dialect() == Dialect.SQLITE) {
                // 1 = 只读打开；Dominion 仍在运行时也不会影响它。
                properties.setProperty("open_mode", "1");
            } else {
                properties.setProperty("user", settings.user());
                properties.setProperty("password", settings.password());
            }
            Connection connection = driver(settings.dialect()).connect(settings.dialect() == Dialect.MARIADB
                    && !isPresent(Dialect.MARIADB) ? settings.jdbcUrl().replace("jdbc:mariadb:", "jdbc:mysql:")
                    : settings.jdbcUrl(), properties);
            if (connection == null) {
                throw new SQLException("驱动不接受这个地址");
            }
            return new DominionDatabase(connection);
        } catch (SQLException | ReflectiveOperationException e) {
            throw new StoreException("无法打开 Dominion 的数据库: " + settings, e);
        }
    }

    /// 我们只加载自己用的数据库的驱动；服务端自带 SQLite 和 MySQL 的，MySQL 的也能连接 MariaDB。
    /// 驱动由独立的类加载器加载，DriverManager 找不到，所以直接创建。
    private static Driver driver(Dialect dialect) throws ReflectiveOperationException {
        Dialect usable = dialect == Dialect.MARIADB && !isPresent(dialect) ? Dialect.MYSQL : dialect;
        return (Driver) Class.forName(usable.driver()).getDeclaredConstructor().newInstance();
    }

    private static boolean isPresent(Dialect dialect) {
        try {
            Class.forName(dialect.driver());
            return true;
        } catch (ClassNotFoundException _) {
            return false;
        }
    }

    public ForeignData read(@Nullable Integer serverId, Function<String, @Nullable TargetWorld> worlds) throws StoreException {
        List<ForeignDomain> domains = new ArrayList<>();
        List<ForeignPlayer> players = new ArrayList<>();
        List<Issue> issues = new ArrayList<>();
        Set<UUID> owners = new HashSet<>();
        try (Statement query = connection.createStatement()) {
            Set<String> columns = columns(query, "dominion");
            if (serverId != null && !columns.contains("server_id")) {
                throw new StoreException("Dominion 缺少 server_id，无法按群组服筛选领地", null);
            }
            String world = columns.contains("world_uid") ? "world_uid" : "world";
            String selection = " FROM dominion WHERE id <> -1" + (serverId == null ? "" : " AND server_id = " + serverId);
            String sql = "SELECT id, owner, name, parent_dom_id, x1, y1, z1, x2, y2, z2, " + world
                    + (columns.contains("tp_location") ? ", tp_location" : "") + selection + " ORDER BY id";
            try (ResultSet rows = query.executeQuery(sql)) {
                while (rows.next()) {
                    String source = "dominion:" + rows.getString("id");
                    try {
                        UUID owner = uuid(rows, "owner");
                        String name = required(rows, "name");
                        int parent = integer(rows, "parent_dom_id");
                        Cuboid bounds = new Cuboid(integer(rows, "x1"), integer(rows, "y1"), integer(rows, "z1"),
                                Math.decrementExact(integer(rows, "x2")), Math.decrementExact(integer(rows, "y2")),
                                Math.decrementExact(integer(rows, "z2")));
                        Position point = columns.contains("tp_location") ? teleport(rows.getString("tp_location"), name, issues) : null;
                        String sourceWorld = required(rows, world);
                        domains.add(new ForeignDomain(source, parent == ROOT ? null : "dominion:" + parent, owner, name,
                                sourceWorld, worlds.apply(sourceWorld), DomainShape.of(bounds), point, null));
                        owners.add(owner);
                    } catch (IllegalArgumentException | ArithmeticException failure) {
                        issues.add(new Issue(Kind.BROKEN, source, String.valueOf(failure.getMessage())));
                    }
                }
            }
            if (!owners.isEmpty()) { readProfiles(query, selection, owners, players, issues); }
            return new ForeignData(domains, players, issues);
        } catch (SQLException failure) {
            throw new StoreException("读取 Dominion 的数据失败", failure);
        }
    }

    private void readProfiles(Statement query, String selection, Set<UUID> owners, List<ForeignPlayer> players, List<Issue> issues) {
        try {
            try (ResultSet tables = connection.getMetaData().getTables(connection.getCatalog(), null, "player_name", null)) {
                boolean present = false;
                while (tables.next()) {
                    if ("player_name".equalsIgnoreCase(tables.getString("TABLE_NAME"))) { present = true; break; }
                }
                if (!present) { return; }
            }
            String sql = "SELECT uuid, last_known_name FROM player_name WHERE uuid IN (SELECT owner" + selection + ") ORDER BY uuid";
            try (ResultSet rows = query.executeQuery(sql)) {
                while (rows.next()) {
                    try {
                        UUID player = uuid(rows, "uuid");
                        if (owners.contains(player)) {
                            players.add(new ForeignPlayer(player, required(rows, "last_known_name")));
                        }
                    } catch (IllegalArgumentException failure) {
                        issues.add(new Issue(Kind.PROFILE, String.valueOf(rows.getString("uuid")), String.valueOf(failure.getMessage())));
                    }
                }
            }
        } catch (SQLException failure) {
            players.clear();
            issues.add(new Issue(Kind.PROFILE, "player_name", String.valueOf(failure.getMessage())));
        }
    }

    private static Set<String> columns(Statement query, String table) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (ResultSet rows = query.executeQuery("SELECT * FROM " + table + " WHERE 1 = 0")) {
            for (int index = 1; index <= rows.getMetaData().getColumnCount(); index++) {
                columns.add(rows.getMetaData().getColumnLabel(index).toLowerCase(Locale.ROOT));
            }
        }
        return columns;
    }

    private static int integer(ResultSet rows, String column) throws SQLException {
        return Integer.parseInt(required(rows, column));
    }

    private static String required(ResultSet rows, String column) throws SQLException {
        String value = rows.getString(column);
        if (value == null || value.isBlank()) { throw new IllegalArgumentException(column); }
        return value;
    }

    private static @Nullable Position teleport(@Nullable String text, String name, List<Issue> issues) {
        if (text == null || text.isBlank() || text.equals("default")) { return null; }
        String[] parts = text.split(":", -1);
        try {
            if (parts.length != 3 && parts.length != 5) { throw new IllegalArgumentException(text); }
            return new Position(Integer.parseInt(parts[0]) + 0.5, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]) + 0.5,
                    parts.length == 5 ? Float.parseFloat(parts[3]) : 0, parts.length == 5 ? Float.parseFloat(parts[4]) : 0);
        } catch (IllegalArgumentException failure) {
            issues.add(new Issue(Kind.TELEPORT, name, text));
            return null;
        }
    }

    private static UUID uuid(ResultSet rows, String column) throws SQLException {
        String raw = required(rows, column);
        UUID parsed = UUID.fromString(raw);
        if (!parsed.toString().equalsIgnoreCase(raw)) { throw new IllegalArgumentException(column); }
        return parsed;
    }

    @Override
    public void close() throws StoreException {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new StoreException("关闭 Dominion 的数据库失败", e);
        }
    }
}
