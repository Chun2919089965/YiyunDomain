package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.DomainGroups.Group;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class JdbcGroupStore {
    private final Database database;
    private final Dialect dialect;

    public JdbcGroupStore(Database database) {
        this.database = database;
        this.dialect = database.dialect();
    }

    public List<Group> ownedBy(UUID owner) throws StoreException {
        return database.snapshot("读取领地组合", connection -> {
            var result = new ArrayList<Group>();
            try (var statement = connection.prepareStatement("SELECT g.id, g.name, g.version, d.id AS member_id "
                    + "FROM yiyundomain_domain_group g LEFT JOIN yiyundomain_group_link l ON g.id = l.group_id "
                    + "LEFT JOIN yiyundomain_domain d ON l.domain_id = d.id AND d.owner = g.owner "
                    + "WHERE g.owner = ? ORDER BY g.name, g.id")) {
                dialect.setUuid(statement, 1, owner);
                try (var rows = statement.executeQuery()) {
                    Group current = null;
                    var members = new HashSet<DomainId>();
                    while (rows.next()) {
                        UUID id = Objects.requireNonNull(dialect.getUuid(rows, "id"));
                        if (current == null || !current.id().equals(id)) {
                            if (current != null) { result.add(linked(current, members)); }
                            current = new Group(id, owner, rows.getString("name"), rows.getLong("version"), Set.of());
                            members.clear();
                        }
                        UUID domain = dialect.getUuid(rows, "member_id");
                        if (domain != null) { members.add(new DomainId(domain)); }
                    }
                    if (current != null) { result.add(linked(current, members)); }
                }
            }
            return List.copyOf(result);
        });
    }

    private static Group linked(Group group, Set<DomainId> members) {
        return new Group(group.id(), group.owner(), group.name(), group.version(), members);
    }

    public Group save(Group group) throws StoreException {
        return database.transaction("保存领地组合", connection -> {
            if (!group.domains().isEmpty()) { verifyOwnership(connection, group); }
            boolean create = group.version() == 1;
            String sql = create ? "INSERT INTO yiyundomain_domain_group (name, version, id, owner) VALUES (?, ?, ?, ?)"
                    : "UPDATE yiyundomain_domain_group SET name = ?, version = ? WHERE id = ? AND owner = ? AND version = ?";
            try (var statement = connection.prepareStatement(sql)) {
                statement.setString(1, group.name());
                statement.setLong(2, group.version());
                dialect.setUuid(statement, 3, group.id());
                dialect.setUuid(statement, 4, group.owner());
                if (!create) { statement.setLong(5, group.version() - 1); }
                if (statement.executeUpdate() != 1) { throw new SQLException("Group changed"); }
            }
            if (!create) {
                try (var remove = connection.prepareStatement("DELETE FROM yiyundomain_group_link WHERE group_id = ?")) {
                    dialect.setUuid(remove, 1, group.id());
                    remove.executeUpdate();
                }
            }
            if (!group.domains().isEmpty()) { link(connection, group); }
            return group;
        });
    }

    private void verifyOwnership(Connection connection, Group group) throws SQLException {
        String lock = dialect == Dialect.SQLITE ? "" : " FOR UPDATE";
        String parameters = String.join(",", Collections.nCopies(group.domains().size(), "?"));
        String sql = "SELECT id FROM yiyundomain_domain WHERE owner = ? AND id IN (" + parameters + ") ORDER BY id" + lock;
        try (var check = connection.prepareStatement(sql)) {
            dialect.setUuid(check, 1, group.owner());
            int index = 2;
            for (DomainId id : group.domains()) { dialect.setUuid(check, index++, id.value()); }
            try (var rows = check.executeQuery()) {
                int owned = 0;
                while (rows.next()) { owned++; }
                if (owned != group.domains().size()) { throw new SQLException("Group contains missing or foreign domains"); }
            }
        }
    }

    private void link(Connection connection, Group group) throws SQLException {
        try (var add = connection.prepareStatement("INSERT INTO yiyundomain_group_link (group_id, domain_id) VALUES (?, ?)")) {
            for (DomainId domain : group.domains()) {
                dialect.setUuid(add, 1, group.id());
                dialect.setUuid(add, 2, domain.value());
                add.addBatch();
            }
            add.executeBatch();
        }
    }

    public boolean delete(UUID owner, UUID id, long version) throws StoreException {
        return database.transaction("删除领地组合", connection -> {
            try (var statement = connection.prepareStatement("DELETE FROM yiyundomain_domain_group WHERE id = ? AND owner = ? AND version = ?")) {
                dialect.setUuid(statement, 1, id);
                dialect.setUuid(statement, 2, owner);
                statement.setLong(3, version);
                return statement.executeUpdate() == 1;
            }
        });
    }
}
