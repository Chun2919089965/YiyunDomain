package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.service.DomainStore.PaymentState;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public final class StorageDiagnostics {
    private static final String OPEN = "status IN ('WITHDRAWING', 'COMMITTED', 'REFUND_PENDING', 'UNCERTAIN')"
            + " AND NOT EXISTS (SELECT 1 FROM yiyundomain_payment_review review WHERE review.operation_id = yiyundomain_payment.operation_id"
            + " AND review.line_no = yiyundomain_payment.line_no AND review.recorded_status = yiyundomain_payment.status"
            + " AND review.recorded_at = yiyundomain_payment.updated_at)";
    private final Database database;

    public StorageDiagnostics(Database database) {
        this.database = database;
    }

    public record FlagInventory(Dialect dialect, Set<FlagKey> keys, boolean shared) { }

    public FlagInventory flags() throws StoreException {
        return database.snapshot("读取权限字典", connection -> {
            Set<FlagKey> keys = new HashSet<>();
            try (var query = connection.createStatement(); var rows = query.executeQuery("SELECT flag_key FROM yiyundomain_flag")) {
                while (rows.next()) { keys.add(FlagKey.parse(rows.getString(1))); }
            }
            return new FlagInventory(database.dialect(), Set.copyOf(keys), FlagDictionary.hasServers(connection));
        });
    }

    public record Status(Dialect dialect, long domains, long members, long history, long pending, long unpublished,
                         long databaseBytes, long freeBytes) {
    }

    public record Check(long hierarchyErrors, long invalidListings, long cursorErrors, long foreignKeyErrors, long teleportWarnings,
                        long invalidGrants) {
        public boolean hasErrors() {
            return hierarchyErrors != 0 || invalidListings != 0 || cursorErrors != 0 || foreignKeyErrors > 0 || invalidGrants != 0;
        }
    }

    public record PaymentLine(UUID operation, int line, UUID domain, String kind, @Nullable UUID payer, @Nullable UUID payee,
                              Money amount, Money fee, PaymentState state, Instant updated) {
    }

    public boolean requiresReview(Instant cutoff) throws StoreException {
        return database.snapshot("检查待核对资金", connection -> {
            try (var query = connection.prepareStatement("SELECT 1 FROM yiyundomain_payment WHERE " + OPEN
                    + " AND (status = 'UNCERTAIN' OR updated_at <= ?) LIMIT 1")) {
                query.setLong(1, cutoff.toEpochMilli());
                try (var rows = query.executeQuery()) { return rows.next(); }
            }
        });
    }

    public boolean review(UUID operation, int line, PaymentState expected, Instant updated, String reviewer,
                          String evidence, Instant now) throws StoreException {
        if (reviewer.isBlank() || reviewer.length() > 80 || evidence.isBlank() || evidence.length() > 256
                || evidence.codePoints().anyMatch(Character::isISOControl) || line < 0 || updated.isAfter(now.minusSeconds(300))) {
            throw new IllegalArgumentException("需要有效核对凭证，流水至少静置五分钟");
        }
        return database.transaction("登记人工复核", connection -> {
            try (var query = connection.prepareStatement("INSERT INTO yiyundomain_payment_review "
                    + "(operation_id, line_no, recorded_status, recorded_at, reviewer, evidence, reviewed_at) "
                    + "SELECT operation_id, line_no, status, updated_at, ?, ?, ? FROM yiyundomain_payment "
                    + "WHERE operation_id = ? AND line_no = ? AND status = ? AND updated_at = ? AND " + OPEN)) {
                query.setString(1, reviewer);
                query.setString(2, evidence);
                query.setLong(3, now.toEpochMilli());
                database.dialect().setUuid(query, 4, operation);
                query.setInt(5, line);
                query.setString(6, expected.name());
                query.setLong(7, updated.toEpochMilli());
                return query.executeUpdate() == 1;
            }
        });
    }

    public record Escrow(long contracts, Money deposits) { }

    public Escrow escrow() throws StoreException {
        return database.snapshot("核对在租合约与押金", this::escrow);
    }

    private Escrow escrow(Connection connection) throws SQLException {
        if (database.dialect() != Dialect.SQLITE) {
            try (var statement = connection.createStatement(); var rows = statement.executeQuery(
                    "SELECT COUNT(*), COALESCE(SUM(deposit_minor), 0) FROM yiyundomain_lease_contract WHERE ended_at IS NULL")) {
                if (!rows.next()) { throw new SQLException("缺少押金统计"); }
                return new Escrow(rows.getLong(1), new Money(rows.getBigDecimal(2).movePointLeft(Money.SCALE)));
            }
        }
        try (var query = connection.prepareStatement("SELECT deposit_minor FROM yiyundomain_lease_contract WHERE ended_at IS NULL");
             var rows = query.executeQuery()) {
            long contracts = 0;
            var total = java.math.BigDecimal.ZERO;
            while (rows.next()) {
                contracts++;
                total = total.add(java.math.BigDecimal.valueOf(rows.getLong(1), Money.SCALE));
            }
            return new Escrow(contracts, new Money(total));
        }
    }

    public Status status() throws StoreException {
        return database.snapshot("读取存储状态", connection -> {
            long bytes = -1;
            long free = -1;
            if (database.dialect() == Dialect.SQLITE) {
                long pageSize = scalar(connection, "PRAGMA page_size");
                bytes = pageSize * scalar(connection, "PRAGMA page_count");
                free = pageSize * scalar(connection, "PRAGMA freelist_count");
            }
            return new Status(database.dialect(), scalar(connection, "SELECT COUNT(*) FROM yiyundomain_domain"),
                    scalar(connection, "SELECT COUNT(*) FROM yiyundomain_member"),
                    scalar(connection, "SELECT COUNT(*) FROM yiyundomain_history"),
                    scalar(connection, "SELECT COUNT(*) FROM yiyundomain_payment WHERE " + OPEN),
                    scalar(connection, "SELECT COUNT(*) FROM yiyundomain_outbox WHERE published_at IS NULL"), bytes, free);
        });
    }

    public record Capacity(long domains, long regions, long members, long bindings, long history, long payloadBytes,
                           long payments, long invoices, long unread, long requests, long outbox) { }

    public Capacity analyze() throws StoreException {
        return database.snapshot("分析数据库容量", connection -> new Capacity(
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_domain"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_region"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_member"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_authority_binding"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_history"),
                scalar(connection, "SELECT COALESCE(SUM(LENGTH(payload)), 0) FROM yiyundomain_history"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_payment"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_lease_invoice"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_inbox WHERE is_read = 0"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_request WHERE status = 'PENDING'"),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_outbox")));
    }

    public Check check() throws StoreException {
        return database.snapshot("检查存储一致性", connection -> check(connection, database.dialect()));
    }

    static Check check(Connection connection, Dialect dialect) throws SQLException {
        var geometry = geometry(connection, dialect, false);
        long hierarchy = scalar(connection, "SELECT COUNT(*) FROM yiyundomain_domain child LEFT JOIN yiyundomain_domain parent "
                + "ON parent.id = child.parent_id WHERE child.parent_id IS NOT NULL AND (parent.id IS NULL "
                + "OR child.depth <> parent.depth + 1 OR child.world_id <> parent.world_id OR child.server_id <> parent.server_id "
                + "OR (parent.state = 2 AND child.state <> 2))") + geometry.invalid();
        long listings = scalar(connection, "SELECT COUNT(*) FROM yiyundomain_market_listing m JOIN yiyundomain_domain d ON d.id = m.domain_id "
                + "LEFT JOIN yiyundomain_rental r ON r.domain_id = m.domain_id WHERE "
                + "(m.listing_kind = 'SALE' AND (d.state <> 0 OR r.domain_id IS NOT NULL)) OR "
                + "(m.listing_kind = 'RENT' AND (r.domain_id IS NULL OR d.parent_id IS NULL OR d.inherit_members <> 0 OR d.inherit_rules <> 0))")
                + scalar(connection, "SELECT COUNT(*) FROM yiyundomain_lease l JOIN yiyundomain_lease_contract c ON l.contract_id = c.id "
                        + "JOIN yiyundomain_market_listing m ON m.domain_id = l.domain_id JOIN yiyundomain_rental r ON r.domain_id = l.domain_id "
                        + "LEFT JOIN yiyundomain_lease_invoice i ON i.contract_id = c.id AND i.invoice_no = l.invoice_no "
                        + "WHERE c.ended_at IS NOT NULL OR c.tenant_id <> l.tenant_id OR c.domain_id <> l.domain_id "
                        + "OR c.listing_id <> m.listing_id OR c.deposit_minor <> r.deposit_minor OR c.started_at <> l.started_at "
                        + "OR i.contract_id IS NULL OR i.period_end <> l.expires_at OR EXISTS (SELECT 1 FROM yiyundomain_lease_invoice later "
                        + "WHERE later.contract_id = c.id AND later.invoice_no > l.invoice_no)")
                + scalar(connection, "SELECT COUNT(*) FROM yiyundomain_lease_contract c LEFT JOIN yiyundomain_lease l ON l.contract_id = c.id "
                        + "WHERE c.ended_at IS NULL AND l.contract_id IS NULL");
        long cursors = scalar(connection, "SELECT COUNT(*) FROM yiyundomain_sync_cursor c LEFT JOIN yiyundomain_stream s ON s.origin = c.origin "
                + "WHERE s.origin IS NULL OR c.last_seq > s.head OR c.last_seq < 0");
        long foreignKeys = dialect == Dialect.SQLITE
                ? scalar(connection, "SELECT COUNT(*) FROM pragma_foreign_key_check WHERE substr([table], 1, 12) = 'yiyundomain_'") : -1;
        long grants = scalar(connection, "SELECT COUNT(*) FROM yiyundomain_group_domain g LEFT JOIN yiyundomain_domain d ON d.id = g.domain_id "
                + "WHERE d.id IS NULL OR g.owner <> d.owner OR g.owner_since <> d.owner_since")
                + scalar(connection, "SELECT COUNT(*) FROM yiyundomain_authority_binding b "
                        + "LEFT JOIN yiyundomain_domain d ON d.id = b.domain_id "
                        + "LEFT JOIN yiyundomain_domain_group g ON g.owner = b.owner AND g.group_id = b.group_id "
                        + "LEFT JOIN yiyundomain_role r ON r.owner = b.owner AND r.role_id = b.role_id "
                        + "WHERE (b.domain_id IS NOT NULL AND (d.id IS NULL OR d.owner <> b.owner OR d.owner_since <> b.owner_since)) "
                        + "OR (b.group_id IS NOT NULL AND g.group_id IS NULL) OR (b.role_id IS NOT NULL AND r.role_id IS NULL)");
        return new Check(hierarchy, listings, cursors, foreignKeys, geometry.teleportWarnings(), grants);
    }

    private record Siblings(String server, UUID world, @Nullable UUID parent) { }
    private record Plot(UUID id, DomainShape shape) { }
    record Geometry(int invalid, int areas, int teleportWarnings) { }

    private static boolean validTeleport(java.sql.ResultSet rows, DomainShape shape) throws SQLException {
        if (rows.getObject("tp_x") == null) { return true; }
        double east = rows.getDouble("tp_x");
        double height = rows.getDouble("tp_y");
        double south = rows.getDouble("tp_z");
        return Double.isFinite(east) && Double.isFinite(height) && Double.isFinite(south)
                && Float.isFinite(rows.getFloat("tp_yaw")) && Float.isFinite(rows.getFloat("tp_pitch"))
                && shape.contains((int) Math.floor(east), (int) Math.floor(height), (int) Math.floor(south));
    }

    static Geometry geometry(Connection connection, Dialect dialect, boolean repairAreas) throws SQLException {
        var regions = new HashMap<UUID, List<RegionView>>();
        var invalid = new HashSet<UUID>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT * FROM yiyundomain_region ORDER BY domain_id, sort_order")) {
            while (rows.next()) {
                UUID id = Objects.requireNonNull(dialect.getUuid(rows, "domain_id"));
                var parts = regions.computeIfAbsent(id, ignored -> new ArrayList<>());
                if (parts.size() >= DomainShape.MAX_REGIONS || rows.getInt("sort_order") != parts.size()) {
                    invalid.add(id);
                    continue;
                }
                try {
                    parts.add(new RegionView(rows.getInt("region_id"), rows.getString("name"),
                            new Cuboid(rows.getInt("min_x"), rows.getInt("min_y"), rows.getInt("min_z"),
                                    rows.getInt("max_x"), rows.getInt("max_y"), rows.getInt("max_z"))));
                } catch (IllegalArgumentException error) { invalid.add(id); }
            }
        }
        var shapes = new HashMap<UUID, DomainShape>();
        var siblings = new HashMap<Siblings, List<Plot>>();
        var areas = new HashSet<UUID>();
        int teleportWarnings = 0;
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT id, server_id, world_id, parent_id, next_region_id, is_flat, footprint_area, state, "
                     + "tp_x, tp_y, tp_z, tp_yaw, tp_pitch FROM yiyundomain_domain ORDER BY depth")) {
            while (rows.next()) {
                UUID id = Objects.requireNonNull(dialect.getUuid(rows, "id"));
                UUID parent = dialect.getUuid(rows, "parent_id");
                var parts = regions.remove(id);
                if (parts == null) { invalid.add(id); continue; }
                try {
                    var shape = new DomainShape(parts, rows.getInt("next_region_id"), rows.getInt("is_flat") != 0);
                    shapes.put(id, shape);
                    if (!validTeleport(rows, shape)) { teleportWarnings++; }
                    if (shape.footprintArea() != rows.getLong("footprint_area")) { areas.add(id); }
                    if (rows.getInt("state") != 2) {
                        Siblings key = new Siblings(rows.getString("server_id"), Objects.requireNonNull(dialect.getUuid(rows, "world_id")), parent);
                        siblings.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Plot(id, shape));
                    }
                    if (parent != null && rows.getInt("state") != 2) {
                        DomainShape outer = shapes.get(parent);
                        if (outer == null || !outer.strictlyCovers(shape)) { invalid.add(id); }
                    }
                } catch (IllegalArgumentException | ArithmeticException error) { invalid.add(id); }
            }
        }
        invalid.addAll(regions.keySet());
        for (var group : siblings.values()) {
            group.sort(java.util.Comparator.comparingInt(plot -> plot.shape().envelope().minX()));
            for (int index = 0; index < group.size(); index++) {
                Plot current = group.get(index);
                for (int next = index + 1; next < group.size(); next++) {
                    Plot other = group.get(next);
                    if (other.shape().envelope().minX() > current.shape().envelope().maxX()) { break; }
                    if (current.shape().intersects(other.shape())) {
                        invalid.add(current.id());
                        invalid.add(other.id());
                    }
                }
            }
        }
        if (repairAreas && invalid.isEmpty() && !areas.isEmpty()) {
            try (var update = connection.prepareStatement("UPDATE yiyundomain_domain SET footprint_area = ? WHERE id = ?")) {
                for (UUID id : areas) {
                    update.setLong(1, shapes.get(id).footprintArea());
                    dialect.setUuid(update, 2, id);
                    if (update.executeUpdate() != 1) { throw new SQLException("领地记录发生变化"); }
                }
            }
        } else { invalid.addAll(areas); }
        return new Geometry(invalid.size(), areas.size(), teleportWarnings);
    }

    public record Finance(Dialect dialect, long pending, long unpublished, Escrow escrow, List<PaymentLine> lines) { }

    public Finance finance(int offset, int limit) throws StoreException {
        validatePage(offset, limit);
        return database.snapshot("核对领地资金", connection -> new Finance(database.dialect(),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_payment WHERE " + OPEN),
                scalar(connection, "SELECT COUNT(*) FROM yiyundomain_outbox WHERE published_at IS NULL"),
                escrow(connection), pending(connection, offset, limit)));
    }

    private static void validatePage(int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 100) { throw new IllegalArgumentException("无效的分页范围"); }
    }

    public List<PaymentLine> pending(int offset, int limit) throws StoreException {
        validatePage(offset, limit);
        return database.snapshot("查询待核对资金", connection -> pending(connection, offset, limit));
    }

    private List<PaymentLine> pending(Connection connection, int offset, int limit) throws SQLException {
        Dialect dialect = database.dialect();
        List<PaymentLine> lines = new ArrayList<>();
        try (var statement = connection.prepareStatement("SELECT * FROM yiyundomain_payment WHERE " + OPEN
                + " ORDER BY updated_at, operation_id, line_no LIMIT ? OFFSET ?")) {
            statement.setInt(1, limit);
            statement.setInt(2, offset);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    lines.add(new PaymentLine(Objects.requireNonNull(dialect.getUuid(rows, "operation_id")), rows.getInt("line_no"),
                            Objects.requireNonNull(dialect.getUuid(rows, "domain_id")), rows.getString("kind"),
                            dialect.getUuid(rows, "payer_id"), dialect.getUuid(rows, "payee_id"),
                            Money.fromMinor(rows.getLong("amount_minor")), Money.fromMinor(rows.getLong("fee_minor")),
                            PaymentState.valueOf(rows.getString("status")), Instant.ofEpochMilli(rows.getLong("updated_at"))));
                }
            }
        }
        return List.copyOf(lines);
    }

    private static long scalar(Connection connection, String query) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(query)) {
            if (!result.next()) {
                throw new SQLException("缺少诊断结果");
            }
            return result.getLong(1);
        }
    }
}
