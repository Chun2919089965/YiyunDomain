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
import org.testcontainers.mariadb.MariaDBContainer;

/// 没有 Docker 的环境自动跳过；CI 上总会执行。
@Testcontainers(disabledWithoutDocker = true)
class MariadbStoreTest extends StoreContract {

    @Container
    private static final MariaDBContainer CONTAINER = new MariaDBContainer("mariadb:11.8");
    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Override
    DatabaseSettings freshDatabase() throws Exception {
        String name = "test" + COUNTER.incrementAndGet();
        try (Connection connection = DriverManager.getConnection(CONTAINER.getJdbcUrl(), "root", CONTAINER.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
            // 模拟与其他插件共用的数据库：已有别人的表时也能正常建表。
        }
        String url = CONTAINER.getJdbcUrl().replaceFirst("/test(\\?|$)", "/" + name + "$1");
        try (Connection connection = DriverManager.getConnection(url, "root", CONTAINER.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE another_plugin (id INT)");
        }
        return new DatabaseSettings(Dialect.MARIADB, url, "root", CONTAINER.getPassword(), 2);
    }
}
