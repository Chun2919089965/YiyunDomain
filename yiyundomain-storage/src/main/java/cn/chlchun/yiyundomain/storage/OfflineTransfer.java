package cn.chlchun.yiyundomain.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

public final class OfflineTransfer {
    private static final Set<String> PLAYERS = Set.of("owner", "player_id", "target_id", "landlord_id", "tenant_id", "payee_id",
            "payer_id", "actor_id", "requester", "target_player", "resolved_by");

    private OfflineTransfer() { }

    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 2 || !(arguments[1].equals("preview") || arguments[1].equals("confirm"))) {
            throw new IllegalArgumentException("<transfer.properties> preview|confirm");
        }
        var config = new Properties();
        try (var input = Files.newBufferedReader(Path.of(arguments[0]))) { config.load(input); }
        DatabaseSettings source = settings(config, "source");
        DatabaseSettings target = settings(config, "target");
        var mapping = mapping(config);
        boolean confirm = arguments[1].equals("confirm");
        if (confirm && !"true".equals(config.getProperty("offline-and-backed-up"))) {
            throw new IllegalArgumentException("先停服、核实身份并完成备份，再确认 offline-and-backed-up=true");
        }
        transfer(source, target, mapping, confirm, "true".equals(config.getProperty("repair-areas")))
                .forEach((table, rows) -> System.out.println(table + "=" + rows));
        System.out.println(confirm ? "已完成，切换前请核对外部经济与附属数据" : "仅预览，未写入目标库");
    }

    private static DatabaseSettings settings(Properties config, String prefix) {
        Dialect dialect = Dialect.valueOf(config.getProperty(prefix + ".type"));
        if (dialect == Dialect.SQLITE) { return DatabaseSettings.sqlite(Path.of(config.getProperty(prefix + ".file"))); }
        return DatabaseSettings.server(dialect, config.getProperty(prefix + ".host", "localhost"),
                Integer.parseInt(config.getProperty(prefix + ".port", dialect == Dialect.POSTGRESQL ? "5432" : "3306")),
                java.util.Objects.requireNonNull(config.getProperty(prefix + ".database")),
                java.util.Objects.requireNonNull(config.getProperty(prefix + ".user")), config.getProperty(prefix + ".password", ""), 3);
    }

    static Map<String, Map<UUID, UUID>> mapping(Properties config) {
        Map<String, Map<UUID, UUID>> mappings = new LinkedHashMap<>();
        for (String kind : List.of("player", "world")) {
            Map<UUID, UUID> changes = new LinkedHashMap<>();
            for (String key : config.stringPropertyNames()) {
                if (!key.startsWith(kind + ".")) { continue; }
                UUID old = UUID.fromString(key.substring(kind.length() + 1));
                UUID next = UUID.fromString(config.getProperty(key));
                if (old.equals(next) || changes.containsValue(next) || changes.containsKey(next) || changes.containsValue(old)
                        || changes.putIfAbsent(old, next) != null) { throw new IllegalArgumentException("UUID 映射重复或交叉"); }
            }
            mappings.put(kind, Map.copyOf(changes));
        }
        return Map.copyOf(mappings);
    }

    private static Connection readOnly(DatabaseSettings settings) throws SQLException, IOException {
        if (settings.dialect() == Dialect.SQLITE) {
            Path file = Path.of(settings.jdbcUrl().substring("jdbc:sqlite:".length())).toRealPath();
            return DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro");
        }
        Connection connection = DriverManager.getConnection(settings.jdbcUrl(), settings.user(), settings.password());
        try {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            return connection;
        } catch (SQLException failure) {
            connection.close();
            throw failure;
        }
    }

    static Map<String, Long> transfer(DatabaseSettings source, DatabaseSettings target, Map<String, Map<UUID, UUID>> mapping,
                                      boolean confirm) throws Exception {
        return transfer(source, target, mapping, confirm, false);
    }

    static Map<String, Long> transfer(DatabaseSettings source, DatabaseSettings target, Map<String, Map<UUID, UUID>> mapping,
                                      boolean confirm, boolean repairAreas) throws Exception {
        if (source.jdbcUrl().equals(target.jdbcUrl())) { throw new SQLException("源库与目标库相同"); }
        try (Connection input = readOnly(source)) {
            input.setAutoCommit(false);
            if (StorageBaseline.prepare(input, source.dialect()) != StorageBaseline.CURRENT) { throw new SQLException("请先将源库升级至当前版本"); }
            if (count(input, "server", " WHERE heartbeat <> 0") != 0) { throw new SQLException("请先正常关闭所有节点"); }
            boolean remap = mapping.values().stream().anyMatch(values -> !values.isEmpty());
            if (remap && (count(input, "outbox", " WHERE published_at IS NULL") != 0 || count(input, "ticket", "") != 0)) {
                throw new SQLException("映射身份之前请先排空跨服消息与传送票据");
            }
            Map<String, Long> counts = new LinkedHashMap<>();
            var geometry = StorageDiagnostics.geometry(input, source.dialect(), false);
            if (geometry.invalid() > 0) {
                System.out.println("geometry.invalid=" + geometry.invalid() + " footprint_area=" + geometry.areas());
                if (confirm && (!repairAreas || geometry.areas() != geometry.invalid())) {
                    throw new SQLException("领地几何异常，请检查预览。仅允许在目标副本中修复面积");
                }
            }
            for (String table : StorageBaseline.TABLES) {
                counts.put(table, count(input, table, ""));
                if (remap) { validateMapping(input, source.dialect(), table, mapping); }
            }
            if (target.dialect() != Dialect.SQLITE || Files.exists(Path.of(target.jdbcUrl().substring("jdbc:sqlite:".length())))) {
                try (Connection check = readOnly(target)) {
                    if (StorageBaseline.prepare(check, target.dialect()) != 0) { throw new SQLException("目标必须是未初始化的空库"); }
                }
            }
            if (!confirm) { return counts; }
            try (Database destination = Database.open(target)) {
                destination.transaction("离线迁移", output -> {
                    for (String table : StorageBaseline.TABLES) {
                        if (count(output, table, "") != 0) { throw new SQLException("目标非空：" + table); }
                        copy(input, output, source.dialect(), target.dialect(), table, mapping);
                        if (count(output, table, "") != counts.get(table)) { throw new SQLException("行数不符：" + table); }
                    }
                    if (target.dialect() == Dialect.POSTGRESQL && counts.get("flag") > 0) {
                        try (var statement = output.createStatement()) {
                            statement.execute("SELECT setval(pg_get_serial_sequence('yiyundomain_flag','id'), MAX(id)) FROM yiyundomain_flag");
                        }
                    }
                    if (StorageDiagnostics.geometry(output, target.dialect(), repairAreas).invalid() != 0) {
                        throw new SQLException("目标副本几何检查失败");
                    }
                    return null;
                });
                var result = new StorageDiagnostics(destination).check();
                if (result.hasErrors()) {
                    throw new SQLException("迁移后检查失败，禁止切换：" + result);
                }
                new JdbcDomainStore(destination).initial();
            }
            return counts;
        }
    }

    private static long count(Connection connection, String table, String filter) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery("SELECT COUNT(*) FROM yiyundomain_" + table + filter)) {
            if (!result.next()) { throw new SQLException("无法读取行数"); }
            return result.getLong(1);
        }
    }

    private static Map<UUID, UUID> remapping(String table, String column, Map<String, Map<UUID, UUID>> mappings) {
        if (column.equals("world_id")) { return mappings.get("world"); }
        if (PLAYERS.contains(column) || table.equals("player") && column.equals("id")) { return mappings.get("player"); }
        return Map.of();
    }

    private static List<String> columns(Connection connection, String table) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT * FROM yiyundomain_" + table + " WHERE 1=0")) {
            List<String> names = new ArrayList<>();
            for (int index = 1; index <= rows.getMetaData().getColumnCount(); index++) {
                String name = rows.getMetaData().getColumnName(index);
                if (!name.matches("[a-z][a-z0-9_]*")) { throw new SQLException("未知列名"); }
                names.add(name);
            }
            return names;
        }
    }

    private static void validateMapping(Connection input, Dialect dialect, String table, Map<String, Map<UUID, UUID>> mappings) throws SQLException {
        for (String column : columns(input, table)) {
            for (UUID target : remapping(table, column, mappings).values()) {
                try (var query = input.prepareStatement("SELECT 1 FROM yiyundomain_" + table + " WHERE " + column + " = ? LIMIT 1")) {
                    dialect.setUuid(query, 1, target);
                    try (var rows = query.executeQuery()) {
                        if (rows.next()) { throw new SQLException("拒绝合并已存在的身份：" + table + "." + column); }
                    }
                }
            }
        }
    }

    private static void copy(Connection input, Connection output, Dialect source, Dialect target, String table,
                             Map<String, Map<UUID, UUID>> mapping) throws SQLException {
        var columns = columns(output, table);
        if (!columns.equals(columns(input, table))) { throw new SQLException("源和目标的字段不同：" + table); }
        String override = table.equals("flag") && target == Dialect.POSTGRESQL ? " OVERRIDING SYSTEM VALUE" : "";
        String insert = "INSERT INTO yiyundomain_" + table + override + " VALUES (" + String.join(",", Collections.nCopies(columns.size(), "?")) + ")";
        try (var read = input.createStatement(); var write = output.prepareStatement(insert); var encoder = new HistoryPayload.Encoder()) {
            read.setFetchSize(256);
            try (var rows = read.executeQuery("SELECT * FROM yiyundomain_" + table)) {
                int batch = 0;
                while (rows.next()) {
                    HistoryPayload history = table.equals("history") ? remapHistory(rows, mapping, encoder) : null;
                    for (int index = 1; index <= columns.size(); index++) {
                        String column = columns.get(index - 1);
                        if (history != null && column.equals("payload")) { write.setBytes(index, history.bytes()); continue; }
                        if (history != null && column.equals("codec")) { write.setInt(index, history.codec()); continue; }
                        Object value = rows.getObject(index);
                        if (column.equals("policy_json") && !mapping.get("player").isEmpty()) {
                            value = remapPolicy(rows.getString(index), mapping.get("player"));
                        }
                        if (table.equals("attachment") && column.equals("data_value") && "yiyundomain".equals(rows.getString("namespace"))
                                && "recycle".equals(rows.getString("data_key"))) {
                            String marker = rows.getString(index);
                            int separator = marker.indexOf(':');
                            if (separator != 36) { throw new SQLException("回收站所有者标记损坏"); }
                            UUID owner = UUID.fromString(marker.substring(0, separator));
                            value = mapping.get("player").getOrDefault(owner, owner) + marker.substring(separator);
                        }
                        if (value instanceof UUID || value instanceof byte[]) {
                            if (value instanceof byte[] bytes && bytes.length != 16) { throw new SQLException("无效 UUID"); }
                            UUID original = source.getUuid(rows, index);
                            target.setUuid(write, index, remapping(table, column, mapping).getOrDefault(original, original));
                        } else if (value == null) { write.setNull(index, Types.NULL); }
                        else { write.setObject(index, value); }
                    }
                    write.addBatch();
                    if (++batch == 256) { write.executeBatch(); batch = 0; }
                }
                if (batch > 0) { write.executeBatch(); }
            }
        }
    }

    private static String remapPolicy(String json, Map<UUID, UUID> players) throws SQLException {
        var policy = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        var powers = policy.getAsJsonObject("powers");
        for (String key : List.copyOf(powers.keySet())) {
            String[] parts = key.split(":", 4);
            if (parts.length != 4) { continue; }
            UUID replacement = players.get(UUID.fromString(parts[1]));
            if (replacement == null) { continue; }
            parts[1] = replacement.toString();
            String target = String.join(":", parts);
            if (powers.has(target)) { throw new SQLException("个人管理权限映射冲突"); }
            powers.add(target, powers.remove(key));
        }
        return policy.toString();
    }

    private static HistoryPayload remapHistory(ResultSet rows, Map<String, Map<UUID, UUID>> mapping, HistoryPayload.Encoder encoder)
            throws SQLException {
        var original = new HistoryPayload(rows.getInt("codec"), rows.getBytes("payload"));
        if (mapping.values().stream().allMatch(Map::isEmpty)) { return original; }
        if (rows.getInt("payload_version") != HistoryPayload.VERSION) { throw new SQLException("未知历史版本"); }
        var change = HistoryJson.Change.parse(original.decode());
        for (var side : new com.google.gson.JsonObject[]{change.before(), change.after()}) {
            if (side == null) { continue; }
            for (var entry : mapping.get("world").entrySet()) { replace(side, "world", entry); }
            for (var entry : mapping.get("player").entrySet()) {
                replace(side, "owner", entry);
                String key = "member." + entry.getKey();
                if (side.has(key)) {
                    String target = "member." + entry.getValue();
                    if (side.has(target)) { throw new SQLException("历史成员冲突"); }
                    side.add(target, side.remove(key));
                }
                if (side.has("sale")) { replace(side.getAsJsonObject("sale"), "buyer", entry); }
                if (side.has("rental")) {
                    var rental = side.getAsJsonObject("rental");
                    replace(rental, "tenant", entry);
                    if (rental.has("guests")) {
                        rental.addProperty("guests", rental.get("guests").getAsString().replace(entry.getKey().toString(), entry.getValue().toString()));
                    }
                }
            }
        }
        return change.encode(encoder);
    }

    private static void replace(com.google.gson.JsonObject object, String field, Map.Entry<UUID, UUID> entry) {
        if (object.has(field) && object.get(field).isJsonPrimitive() && object.get(field).getAsString().equals(entry.getKey().toString())) {
            object.addProperty(field, entry.getValue().toString());
        }
    }
}
