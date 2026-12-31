package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.storage.DatabaseSettings;
import cn.chlchun.yiyundomain.storage.Dialect;
import java.nio.file.Path;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;

public record StorageConfig(DatabaseSection database, NetworkConfig network) {
    @ConfigSerializable
    public record DatabaseSection(Dialect type, String host, int port, String name, String user, String password, int poolSize) {
        public DatabaseSettings connection(Path directory) {
            return type == Dialect.SQLITE ? DatabaseSettings.sqlite(directory.resolve("data/data.db"))
                    : DatabaseSettings.server(type, host, port, name, user, password, poolSize);
        }

        @Override public String toString() { return "DatabaseSection[type=" + type + ", poolSize=" + poolSize + "]"; }
    }

    static StorageConfig load(ConfigFiles files) throws ConfigException {
        String file = ConfigFiles.STORAGE;
        var root = files.load(file);
        credential(root.node("database"), "password");
        credential(root.node("network"), "secret");
        credential(root.node("network", "redis"), "password");
        var database = ConfigFiles.map(file, root.node("database"), DatabaseSection.class);
        Settings.between(file, "database.port", database.port(), 1, 65535);
        Settings.between(file, "database.pool-size", database.poolSize(), 1, 100);
        if (database.type() != Dialect.SQLITE) {
            Settings.require(!database.host().isBlank(), file, "database.host", "数据库地址不能为空");
            Settings.require(!database.name().isBlank(), file, "database.name", "数据库名不能为空");
            Settings.require(!database.user().isBlank(), file, "database.user", "数据库用户不能为空");
        }
        return new StorageConfig(database, NetworkConfig.load(root.node("network"), database.type()));
    }

    private static void credential(org.spongepowered.configurate.ConfigurationNode section, String key) throws ConfigException {
        var literal = section.node(key);
        var variable = section.node(key + "-env");
        Settings.require(literal.rawScalar() != null && variable.rawScalar() != null, ConfigFiles.STORAGE,
                ConfigFiles.path(literal), "凭据和环境变量名必须为文本");
        try {
            literal.raw(cn.chlchun.yiyundomain.network.Credential.resolve(literal.getString(""), variable.getString("")));
        } catch (IllegalArgumentException invalid) {
            throw new ConfigException(ConfigFiles.STORAGE, ConfigFiles.path(variable), invalid.getMessage());
        }
    }

    public void requireUnchanged(StorageConfig loaded) throws ConfigException {
        if (!equals(loaded)) {
            throw new ConfigException(ConfigFiles.STORAGE, database.equals(loaded.database) ? "network" : "database",
                    "数据库和跨服设置只能在重启后生效，本次未重载任何设置");
        }
    }
}
