package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.AddonPlayerData;
import cn.chlchun.yiyundomain.api.AddonPlayerData.Entry;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class JdbcAddonPlayerData {
    private final Database database;
    private final String namespace;

    public JdbcAddonPlayerData(Database database, String pluginName) {
        this.database = database;
        if (!pluginName.matches("[a-zA-Z0-9_.-]{1,128}")) { throw new IllegalArgumentException("非法附属名称"); }
        namespace = pluginName.toLowerCase(Locale.ROOT);
    }

    public Entry read(UUID player) throws StoreException {
        Objects.requireNonNull(player);
        return database.snapshot("读取附属玩家数据", connection -> {
            try (var query = connection.prepareStatement("SELECT revision, schema_version, data_value FROM yiyundomain_addon_player_data "
                    + "WHERE namespace = ? AND player_id = ?")) {
                query.setString(1, namespace);
                database.dialect().setUuid(query, 2, player);
                try (var rows = query.executeQuery()) {
                    return rows.next() ? new Entry(rows.getLong(1), rows.getInt(2), Optional.ofNullable(rows.getString(3))) : Entry.EMPTY;
                }
            }
        });
    }

    public boolean compareAndSet(UUID player, long expectedRevision, int schema, Optional<String> value) throws StoreException {
        Objects.requireNonNull(player);
        if (expectedRevision < 0 || expectedRevision == Long.MAX_VALUE || schema < 1) {
            throw new IllegalArgumentException("无效的附属数据版本");
        }
        value.ifPresent(text -> {
            if (text.length() > AddonPlayerData.MAX_BYTES || text.indexOf(0) >= 0 || !StandardCharsets.UTF_8.newEncoder().canEncode(text)
                    || text.getBytes(StandardCharsets.UTF_8).length > AddonPlayerData.MAX_BYTES) {
                throw new IllegalArgumentException("附属玩家数据必须为不含 NUL 的 UTF-8 文本，最多 32 KiB");
            }
        });
        boolean initial = expectedRevision == 0;
        boolean mysql = database.dialect() == Dialect.MYSQL || database.dialect() == Dialect.MARIADB;
        String sql = initial
                ? "INSERT INTO yiyundomain_addon_player_data (schema_version, data_value, namespace, player_id, revision) VALUES (?, ?, ?, ?, 1)"
                        + (mysql ? "" : " ON CONFLICT (namespace, player_id) DO NOTHING")
                : "UPDATE yiyundomain_addon_player_data SET schema_version = ?, data_value = ?, revision = revision + 1 "
                        + "WHERE namespace = ? AND player_id = ? AND revision = ? AND schema_version <= ?";
        return database.transaction("保存附属玩家数据", connection -> {
            try (var write = connection.prepareStatement(sql)) {
                write.setInt(1, schema);
                write.setString(2, value.orElse(null));
                write.setString(3, namespace);
                database.dialect().setUuid(write, 4, player);
                if (!initial) {
                    write.setLong(5, expectedRevision);
                    write.setInt(6, schema);
                }
                return write.executeUpdate() == 1;
            } catch (SQLException failure) {
                if (initial && mysql && failure.getErrorCode() == 1062) { return false; }
                throw failure;
            }
        });
    }
}
