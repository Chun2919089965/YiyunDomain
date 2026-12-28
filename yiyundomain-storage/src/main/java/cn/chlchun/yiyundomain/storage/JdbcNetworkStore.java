/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.NetworkStore;
import cn.chlchun.yiyundomain.core.network.OutboxMessage;
import cn.chlchun.yiyundomain.core.network.ServerRecord;
import cn.chlchun.yiyundomain.core.network.Ticket;
import cn.chlchun.yiyundomain.core.network.WorldRecord;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/// 群组服共用数据的 JDBC 实现。
public final class JdbcNetworkStore implements NetworkStore {

    private final Database database;
    private final Dialect dialect;
    private volatile int recentDomainCount;

    public JdbcNetworkStore(Database database) {
        this.database = database;
        this.dialect = database.dialect();
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement statement) throws SQLException;
    }

    @FunctionalInterface
    private interface Mapper<T> {
        T map(ResultSet row) throws SQLException;
    }

    private static int update(Connection connection, String sql, Binder binder) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            return statement.executeUpdate();
        }
    }

    private static <T> List<T> query(Connection connection, String sql, Binder binder, Mapper<T> mapper) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet rows = statement.executeQuery()) {
                List<T> result = new ArrayList<>();
                while (rows.next()) {
                    result.add(mapper.map(rows));
                }
                return result;
            }
        }
    }

    private UUID uuid(ResultSet row, String column) throws SQLException {
        return Objects.requireNonNull(dialect.getUuid(row, column), column);
    }

    // ———————————————————————— 服务器 ————————————————————————

    @Override
    public List<ServerRecord> servers() throws StoreException {
        return database.transaction("读取服务器列表", connection -> query(connection, "SELECT * FROM yiyundomain_server ORDER BY id",
                _ -> { }, row -> new ServerRecord(new ServerId(row.getString("id")), row.getString("display_name"),
                        uuid(row, "instance_id"), Instant.ofEpochMilli(row.getLong("heartbeat")), row.getInt("connected") != 0,
                        row.getInt("protocol"))));
    }

    @Override
    public boolean heartbeat(ServerRecord self, @Nullable ServerRecord expected) throws StoreException {
        return database.transaction("登记服务器实例", connection -> {
            String sql = expected == null
                    ? "INSERT INTO yiyundomain_server (display_name, instance_id, heartbeat, connected, protocol, id) VALUES (?, ?, ?, ?, ?, ?)"
                            + switch (dialect) {
                                case MYSQL, MARIADB -> " ON DUPLICATE KEY UPDATE id = id";
                                case SQLITE, POSTGRESQL -> " ON CONFLICT (id) DO NOTHING";
                            }
                    : "UPDATE yiyundomain_server SET display_name = ?, instance_id = ?, heartbeat = ?, connected = ?, protocol = ? WHERE id = ? AND instance_id = ? AND heartbeat = ?";
            int affected = update(connection, sql, statement -> {
                statement.setString(1, self.displayName());
                dialect.setUuid(statement, 2, self.instance());
                statement.setLong(3, self.heartbeat().toEpochMilli());
                statement.setInt(4, self.connected() ? 1 : 0);
                statement.setInt(5, self.protocol());
                statement.setString(6, self.id().value());
                if (expected != null) {
                    dialect.setUuid(statement, 7, expected.instance());
                    statement.setLong(8, expected.heartbeat().toEpochMilli());
                }
            });
            if (expected != null && affected == 1) {
                return true;
            }
            return !query(connection, "SELECT 1 FROM yiyundomain_server WHERE id = ? AND instance_id = ? AND heartbeat = ?",
                    statement -> {
                        statement.setString(1, self.id().value());
                        dialect.setUuid(statement, 2, self.instance());
                        statement.setLong(3, self.heartbeat().toEpochMilli());
                    }, _ -> true).isEmpty();
        });
    }

    @Override
    public void leave(ServerId server, UUID instance) throws StoreException {
        database.transaction("清除心跳", connection -> update(connection,
                "UPDATE yiyundomain_server SET heartbeat = 0, connected = 0 WHERE id = ? AND instance_id = ?", statement -> {
                    statement.setString(1, server.value());
                    dialect.setUuid(statement, 2, instance);
                }));
    }

    @Override
    public void forget(ServerId server) throws StoreException {
        database.transaction("删除服务器登记", connection -> {
            for (String sql : List.of("DELETE FROM yiyundomain_world WHERE server_id = ?", "DELETE FROM yiyundomain_server WHERE id = ?")) {
                update(connection, sql, statement -> statement.setString(1, server.value()));
            }
            return null;
        });
    }

    @Override
    public List<WorldRecord> worlds() throws StoreException {
        return database.transaction("读取世界列表", connection -> query(connection,
                "SELECT * FROM yiyundomain_world ORDER BY server_id, name", _ -> { }, row -> new WorldRecord(
                        new ServerId(row.getString("server_id")), uuid(row, "world_id"), row.getString("name"),
                        new WorldBounds(row.getInt("min_y"), row.getInt("max_y")))));
    }

    @Override
    public void worlds(ServerId server, List<WorldRecord> worlds) throws StoreException {
        database.transaction("登记世界", connection -> {
            update(connection, "DELETE FROM yiyundomain_world WHERE server_id = ?", statement ->
                    statement.setString(1, server.value()));
            for (WorldRecord world : worlds) {
                update(connection, "INSERT INTO yiyundomain_world (server_id, world_id, name, min_y, max_y) "
                        + "VALUES (?, ?, ?, ?, ?)", statement -> {
                            statement.setString(1, server.value());
                            dialect.setUuid(statement, 2, world.world());
                            statement.setString(3, world.name());
                            statement.setInt(4, world.height().minY());
                            statement.setInt(5, world.height().maxY());
                        });
            }
            return null;
        });
    }

    // ———————————————————————— 发件箱 ————————————————————————

    @Override
    public void enqueue(OutboxMessage message) throws StoreException {
        database.transaction("写入发件箱", connection -> {
            if (query(connection, "SELECT id FROM yiyundomain_outbox WHERE id = ?", statement ->
                    dialect.setUuid(statement, 1, message.id()), _ -> true).isEmpty()) {
                update(connection, "INSERT INTO yiyundomain_outbox (id, origin, payload, created_at, published_at) "
                        + "VALUES (?, ?, ?, ?, ?)", statement -> {
                            dialect.setUuid(statement, 1, message.id());
                            statement.setString(2, message.origin().value());
                            statement.setString(3, message.payload());
                            statement.setLong(4, message.createdAt().toEpochMilli());
                            statement.setLong(5, message.createdAt().toEpochMilli());
                        });
            }
            return null;
        });
    }

    private OutboxMessage message(ResultSet row) throws SQLException {
        return new OutboxMessage(uuid(row, "id"), new ServerId(row.getString("origin")), row.getString("payload"),
                Instant.ofEpochMilli(row.getLong("created_at")));
    }

    @Override
    public List<OutboxMessage> outbox(Instant since) throws StoreException {
        return database.transaction("读取发件箱", connection -> query(connection,
                "SELECT * FROM yiyundomain_outbox WHERE created_at >= ? ORDER BY created_at, id",
                statement -> statement.setLong(1, since.toEpochMilli()), this::message));
    }

    @Override
    public List<OutboxMessage> unpublished(ServerId origin) throws StoreException {
        return database.transaction("读取发件箱", connection -> query(connection,
                "SELECT * FROM yiyundomain_outbox WHERE origin = ? AND published_at IS NULL ORDER BY created_at, id",
                statement -> statement.setString(1, origin.value()), this::message));
    }

    @Override
    public void published(Collection<UUID> ids, Instant at) throws StoreException {
        database.transaction("更新发件箱", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE yiyundomain_outbox SET published_at = ? WHERE id = ?")) {
                for (UUID id : ids) {
                    statement.setLong(1, at.toEpochMilli());
                    dialect.setUuid(statement, 2, id);
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            return null;
        });
    }

    @Override
    public void purge(Instant before) throws StoreException {
        database.transaction("清理发件箱", connection -> {
            for (String sql : List.of("DELETE FROM yiyundomain_outbox WHERE created_at < ?",
                    "DELETE FROM yiyundomain_ticket WHERE expires_at < ?")) {
                update(connection, sql, statement -> statement.setLong(1, before.toEpochMilli()));
            }
            return null;
        });
    }

    // ———————————————————————— 对账 ————————————————————————

    @Override
    public Delta delta(ServerId consumer, int limit) throws StoreException {
        return database.snapshot("读取增量对账范围", connection -> {
            record Stream(ServerId origin, long head, long last) { }
            List<Stream> streams = query(connection, "SELECT s.origin, s.head, COALESCE(c.last_seq, 0) AS last_seq "
                            + "FROM yiyundomain_stream s LEFT JOIN yiyundomain_sync_cursor c ON c.origin = s.origin AND c.consumer = ? "
                            + "WHERE s.origin <> ? AND s.head <> COALESCE(c.last_seq, 0)",
                    statement -> {
                        statement.setString(1, consumer.value());
                        statement.setString(2, consumer.value());
                    }, row -> new Stream(new ServerId(row.getString(1)), row.getLong(2), row.getLong(3)));
            Map<ServerId, Long> heads = new HashMap<>();
            List<OutboxMessage> messages = new ArrayList<>();
            boolean gap = false;
            for (Stream stream : streams) {
                heads.put(stream.origin(), stream.head());
                long count = stream.head() - stream.last();
                if (gap || count < 1 || count > limit - messages.size()) {
                    gap = true;
                    continue;
                }
                List<OutboxMessage> page = query(connection, "SELECT * FROM yiyundomain_outbox WHERE origin = ? "
                                + "AND stream_seq > ? AND stream_seq <= ? ORDER BY stream_seq", statement -> {
                            statement.setString(1, stream.origin().value());
                            statement.setLong(2, stream.last());
                            statement.setLong(3, stream.head());
                        }, this::message);
                gap = page.size() != count;
                messages.addAll(page);
            }
            return new Delta(Map.copyOf(heads), gap ? List.of() : List.copyOf(messages), gap);
        });
    }

    @Override
    public void acknowledge(ServerId consumer, Map<ServerId, Long> heads) throws StoreException {
        if (heads.isEmpty()) {
            return;
        }
        String suffix = switch (dialect) {
            case MYSQL, MARIADB -> " ON DUPLICATE KEY UPDATE last_seq = GREATEST(last_seq, ?)";
            case SQLITE, POSTGRESQL -> " ON CONFLICT (consumer, origin) DO UPDATE SET last_seq = excluded.last_seq "
                    + "WHERE yiyundomain_sync_cursor.last_seq < excluded.last_seq";
        };
        database.transaction("保存同步进度", connection -> {
            try (var statement = connection.prepareStatement("INSERT INTO yiyundomain_sync_cursor (consumer, origin, last_seq) VALUES (?, ?, ?)" + suffix)) {
                for (var entry : heads.entrySet()) {
                    statement.setString(1, consumer.value());
                    statement.setString(2, entry.getKey().value());
                    statement.setLong(3, entry.getValue());
                    if (dialect == Dialect.MYSQL || dialect == Dialect.MARIADB) {
                        statement.setLong(4, entry.getValue());
                    }
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            return null;
        });
    }

    @Override
    public Map<DomainId, Long> versions() throws StoreException {
        Map<DomainId, Long> result = database.transaction("读取领地版本", connection -> versions(connection,
                "SELECT id, version FROM yiyundomain_domain", DomainId::new, recentDomainCount));
        recentDomainCount = Math.min(result.size(), 100_000);
        return result;
    }

    @Override
    public Map<UUID, Long> roleVersions() throws StoreException {
        return database.transaction("读取身份版本", connection -> versions(connection,
                "SELECT owner, version FROM yiyundomain_role_book", Function.identity(), 0));
    }

    private <K> Map<K, Long> versions(Connection connection, String sql, Function<UUID, K> key, int expected) throws SQLException {
        Map<K, Long> versions = expected == 0 ? new HashMap<>() : HashMap.newHashMap(expected);
        try (PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                UUID id = Objects.requireNonNull(dialect.getUuid(rows, 1));
                versions.put(key.apply(id), rows.getLong(2));
            }
        }
        return versions;
    }

    // ———————————————————————— 票据 ————————————————————————

    @Override
    public void offer(Ticket ticket) throws StoreException {
        database.transaction("写入传送票据", connection -> {
            update(connection, "DELETE FROM yiyundomain_ticket WHERE player_id = ?", statement ->
                    dialect.setUuid(statement, 1, ticket.player()));
            update(connection, "INSERT INTO yiyundomain_ticket (player_id, id, domain_id, origin, target, action, bypass, cost_minor, "
                    + "expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", statement -> {
                        dialect.setUuid(statement, 1, ticket.player());
                        dialect.setUuid(statement, 2, ticket.id());
                        dialect.setUuid(statement, 3, ticket.domain().value());
                        statement.setString(4, ticket.origin().value());
                        statement.setString(5, ticket.target().value());
                        statement.setString(6, ticket.action().name());
                        statement.setInt(7, ticket.bypass() ? 1 : 0);
                        statement.setLong(8, ticket.cost().minorUnits());
                        statement.setLong(9, ticket.expiresAt().toEpochMilli());
                    });
            return null;
        });
    }

    @Override
    public @Nullable Ticket take(UUID player, ServerId target) throws StoreException {
        return database.transaction("取出传送票据", connection -> {
            List<Ticket> found = query(connection, "SELECT * FROM yiyundomain_ticket WHERE player_id = ? AND target = ?",
                    statement -> {
                        dialect.setUuid(statement, 1, player);
                        statement.setString(2, target.value());
                    }, row -> new Ticket(uuid(row, "id"), player, new DomainId(uuid(row, "domain_id")),
                            new ServerId(row.getString("origin")), target, Ticket.Action.valueOf(row.getString("action")),
                            row.getInt("bypass") != 0, Money.fromMinor(row.getLong("cost_minor")),
                            Instant.ofEpochMilli(row.getLong("expires_at"))));
            // 发起方可能正好在作废它：以删除成功的一方为准，费用不会既退还又使用。
            return !found.isEmpty() && delete(connection, found.getFirst().id()) ? found.getFirst() : null;
        });
    }

    @Override
    public boolean cancel(UUID ticket) throws StoreException {
        return database.transaction("作废传送票据", connection -> delete(connection, ticket));
    }

    private boolean delete(Connection connection, UUID ticket) throws SQLException {
        return update(connection, "DELETE FROM yiyundomain_ticket WHERE id = ?", statement ->
                dialect.setUuid(statement, 1, ticket)) == 1;
    }
}
