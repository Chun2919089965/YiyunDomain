/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/// 没有 Docker 的环境自动跳过；CI 上总会执行。
@Testcontainers(disabledWithoutDocker = true)
class PostgresqlStoreTest extends StoreContract {

    @Container
    private static final PostgreSQLContainer CONTAINER = new PostgreSQLContainer("postgres:18-alpine");
    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Override
    DatabaseSettings freshDatabase() throws Exception {
        String name = "test" + COUNTER.incrementAndGet();
        try (Connection connection = DriverManager.getConnection(CONTAINER.getJdbcUrl(), CONTAINER.getUsername(), CONTAINER.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
            // 模拟与其他插件共用的数据库：已有别人的表时也能正常建表。
        }
        String url = CONTAINER.getJdbcUrl().replaceFirst("/test(\\?|$)", "/" + name + "$1");
        try (Connection connection = DriverManager.getConnection(url, CONTAINER.getUsername(), CONTAINER.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE another_plugin (id INT)");
        }
        return new DatabaseSettings(Dialect.POSTGRESQL, url, CONTAINER.getUsername(), CONTAINER.getPassword(), 2);
    }
}
