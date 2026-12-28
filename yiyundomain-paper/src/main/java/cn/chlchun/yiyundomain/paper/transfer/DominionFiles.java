package cn.chlchun.yiyundomain.paper.transfer;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.storage.DatabaseSettings;
import cn.chlchun.yiyundomain.storage.Dialect;
import java.nio.file.Path;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

record DominionFiles(Path directory, ConfigurationNode config) {
    static DominionFiles load(Path directory) throws ConfigException {
        return new DominionFiles(directory, ImportFiles.read(directory.resolve("config.yml")));
    }

    DatabaseSettings database() throws ConfigException {
        ConfigurationNode database = config.node("database");
        String type = database.node("type").getString("sqlite").toUpperCase(Locale.ROOT);
        String name = database.node("database").getString("dominion");
        Dialect dialect = switch (type) {
            case "SQLITE" -> Dialect.SQLITE;
            case "MYSQL" -> Dialect.MYSQL;
            case "MARIADB" -> Dialect.MARIADB;
            case "PGSQL", "POSTGRESQL", "POSTGRES" -> Dialect.POSTGRESQL;
            default -> throw new ConfigException("Dominion/config.yml", "database.type", type);
        };
        return dialect == Dialect.SQLITE ? DatabaseSettings.sqlite(directory.resolve(name + ".db"))
                : DatabaseSettings.server(dialect, database.node("host").getString("localhost"),
                database.node("port").getInt(3306), name, database.node("username").getString(""),
                database.node("password").getString(""), 1);
    }

    @Nullable Integer serverId() throws ConfigException {
        ConfigurationNode server = config.node("multi-server");
        if (!server.node("enable").getBoolean()) { return null; }
        int id = server.node("server-id").getInt();
        if (id <= 0) { throw new ConfigException("Dominion/config.yml", "multi-server.server-id", String.valueOf(id)); }
        return id;
    }
}
