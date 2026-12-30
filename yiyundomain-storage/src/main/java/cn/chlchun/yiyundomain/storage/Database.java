/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import java.sql.DriverManager;
import java.util.UUID;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;

/// 连接池和数据库迁移。打开时自动把表结构升级到最新版本。
public final class Database implements AutoCloseable {

    private final HikariDataSource dataSource;
    private final Dialect dialect;

    private Database(HikariDataSource dataSource, Dialect dialect) {
        this.dataSource = dataSource;
        this.dialect = dialect;
    }

    public static Database open(DatabaseSettings settings) throws StoreException {
        return open(settings, Integer.getInteger("yiyundomain.backup-for-schema", 0));
    }

    static Database open(DatabaseSettings settings, int backupForSchema) throws StoreException {
        HikariDataSource dataSource = null;
        try {
            HikariConfig config = new HikariConfig();
            config.setPoolName("YiyunDomain");
            config.setDriverClassName(settings.dialect().driver());
            config.setJdbcUrl(settings.jdbcUrl());
            if (settings.dialect() == Dialect.SQLITE) {
                config.setMaximumPoolSize(1);
                config.addDataSourceProperty("foreign_keys", "true");
                config.addDataSourceProperty("busy_timeout", "10000");
                config.setConnectionInitSql("PRAGMA wal_autocheckpoint = 4096");
            } else {
                config.setUsername(settings.user());
                config.setPassword(settings.password());
                config.setMaximumPoolSize(settings.poolSize());
                // 把成批的插入合并成一条语句。更新和删除仍然返回每一条影响的行数，冲突检查依赖它。
                switch (settings.dialect()) {
                    case MYSQL -> config.addDataSourceProperty("rewriteBatchedStatements", "true");
                    case POSTGRESQL -> config.addDataSourceProperty("reWriteBatchedInserts", "true");
                    case MARIADB, SQLITE -> { }
                }
            }
            dataSource = new HikariDataSource(config);
            Database database = new Database(dataSource, settings.dialect());
            int current = database.schemaVersion();
            if (settings.dialect() == Dialect.SQLITE) {
                try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
                    statement.execute("PRAGMA journal_mode = WAL");
                }
            }
            Flyway flyway = Flyway.configure(Database.class.getClassLoader())
                    .dataSource(dataSource)
                    .locations(settings.dialect().migrations())
                    .table("yiyundomain_schema_history")
                    // 数据库里可能已有其他插件的表：从 0 开始建立基线，再执行我们自己的脚本。
                    .baselineOnMigrate(true)
                    .baselineVersion("0")
                    .ignoreMigrationPatterns(new String[0])
                    .load();
            if (current > 0 && current < StorageBaseline.CURRENT && settings.dialect() != Dialect.SQLITE) {
                if (backupForSchema != StorageBaseline.CURRENT) {
                    throw new SQLException("请先停服并验证一致性备份，再仅在升级节点启动时添加 -Dyiyundomain.backup-for-schema=" + StorageBaseline.CURRENT);
                }
                try (var lease = DriverManager.getConnection(settings.jdbcUrl(), settings.user(), settings.password());
                     var lock = lease.createStatement()) {
                    String sql = settings.dialect() == Dialect.POSTGRESQL
                            ? "SELECT pg_try_advisory_lock(1499020621, 1)"
                            : "SELECT GET_LOCK(CONCAT('yiyundomain:', LEFT(DATABASE(), 48)), 0)";
                    try (var row = lock.executeQuery(sql)) {
                        if (!row.next() || !row.getBoolean(1)) { throw new SQLException("其他节点正在执行数据库升级"); }
                    }
                    if (database.schemaVersion() != current) { throw new SQLException("升级期间数据库版本已改变，请重新检查"); }
                    database.migrate(settings, current, flyway);
                }
            } else {
                database.migrate(settings, current, flyway);
            }
            return database;
        } catch (SQLException | IOException | RuntimeException | StoreException e) {
            if (dataSource != null) {
                dataSource.close();
            }
            throw new StoreException("无法打开数据库: " + settings + "，" + e.getMessage(), e);
        }
    }

    private void migrate(DatabaseSettings settings, int current, Flyway flyway) throws SQLException, StoreException, IOException {
        boolean upgrading = current > 0 && current < StorageBaseline.CURRENT;
        if (upgrading) {
            beforeMigration(settings, current);
            verifyBusinessData("升级前");
        }
        flyway.migrate();
        if (schemaVersion() != StorageBaseline.CURRENT) { throw new SQLException("迁移未完成"); }
        if (upgrading) { verifyBusinessData("升级后"); }
    }

    private void verifyBusinessData(String phase) throws StoreException, SQLException {
        var check = new StorageDiagnostics(this).check();
        if (check.hasErrors()) {
            throw new SQLException(phase + "业务一致性检查失败，请在隔离环境检查备份：" + check);
        }
    }

    public int schemaVersion() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            return StorageBaseline.prepare(connection, dialect);
        }
    }

    private void beforeMigration(DatabaseSettings settings, int version) throws IOException, StoreException, SQLException {
        try (Connection connection = dataSource.getConnection(); var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM yiyundomain_server WHERE heartbeat >= ?")) {
            query.setLong(1, System.currentTimeMillis() - 300_000L);
            try (var rows = query.executeQuery()) {
                if (rows.next() && rows.getLong(1) > 0) { throw new SQLException("升级前请停止所有后端并等待旧节点离线"); }
            }
        }
        if (dialect == Dialect.SQLITE) {
            Path file = Path.of(settings.jdbcUrl().substring("jdbc:sqlite:".length())).toAbsolutePath();
            Path directory = file.resolveSibling("backups");
            if (Files.isSymbolicLink(directory)) { throw new IOException("升级备份目录不能是链接"); }
            Files.createDirectories(directory);
            Path target = directory.resolve("before-v" + version + "-" + UUID.randomUUID() + ".db");
            backup(target);
            System.getLogger("YiyunDomain").log(System.Logger.Level.INFO, "升级前备份已验证: {0}", target);
        }
    }

    public static int verifyBackup(Path file) throws StoreException {
        if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new StoreException("找不到备份文件", null);
        }
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro&immutable=1");
             var statement = connection.createStatement()) {
            try (var rows = statement.executeQuery("PRAGMA integrity_check")) {
                if (!rows.next() || !"ok".equals(rows.getString(1)) || rows.next()) { throw new SQLException("完整性检查失败"); }
            }
            try (var rows = statement.executeQuery("PRAGMA foreign_key_check")) {
                if (rows.next()) { throw new SQLException("存在外键错误"); }
            }
            int version = StorageBaseline.prepare(connection, Dialect.SQLITE);
            if (version == 0) { throw new SQLException("缺少领地数据表"); }
            if (version == StorageBaseline.CURRENT) {
                var diagnostics = StorageDiagnostics.check(connection, Dialect.SQLITE);
                if (diagnostics.hasErrors()) { throw new SQLException("备份业务一致性检查失败：" + diagnostics); }
            }
            return version;
        } catch (SQLException failure) {
            throw new StoreException("备份未通过校验", failure);
        }
    }

    Dialect dialect() {
        return dialect;
    }

    /// 供附属插件建自己的表（表名 `yiyundomain_<附属名>_<表名>`）。连接用完要归还，不能关闭连接池。
    public DataSource shared() {
        return dataSource;
    }

    /// 在线备份 SQLite：得到一份完整一致的副本，不影响正在进行的读写。
    ///
    /// @param target 还不存在的文件
    public void backup(Path target) throws StoreException {
        if (dialect != Dialect.SQLITE) {
            throw new StoreException("只有 SQLite 支持在线备份，其他数据库请使用它们自己的备份工具", null);
        }
        Path pending = target.resolveSibling(".backup-" + UUID.randomUUID() + ".tmp");
        try {
            try (Connection connection = dataSource.getConnection();
                 PreparedStatement statement = connection.prepareStatement("VACUUM INTO ?")) {
                statement.setString(1, pending.toAbsolutePath().toString());
                statement.execute();
            }
            verifyBackup(pending);
            Files.move(pending, target);
        } catch (SQLException | IOException | StoreException e) {
            try { Files.deleteIfExists(pending); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw new StoreException("备份数据库失败", e);
        }
    }

    /// 在一个事务里执行；抛出任何异常都会回滚。
    <T> T transaction(String what, Work<T> work) throws StoreException {
        return transaction(what, work, false);
    }

    <T> T snapshot(String what, Work<T> work) throws StoreException {
        return transaction(what, work, true);
    }

    private <T> T transaction(String what, Work<T> work, boolean snapshot) throws StoreException {
        boolean committing = false;
        try (Connection connection = dataSource.getConnection()) {
            if (snapshot && dialect != Dialect.SQLITE) {
                connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            }
            connection.setAutoCommit(false);
            try {
                T result = work.run(connection);
                committing = true;
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollback) {
                    e.addSuppressed(rollback);
                }
                throw e;
            }
        } catch (SQLException | RuntimeException e) {
            throw new StoreException(what + (committing ? "提交结果不确定" : "失败"), e, committing);
        }
    }

    @FunctionalInterface
    interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
