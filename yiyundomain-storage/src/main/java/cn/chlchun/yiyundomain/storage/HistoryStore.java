/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.DomainHistory;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.service.Revision;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import com.google.gson.JsonElement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 领地的修改历史：查看、退回到某次修改之前、清理过期记录。写入在 [JdbcDomainStore] 里，和修改同一个事务。
///
/// 所有方法都会访问数据库，只能在 IO 线程上调用。
public final class HistoryStore {

    /// 一次修改涉及的方面。
    public enum Topic {
        LOOK(1), BOUNDS(2), TELEPORT(4), INHERITANCE(8), ENVIRONMENT(16), GUEST(32), MEMBERS(64),
        OWNER(128), STATE(256), TRADE(512), UPKEEP(1024);

        final int bit;

        Topic(int bit) {
            this.bit = bit;
        }

        static Set<Topic> decode(int mask) {
            Set<Topic> result = EnumSet.noneOf(Topic.class);
            for (Topic topic : values()) {
                if ((topic.bit & mask) != 0) {
                    result.add(topic);
                }
            }
            return result;
        }

        /// 能随内容恢复的方面，见 [Revision]。
        public boolean isContent() {
            return ordinal() <= MEMBERS.ordinal();
        }
    }

    /// 一条历史记录。
    ///
    /// @param origin     发起操作的服务器
    /// @param topics     改了哪些方面；只有收支的操作为空
    /// @param reversible 能不能退回到它之前
    public record Line(UUID id, Instant at, String actor, String action, ServerId origin, Actor.Mode mode,
                       Set<Topic> topics, boolean reversible) {
    }

    private static final String NEWEST_FIRST = " WHERE domain_id = ? "
            + "ORDER BY created_at DESC, version DESC, id DESC LIMIT ";

    /// 最多往回退多少条。
    private static final int MAX_STEPS = 1000;

    private final Database database;

    public HistoryStore(Database database) {
        this.database = database;
    }

    public record Invoice(UUID contract, int number, String name, UUID payee, UUID tenant, Instant from, Instant until,
                          long amountMinor, @Nullable String status, @Nullable String endedBy) {}

    public List<Invoice> invoices(UUID player, int offset, int limit) throws StoreException {
        if (offset < 0 || limit < 1 || limit > 200) {
            throw new IllegalArgumentException("无效账单分页");
        }
        Dialect dialect = database.dialect();
        return database.snapshot("读取租约账单", connection -> {
            String sql = "SELECT contract_id, invoice_no, domain_name, payee_id, tenant_id, period_start, period_end, "
                    + "amount_minor, payment_status, end_reason FROM yiyundomain_v_lease_invoices "
                    + "WHERE tenant_id = ? OR payee_id = ? ORDER BY created_at DESC, contract_id DESC, invoice_no DESC LIMIT ? OFFSET ?";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                dialect.setUuid(statement, 1, player);
                dialect.setUuid(statement, 2, player);
                statement.setInt(3, limit);
                statement.setInt(4, offset);
                List<Invoice> invoices = new ArrayList<>();
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        invoices.add(new Invoice(Objects.requireNonNull(dialect.getUuid(rows, 1)), rows.getInt(2), rows.getString(3),
                                Objects.requireNonNull(dialect.getUuid(rows, 4)), Objects.requireNonNull(dialect.getUuid(rows, 5)),
                                Instant.ofEpochMilli(rows.getLong(6)), Instant.ofEpochMilli(rows.getLong(7)), rows.getLong(8),
                                rows.getString(9), rows.getString(10)));
                    }
                }
                return List.copyOf(invoices);
            }
        });
    }

    public List<DomainHistory.Audit> query(DomainHistory.Query query) throws StoreException {
        StringBuilder sql = new StringBuilder("SELECT id, domain_id, version, created_at, actor_id, actor_name, action, "
                + "origin_server, mode FROM yiyundomain_v_history WHERE 1 = 1");
        if (query.domain() != null) { sql.append(" AND domain_id = ?"); }
        if (query.actor() != null) { sql.append(" AND actor_id = ?"); }
        if (query.action() != null) { sql.append(" AND action = ?"); }
        if (query.origin() != null) { sql.append(" AND origin_server = ?"); }
        if (query.from() != null) { sql.append(" AND created_at >= ?"); }
        if (query.until() != null) { sql.append(" AND created_at < ?"); }
        sql.append(" ORDER BY created_at DESC, version DESC, id DESC LIMIT ? OFFSET ?");
        Dialect dialect = database.dialect();
        return database.transaction("筛选领地历史", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                int index = 1;
                if (query.domain() != null) { dialect.setUuid(statement, index++, query.domain().value()); }
                if (query.actor() != null) { dialect.setUuid(statement, index++, query.actor()); }
                if (query.action() != null) { statement.setString(index++, query.action()); }
                if (query.origin() != null) { statement.setString(index++, query.origin()); }
                if (query.from() != null) { statement.setLong(index++, query.from().toEpochMilli()); }
                if (query.until() != null) { statement.setLong(index++, query.until().toEpochMilli()); }
                statement.setInt(index++, query.limit());
                statement.setInt(index, query.offset());
                List<DomainHistory.Audit> result = new ArrayList<>();
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        result.add(new DomainHistory.Audit(uuid(rows), new DomainId(Objects.requireNonNull(dialect.getUuid(rows, "domain_id"))),
                                rows.getLong("version"), Instant.ofEpochMilli(rows.getLong("created_at")),
                                Optional.ofNullable(dialect.getUuid(rows, "actor_id")), rows.getString("actor_name"),
                                rows.getString("action"), rows.getString("origin_server"), rows.getString("mode").toUpperCase(Locale.ROOT)));
                    }
                }
                return List.copyOf(result);
            }
        });
    }

    /// 一块领地最近的历史，新的在前。
    public List<Line> lines(DomainId id, int limit) throws StoreException {
        List<Line> lines = new ArrayList<>();
        boolean[] reversible = {true};
        each(id, limit, "SELECT id, created_at, actor_name, action, origin_server, mode, topics, reversible FROM yiyundomain_v_history", row -> {
            Set<Topic> topics = Topic.decode(row.getInt("topics"));
            reversible[0] &= row.getInt("reversible") != 0 || topics.isEmpty();
            lines.add(new Line(uuid(row), Instant.ofEpochMilli(row.getLong("created_at")), row.getString("actor_name"),
                    row.getString("action"), new ServerId(row.getString("origin_server")),
                    Actor.Mode.valueOf(row.getString("mode").toUpperCase(Locale.ROOT)), topics,
                    reversible[0] && topics.stream().anyMatch(Topic::isContent)));
        });
        return lines;
    }

    /// 某次修改之前的内容。
    ///
    /// @param current 领地现在的数据，从它开始往回推
    /// @return 找不到这条记录，或中间换过主人、搬过世界时返回 `null`
    public @Nullable Revision before(DomainRecord current, UUID line) throws StoreException {
        Map<String, JsonElement> content = HistoryJson.flatten(current);
        // 0：还没到；1：已经退回到目标之前；-1：退不回去。
        int[] state = {0};
        each(current.domain().id(), MAX_STEPS, "SELECT id, payload_version, codec, payload FROM yiyundomain_history", row -> {
            if (state[0] != 0) {
                return;
            }
            HistoryJson.Change change = HistoryJson.Change.parse(HistoryPayload.read(row));
            if (!change.topics().isEmpty()) {
                if (!change.isReversible()) {
                    state[0] = -1;
                    return;
                }
                change.undo(content);
            }
            state[0] = uuid(row).equals(line) ? 1 : 0;
        });
        return state[0] == 1 ? HistoryJson.revision(current, Collections.unmodifiableMap(content)) : null;
    }

    /// 删除早于 `before` 的记录。
    ///
    /// @return 删除了多少条
    public int purge(Instant before) throws StoreException {
        return database.transaction("清理历史记录", connection -> {
            int removed;
            try (var statement = connection.prepareStatement("DELETE FROM yiyundomain_history WHERE created_at < ?")) {
                statement.setLong(1, before.toEpochMilli());
                removed = statement.executeUpdate();
            }
            try (var statement = connection.prepareStatement("DELETE FROM yiyundomain_lease_contract WHERE ended_at < ? "
                    + "AND NOT EXISTS (SELECT 1 FROM yiyundomain_payment p WHERE p.operation_id = yiyundomain_lease_contract.release_operation "
                    + "AND p.status NOT IN ('SETTLED', 'REFUNDED', 'FAILED')) "
                    + "AND NOT EXISTS (SELECT 1 FROM yiyundomain_lease_invoice i JOIN yiyundomain_payment p ON p.operation_id = i.operation_id "
                    + "WHERE i.contract_id = yiyundomain_lease_contract.id AND p.status NOT IN ('SETTLED', 'REFUNDED', 'FAILED'))")) {
                statement.setLong(1, before.toEpochMilli());
                statement.executeUpdate();
            }
            try (var statement = connection.prepareStatement("DELETE FROM yiyundomain_payment WHERE updated_at < ? "
                    + "AND status IN ('SETTLED', 'REFUNDED', 'FAILED')")) {
                statement.setLong(1, before.toEpochMilli());
                statement.executeUpdate();
            }
            try (var statement = connection.prepareStatement("DELETE FROM yiyundomain_operation WHERE created_at < ? "
                    + "AND NOT EXISTS (SELECT 1 FROM yiyundomain_payment WHERE operation_id = yiyundomain_operation.id)")) {
                statement.setLong(1, before.toEpochMilli());
                statement.executeUpdate();
            }
            return removed;
        });
    }

    private interface RowConsumer {
        void accept(ResultSet row) throws SQLException;
    }

    private void each(DomainId id, int limit, String select, RowConsumer consumer) throws StoreException {
        database.transaction("读取历史记录", (Connection connection) -> {
            try (PreparedStatement statement = connection.prepareStatement(select + NEWEST_FIRST + limit)) {
                database.dialect().setUuid(statement, 1, id.value());
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        consumer.accept(rows);
                    }
                }
            }
            return null;
        });
    }

    private UUID uuid(ResultSet row) throws SQLException {
        return Objects.requireNonNull(database.dialect().getUuid(row, "id"));
    }
}
