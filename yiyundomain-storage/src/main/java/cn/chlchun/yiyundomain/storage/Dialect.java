/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import java.nio.ByteBuffer;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 支持的数据库。差别只有驱动、迁移脚本目录和 UUID 的存储类型，SQL 语句都是通用写法。
public enum Dialect {
    SQLITE("org.sqlite.JDBC", "sqlite", "sqlite"),
    MYSQL("com.mysql.cj.jdbc.Driver", "mysql", "mysql"),
    MARIADB("org.mariadb.jdbc.Driver", "mysql", "mariadb"),
    POSTGRESQL("org.postgresql.Driver", "postgresql", "postgresql");

    private final String driver;
    private final String migrations;
    private final String librarySet;

    Dialect(String driver, String migrations, String librarySet) {
        this.driver = driver;
        this.migrations = migrations;
        this.librarySet = librarySet;
    }

    String driver() {
        return driver;
    }

    String migrations() {
        return "classpath:db/migration/" + migrations;
    }

    /// 运行时依赖清单中的分组名。
    public String librarySet() {
        return librarySet;
    }

    void setUuid(PreparedStatement statement, int index, @Nullable UUID value) throws SQLException {
        if (this == POSTGRESQL) {
            if (value == null) {
                statement.setNull(index, Types.OTHER);
            } else {
                statement.setObject(index, value);
            }
        } else if (value == null) {
            statement.setNull(index, Types.BINARY);
        } else {
            statement.setBytes(index, ByteBuffer.allocate(16)
                    .putLong(value.getMostSignificantBits()).putLong(value.getLeastSignificantBits()).array());
        }
    }

    @Nullable UUID getUuid(ResultSet row, String column) throws SQLException {
        if (this == POSTGRESQL) {
            return row.getObject(column, UUID.class);
        }
        return decode(row.getBytes(column));
    }

    @Nullable UUID getUuid(ResultSet row, int column) throws SQLException {
        return this == POSTGRESQL ? row.getObject(column, UUID.class) : decode(row.getBytes(column));
    }

    private static @Nullable UUID decode(byte @Nullable [] bytes) {
        if (bytes == null) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }
}
