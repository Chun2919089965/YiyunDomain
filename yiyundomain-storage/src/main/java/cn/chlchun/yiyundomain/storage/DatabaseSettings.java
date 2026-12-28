/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import java.nio.file.Path;
import java.util.Objects;

/// 数据库连接设置。
///
/// @param poolSize 连接池大小；SQLite 固定为 1，因为它同一时间只允许一个写入者
public record DatabaseSettings(Dialect dialect, String jdbcUrl, String user, String password, int poolSize) {

    public DatabaseSettings {
        Objects.requireNonNull(dialect, "dialect");
        Objects.requireNonNull(jdbcUrl, "jdbcUrl");
        if (poolSize < 1) {
            throw new IllegalArgumentException("连接池大小至少为 1");
        }
    }

    public static DatabaseSettings sqlite(Path file) {
        return new DatabaseSettings(Dialect.SQLITE, "jdbc:sqlite:" + file.toAbsolutePath(), "", "", 1);
    }

    public static DatabaseSettings server(Dialect dialect, String host, int port, String database, String user,
                                          String password, int poolSize) {
        String scheme = switch (dialect) {
            case MYSQL -> "mysql";
            case MARIADB -> "mariadb";
            case POSTGRESQL -> "postgresql";
            case SQLITE -> throw new IllegalArgumentException("SQLite 使用文件路径");
        };
        return new DatabaseSettings(dialect, "jdbc:" + scheme + "://" + host + ":" + port + "/" + database, user,
                password, poolSize);
    }

    /// 不输出密码。
    @Override
    public String toString() {
        return "DatabaseSettings[" + dialect + ", " + jdbcUrl + ", pool=" + poolSize + "]";
    }
}
