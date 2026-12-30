package cn.chlchun.yiyundomain.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;

final class StorageBaseline {
    private static final List<String> SCRIPTS = List.of("domain_storage");
    static final int CURRENT = SCRIPTS.size();
    static final List<String> TABLES = List.of("domain", "region", "flag", "domain_rule",
            "role_book", "team", "team_member", "domain_group", "group_domain", "authority_binding",
            "role", "role_rule", "member", "member_rule", "attachment", "market_listing", "rental",
            "lease_contract", "lease_invoice", "lease", "lease_guest", "lease_rule", "player", "operation", "history",
            "payment", "draft", "upkeep", "template", "template_rule", "inbox", "request", "server", "world",
            "outbox", "stream", "sync_cursor", "owner_guard", "ticket", "quota", "payment_review", "addon_player_data");
    private static final Set<String> REQUIRED = TABLES.stream().map(name -> "yiyundomain_" + name)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private StorageBaseline() { }

    private static SQLException incompatible() {
        return new SQLException("数据库结构或迁移记录与当前 V1 不兼容（含已撤回的同名构建），请停服备份并使用空库，不要手动修改迁移记录");
    }

    private static int checksum(Dialect dialect, String script) throws SQLException {
        String path = dialect.migrations().substring("classpath:".length()) + "/" + script;
        try (var stream = StorageBaseline.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) { throw new SQLException("缺少数据库脚本: " + path); }
            CRC32 checksum = new CRC32();
            new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .forEach(line -> checksum.update(line.getBytes(StandardCharsets.UTF_8)));
            return (int) checksum.getValue();
        } catch (IOException failure) {
            throw new SQLException("无法读取数据库脚本: " + path, failure);
        }
    }

    static int prepare(Connection connection, Dialect dialect) throws SQLException {
        String schema = dialect == Dialect.POSTGRESQL ? connection.getSchema() : null;
        Set<String> tables = new HashSet<>();
        try (var rows = connection.getMetaData().getTables(connection.getCatalog(), schema, "yiyundomain_%", new String[]{"TABLE"})) {
            while (rows.next()) { tables.add(rows.getString("TABLE_NAME")); }
        }
        if (tables.contains("yiyundomain_sale") || tables.contains("yiyundomain_spent")) { throw incompatible(); }
        boolean empty = Collections.disjoint(tables, REQUIRED);
        if (!tables.contains("yiyundomain_schema_history")) {
            if (!empty) { throw incompatible(); }
            return 0;
        }
        int version = 0;
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT version, script, checksum, success, description, type "
                     + "FROM yiyundomain_schema_history WHERE type <> 'TABLE' ORDER BY installed_rank")) {
            boolean present = rows.next();
            if (present && "BASELINE".equals(rows.getString(6))) {
                if (!"0".equals(rows.getString(1)) || !rows.getBoolean(4)) { throw incompatible(); }
                present = rows.next();
            }
            if (empty && !present) { return 0; }
            if (!tables.containsAll(REQUIRED) || !present) { throw incompatible(); }
            do {
                if (version >= CURRENT) { throw incompatible(); }
                String name = SCRIPTS.get(version++);
                String script = "V" + version + "__" + name + ".sql";
                if (!Integer.toString(version).equals(rows.getString(1)) || !rows.getBoolean(4)
                        || !script.equals(rows.getString(2))
                        || !name.replace('_', ' ').equals(rows.getString(5)) || !"SQL".equals(rows.getString(6))
                        || rows.getObject(3) == null || rows.getInt(3) != checksum(dialect, script)) { throw incompatible(); }
            } while (rows.next());
        }
        requireColumn(connection, schema, "yiyundomain_role_book", "policy_json");
        requireColumn(connection, schema, "yiyundomain_domain", "spent_minor");
        requireColumn(connection, schema, "yiyundomain_market_listing", "listing_kind");
        requireColumn(connection, schema, "yiyundomain_domain", "is_flat");
        requireColumn(connection, schema, "yiyundomain_draft", "workspace");
        requireColumn(connection, schema, "yiyundomain_payment_review", "reviewed_at");
        requireColumn(connection, schema, "yiyundomain_addon_player_data", "schema_version");
        return version;
    }

    private static void requireColumn(Connection connection, String schema, String table, String column) throws SQLException {
        try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), schema, table, column)) {
            while (columns.next()) {
                if (table.equals(columns.getString("TABLE_NAME")) && column.equals(columns.getString("COLUMN_NAME"))) { return; }
            }
        }
        throw incompatible();
    }
}
