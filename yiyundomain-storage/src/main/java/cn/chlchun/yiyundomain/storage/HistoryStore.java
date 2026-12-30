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

    private static final String HISTORY_WITH_OPERATION = " FROM yiyundomain_history hist "
            + "JOIN yiyundomain_operation op ON op.id = hist.operation_id";
    private static final String NEWEST_FIRST = " ORDER BY hist.created_at DESC, hist.version DESC, hist.id DESC LIMIT ?";

    /// 最多往回退多少条。
    private static final int MAX_STEPS = 1000;

    private final Database database;

    public HistoryStore(Database database) {
        this.database = database;
    }

    public record Invoice(UUID contract, int number, String name, UUID payee, UUID tenant, Instant from, Instant until,
                          long amountMinor, @Nullable String status, @Nullable String endedBy, Instant createdAt) {
        public InvoiceCursor cursor() { return new InvoiceCursor(createdAt, contract, number); }
    }

    public record InvoiceCursor(Instant createdAt, UUID contract, int number) { }

    public List<Invoice> invoices(UUID player, int offset, int limit) throws StoreException {
        return invoices(player, offset, limit, null);
    }

    public List<Invoice> invoicesAfter(UUID player, @Nullable InvoiceCursor cursor, int limit) throws StoreException {
        return invoices(player, 0, limit, cursor);
    }

    private List<Invoice> invoices(UUID player, int offset, int limit, @Nullable InvoiceCursor cursor) throws StoreException {
        if (offset < 0 || limit < 1 || limit > 200) {
            throw new IllegalArgumentException("无效账单分页");
        }
        Dialect dialect = database.dialect();
        return database.snapshot("读取租约账单", connection -> {
            String select = """
                    SELECT invoice.contract_id AS contract_id, invoice.invoice_no AS invoice_no, lease_contract.domain_name,
                           invoice.payee_id, lease_contract.tenant_id, invoice.period_start, invoice.period_end,
                           invoice.amount_minor, payment.status, lease_contract.end_reason, invoice.created_at AS created_at
                    FROM yiyundomain_lease_invoice invoice
                    JOIN yiyundomain_lease_contract lease_contract ON lease_contract.id = invoice.contract_id
                    LEFT JOIN yiyundomain_payment payment ON payment.operation_id = invoice.operation_id
                        AND payment.kind = 'rent' AND payment.line_no = 0
                    WHERE
                    """;
            String boundary = cursor == null ? "" : " AND (invoice.created_at, invoice.contract_id, invoice.invoice_no) < (?, ?, ?)";
            String sql = select + "lease_contract.tenant_id = ?" + boundary + " UNION ALL "
                    + select + "invoice.payee_id = ? AND lease_contract.tenant_id <> ?" + boundary + " "
                    + "ORDER BY created_at DESC, contract_id DESC, invoice_no DESC LIMIT ? OFFSET ?";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int index = 1;
                for (int branch = 0; branch < 2; branch++) {
                    dialect.setUuid(statement, index++, player);
                    if (branch == 1) { dialect.setUuid(statement, index++, player); }
                    if (cursor != null) {
                        statement.setLong(index++, cursor.createdAt().toEpochMilli());
                        dialect.setUuid(statement, index++, cursor.contract());
                        statement.setInt(index++, cursor.number());
                    }
                }
                statement.setInt(index++, limit);
                statement.setInt(index, offset);
                List<Invoice> invoices = new ArrayList<>();
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        invoices.add(new Invoice(Objects.requireNonNull(dialect.getUuid(rows, 1)), rows.getInt(2), rows.getString(3),
                                Objects.requireNonNull(dialect.getUuid(rows, 4)), Objects.requireNonNull(dialect.getUuid(rows, 5)),
                                Instant.ofEpochMilli(rows.getLong(6)), Instant.ofEpochMilli(rows.getLong(7)), rows.getLong(8),
                                rows.getString(9), rows.getString(10), Instant.ofEpochMilli(rows.getLong(11))));
                    }
                }
                return List.copyOf(invoices);
            }
        });
    }

    public List<DomainHistory.Audit> query(DomainHistory.Query query) throws StoreException {
        StringBuilder sql = new StringBuilder("SELECT hist.id, hist.domain_id, hist.version, hist.created_at, "
                + "op.actor_id, op.actor_name, op.action, op.origin_server, op.mode" + HISTORY_WITH_OPERATION + " WHERE 1 = 1");
        if (query.domain() != null) { sql.append(" AND hist.domain_id = ?"); }
        if (query.actor() != null) { sql.append(" AND op.actor_id = ?"); }
        if (query.action() != null) { sql.append(" AND op.action = ?"); }
        if (query.origin() != null) { sql.append(" AND op.origin_server = ?"); }
        if (query.from() != null) { sql.append(" AND hist.created_at >= ?"); }
        if (query.until() != null) { sql.append(" AND hist.created_at < ?"); }
        sql.append(NEWEST_FIRST).append(" OFFSET ?");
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
        each(id, limit, "SELECT hist.id, hist.created_at, op.actor_name, op.action, op.origin_server, op.mode, "
                + "hist.topics, hist.reversible" + HISTORY_WITH_OPERATION, row -> {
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
        each(current.domain().id(), MAX_STEPS, "SELECT id, payload_version, codec, payload FROM yiyundomain_history hist", row -> {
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
        return purge(before, before, before, 500);
    }

    public int purge(@Nullable Instant history, @Nullable Instant payments, @Nullable Instant contracts, int batchSize) throws StoreException {
        if (batchSize < 1 || batchSize > 1000) { throw new IllegalArgumentException("无效清理批量"); }
        int removed = clean(Expired.HISTORY, history, batchSize);
        clean(Expired.CONTRACT, contracts, batchSize);
        clean(Expired.PAYMENT, payments, batchSize);
        clean(Expired.OPERATION, history, batchSize);
        return removed;
    }

    private static final String TERMINAL = "('SETTLED', 'REFUNDED', 'FAILED')";

    private enum Expired {
        HISTORY("history", "created_at", ""),
        CONTRACT("lease_contract", "ended_at",
                " AND NOT EXISTS (SELECT 1 FROM yiyundomain_lease active WHERE active.contract_id = yiyundomain_lease_contract.id)"
                + " AND NOT EXISTS (SELECT 1 FROM yiyundomain_payment p WHERE p.operation_id IN (yiyundomain_lease_contract.deposit_operation,"
                + " yiyundomain_lease_contract.release_operation) AND p.status NOT IN " + TERMINAL + ")"
                + " AND NOT EXISTS (SELECT 1 FROM yiyundomain_lease_invoice i JOIN yiyundomain_payment p ON p.operation_id = i.operation_id"
                + " WHERE i.contract_id = yiyundomain_lease_contract.id AND p.status NOT IN " + TERMINAL + ")"),
        PAYMENT("payment", "updated_at", " AND status IN " + TERMINAL
                + " AND NOT EXISTS (SELECT 1 FROM yiyundomain_lease_contract c WHERE c.deposit_operation = yiyundomain_payment.operation_id AND c.ended_at IS NULL)"),
        OPERATION("operation", "created_at",
                " AND NOT EXISTS (SELECT 1 FROM yiyundomain_payment WHERE operation_id = yiyundomain_operation.id)"
                + " AND NOT EXISTS (SELECT 1 FROM yiyundomain_history WHERE operation_id = yiyundomain_operation.id)");

        final String select;
        final String delete;

        Expired(String table, String time, String condition) {
            String filter = " FROM yiyundomain_" + table + " WHERE " + time + " < ?" + condition;
            boolean payment = table.equals("payment");
            String keys = payment ? "operation_id, line_no" : "id";
            select = "SELECT " + keys + filter + " ORDER BY " + time + ", " + keys + " LIMIT ?";
            delete = "DELETE" + filter + (payment ? " AND operation_id = ? AND line_no = ?" : " AND id = ?");
        }
    }

    private int clean(Expired type, @Nullable Instant before, int batchSize) throws StoreException {
        if (before == null) { return 0; }
        int total = 0;
        for (int round = 0; round < 16; round++) {
            int removed = database.transaction("分批清理 " + type, connection -> {
                try (var select = connection.prepareStatement(type.select); var delete = connection.prepareStatement(type.delete)) {
                    select.setLong(1, before.toEpochMilli());
                    select.setInt(2, batchSize);
                    int queued = 0;
                    try (var rows = select.executeQuery()) {
                        while (rows.next()) {
                            delete.setLong(1, before.toEpochMilli());
                            database.dialect().setUuid(delete, 2, database.dialect().getUuid(rows, 1));
                            if (type == Expired.PAYMENT) { delete.setInt(3, rows.getInt(2)); }
                            delete.addBatch();
                            queued++;
                        }
                    }
                    if (queued == 0) { return 0; }
                    int changed = 0;
                    for (int count : delete.executeBatch()) {
                        if (count == java.sql.Statement.EXECUTE_FAILED) { throw new SQLException("清理失败: " + type); }
                        if (count != 0) { changed++; }
                    }
                    return changed;
                }
            });
            total += removed;
            if (removed < batchSize) { break; }
        }
        return total;
    }

    private interface RowConsumer {
        void accept(ResultSet row) throws SQLException;
    }

    private void each(DomainId id, int limit, String select, RowConsumer consumer) throws StoreException {
        database.transaction("读取历史记录", (Connection connection) -> {
            try (PreparedStatement statement = connection.prepareStatement(select + " WHERE hist.domain_id = ?" + NEWEST_FIRST)) {
                database.dialect().setUuid(statement, 1, id.value());
                statement.setInt(2, limit);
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
