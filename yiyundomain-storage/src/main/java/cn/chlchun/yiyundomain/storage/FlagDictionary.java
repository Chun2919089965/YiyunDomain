package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class FlagDictionary {
    private final Map<FlagKey, Integer> committed;
    private final Dialect dialect;
    private final Map<FlagKey, Integer> ids = new HashMap<>();
    private Set<FlagKey> removed = Set.of();

    FlagDictionary(Map<FlagKey, Integer> committed, Dialect dialect) {
        this.committed = committed;
        this.dialect = dialect;
    }

    void publish() {
        removed.forEach(committed::remove);
        committed.putAll(ids);
    }

    static boolean hasServers(Connection connection) throws SQLException {
        try (var query = connection.createStatement(); var rows = query.executeQuery("SELECT 1 FROM yiyundomain_server LIMIT 1")) {
            return rows.next();
        }
    }

    void remove(Connection connection, DomainSnapshot before, Set<FlagKey> keys) throws SQLException {
        if (before.server() != null || hasServers(connection)) {
            throw new SQLException("不能在群组数据库中清理权限");
        }
        try (var delete = connection.prepareStatement("DELETE FROM yiyundomain_flag WHERE flag_key = ?")) {
            for (FlagKey key : keys) {
                if (key.namespace().equals(FlagKey.BUILTIN_NAMESPACE) || before.flags().id(key) >= 0) {
                    throw new SQLException("不能清理内置或已注册的权限: " + key);
                }
                delete.setString(1, key.asString());
                delete.addBatch();
                ids.remove(key);
            }
            delete.executeBatch();
        }
        removed = keys;
    }

    int id(Connection connection, FlagKey key) throws SQLException {
        Integer cached = committed.get(key);
        if (cached == null) {
            cached = ids.get(key);
        }
        if (cached != null) {
            return cached;
        }
        int found = find(connection, key, false);
        if (found == 0) {
            String suffix = switch (dialect) {
                case MYSQL, MARIADB -> " ON DUPLICATE KEY UPDATE id = id";
                case POSTGRESQL, SQLITE -> " ON CONFLICT (flag_key) DO NOTHING";
            };
            try (var insert = connection.prepareStatement("INSERT INTO yiyundomain_flag (flag_key) VALUES (?)" + suffix)) {
                insert.setString(1, key.asString());
                insert.executeUpdate();
            }
            found = find(connection, key, true);
            if (found == 0) {
                throw new SQLException("权限字典更新失败: " + key);
            }
        }
        ids.put(key, found);
        return found;
    }

    private int find(Connection connection, FlagKey key, boolean inserted) throws SQLException {
        String lock = inserted && (dialect == Dialect.MYSQL || dialect == Dialect.MARIADB) ? " FOR UPDATE" : "";
        try (var select = connection.prepareStatement("SELECT id FROM yiyundomain_flag WHERE flag_key = ?" + lock)) {
            select.setString(1, key.asString());
            try (var result = select.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }
}
