/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Attachments;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainNames;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.LeasePlan;
import cn.chlchun.yiyundomain.core.model.MarketListing;
import cn.chlchun.yiyundomain.core.model.RenewalLimit;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.Quota;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import cn.chlchun.yiyundomain.core.network.CommitEncoder;
import cn.chlchun.yiyundomain.core.network.OutboxMessage;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainStore;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.service.HistoryEntry;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/// 领地数据的 JDBC 仓储，表结构由各数据库方言的 Flyway 迁移脚本维护。
///
/// 提交时把修改前后的数据展开成行，只写有变化的行。时间存为 UTC 毫秒整数，避免各数据库的时区差异。
public final class JdbcDomainStore implements DomainStore {

    private static final UUID NO_SUBJECT = new UUID(0, 0);
    private static final int ENVIRONMENT = 0;
    private static final int GUEST = 1;
    private static final int MEMBER = 3;

    private static final List<String> DOMAIN_COLUMNS = List.of("name", "name_key", "display_name", "owner",
            "owner_since", "server_id", "world_id", "next_region_id", "is_flat", "footprint_area", "parent_id",
            "depth", "state", "freeze_reasons", "archived_at", "detached_from", "tp_x", "tp_y", "tp_z", "tp_yaw",
            "tp_pitch", "appearance", "inherit_members", "inherit_rules", "version", "created_at", "updated_at", "spent_minor");

    private static final String INSERT_DOMAIN = "INSERT INTO yiyundomain_domain (" + String.join(", ", DOMAIN_COLUMNS)
            + ", id) VALUES (" + "?, ".repeat(DOMAIN_COLUMNS.size()) + "?)";
    private static final String UPDATE_DOMAIN = "UPDATE yiyundomain_domain SET " + String.join(" = ?, ", DOMAIN_COLUMNS)
            + " = ? WHERE id = ? AND version = ?";

    /// 一个事务里最多几次提交。再多也省不了多少，反而让玩家等得更久。
    private static final int MAX_GROUP = 64;
    /// 一次发给数据库多少行。
    private static final int BATCH_SIZE = 1000;

    private final Database database;
    private final Dialect dialect;

    private final CommitEncoder outbox;
    private final PaymentLedger ledger;
    private final Map<FlagKey, Integer> flagIds = new ConcurrentHashMap<>();

    public JdbcDomainStore(Database database) {
        this(database, CommitEncoder.NONE);
    }

    /// @param outbox 生成要同步给其他服务器的消息，和提交写在同一个事务里
    public JdbcDomainStore(Database database, CommitEncoder outbox) {
        this.database = database;
        this.dialect = database.dialect();
        this.outbox = outbox;
        this.ledger = new PaymentLedger(database);
    }

    // ———————————————————————— 加载 ————————————————————————

    private record RuleOwner(DomainId domain, int type, UUID subject) {
    }

    public record Initial(List<DomainRecord> domains, List<RoleBook> roles, SideEffects mail) {
    }

    public Initial initial() throws StoreException {
        return database.snapshot("启动快照", connection -> new Initial(records(connection, null),
                readRoles(connection, null), readMail(connection, null)));
    }

    @Override
    public List<DomainRecord> loadAll() throws StoreException {
        return database.snapshot("加载领地", connection -> records(connection, null));
    }

    /// 一条语句里最多几个参数，各数据库都支持。
    private static final int MAX_KEYS = 500;

    @Override
    public List<DomainRecord> load(Collection<DomainId> ids) throws StoreException {
        List<DomainId> all = List.copyOf(new LinkedHashSet<>(ids));
        return database.snapshot("加载领地", connection -> {
            List<DomainRecord> records = new ArrayList<>();
            for (int from = 0; from < all.size(); from += MAX_KEYS) {
                records.addAll(records(connection, all.subList(from, Math.min(all.size(), from + MAX_KEYS))));
            }
            return records;
        });
    }

    /// @param ids 只读取这些；为空时读取全部
    private List<DomainRecord> records(Connection connection, @Nullable List<DomainId> ids) throws SQLException {
        RowReader reader = (table, column, consumer) -> {
            String sql = "SELECT * FROM " + table + (ids == null ? "" : " WHERE " + column + " IN ("
                    + "?, ".repeat(ids.size() - 1) + "?)");
            each(connection, sql, consumer, ids == null ? new Object[0] : ids.stream().map(DomainId::value).toArray());
        };
        Map<RuleOwner, Map<FlagKey, TriState>> rules = new HashMap<>();
        Map<Integer, FlagKey> keys = new HashMap<>();
        reader.each(ruleTable("domain"), "domain_id", row -> rules
                .computeIfAbsent(new RuleOwner(domainId(row, "domain_id"), row.getInt("subject_type"), NO_SUBJECT), _ -> new HashMap<>())
                .put(flag(row, keys), TriState.of(row.getInt("value") == 1)));
        reader.each(ruleTable("member"), "domain_id", row -> rules
                .computeIfAbsent(new RuleOwner(domainId(row, "domain_id"), MEMBER, uuid(row, "player_id")), _ -> new HashMap<>())
                .put(flag(row, keys), TriState.of(row.getInt("value") == 1)));

        Map<DomainId, Map<UUID, Member>> members = new HashMap<>();
        reader.each("yiyundomain_member", "domain_id", row -> {
            DomainId domain = domainId(row, "domain_id");
            UUID player = uuid(row, "player_id");
            String role = row.getString("role_id");
            members.computeIfAbsent(domain, _ -> new HashMap<>()).put(player, new Member(domain, player,
                    role == null ? null : new RoleId(role), row.getInt("manager") != 0,
                    rules(rules, domain, MEMBER, player), Instant.ofEpochMilli(row.getLong("joined_at")),
                    instant(row, "expires_at")));
        });

        Map<DomainId, Attachments> attachments = new HashMap<>();
        reader.each("yiyundomain_attachment", "domain_id", row -> attachments.merge(
                domainId(row, "domain_id"),
                Attachments.EMPTY.put(row.getString("namespace"), row.getString("data_key"), row.getString("data_value")),
                (a, b) -> {
                    Attachments[] merged = {a};
                    b.data().forEach((namespace, values) -> values.forEach(
                            (key, value) -> merged[0] = merged[0].put(namespace, key, value)));
                    return merged[0];
                }));

        Map<DomainId, Map<FlagKey, TriState>> leaseRules = new HashMap<>();
        reader.each(ruleTable("lease"), "domain_id", row -> leaseRules
                .computeIfAbsent(domainId(row, "domain_id"), _ -> new HashMap<>())
                .put(flag(row, keys), TriState.of(row.getInt("value") == 1)));
        Map<DomainId, Set<UUID>> guests = new HashMap<>();
        reader.each("yiyundomain_lease_guest", "domain_id", row -> guests
                .computeIfAbsent(domainId(row, "domain_id"), _ -> new LinkedHashSet<>()).add(uuid(row, "player_id")));
        Map<DomainId, MarketListing> listings = new HashMap<>();
        Map<DomainId, Money> rents = new HashMap<>();
        Map<DomainId, SaleListing> sales = new HashMap<>();
        reader.each("yiyundomain_market_listing", "domain_id", row -> {
            DomainId domain = domainId(row, "domain_id");
            MarketListing listing = new MarketListing(uuid(row, "listing_id"), Instant.ofEpochMilli(row.getLong("listed_at")),
                    instant(row, "deadline"), dialect.getUuid(row, "target_id"));
            if ("SALE".equals(row.getString("listing_kind"))) {
                sales.put(domain, new SaleListing(domain, money(row, "price"), row.getInt("keep_members") != 0, listing));
            } else {
                listings.put(domain, listing);
                rents.put(domain, money(row, "price"));
            }
        });
        Map<DomainId, Lease> leases = new HashMap<>();
        reader.each("yiyundomain_lease", "domain_id", row -> {
            DomainId id = domainId(row, "domain_id");
            leases.put(id, new Lease(uuid(row, "tenant_id"), RuleSet.of(leaseRules.getOrDefault(id, Map.of())),
                    guests.getOrDefault(id, Set.of()), Instant.ofEpochMilli(row.getLong("started_at")),
                    Instant.ofEpochMilli(row.getLong("expires_at")), row.getInt("auto_renew") != 0, instant(row, "grace_until"),
                    uuid(row, "contract_id"), row.getInt("invoice_no"), new RenewalLimit(row.getObject("budget_minor") == null
                            ? null : money(row, "budget"), money(row, "reserve")), instant(row, "move_out_until")));
        });
        Map<DomainId, Rental> rentals = new HashMap<>();
        reader.each("yiyundomain_rental", "domain_id", row -> {
            DomainId domain = domainId(row, "domain_id");
            UUID preset = dialect.getUuid(row, "tenant_preset");
            if (!rents.containsKey(domain)) { throw new SQLException("出租条款缺少对应挂牌: " + domain); }
            rentals.put(domain, new Rental(domain, rents.remove(domain),
                    Duration.ofSeconds(row.getLong("period_seconds")), row.getInt("max_periods"),
                    row.getInt("auto_renew_allowed") != 0, preset == null ? null : new TemplateId(preset),
                    row.getInt("tenant_member_cap"), row.getInt("auto_relist") != 0, listings.get(domain),
                    new LeasePlan(row.getInt("minimum_periods"), row.getInt("contract_periods"), instant(row, "stop_at"),
                            row.getInt("renewable") != 0, Duration.ofSeconds(row.getLong("grace_seconds")),
                            Duration.ofSeconds(row.getLong("move_out_seconds")), row.getInt("refund_on_quit") != 0,
                            money(row, "deposit"), money(row, "compensation"), row.getInt("reclaim_allowed") != 0), leases.get(domain)));
        });

        if (!rents.isEmpty()) { throw new SQLException("出租挂牌缺少条款: " + rents.keySet().iterator().next()); }
        Map<DomainId, Upkeep> upkeep = new HashMap<>();
        reader.each("yiyundomain_upkeep", "domain_id", row -> {
            DomainId domain = domainId(row, "domain_id");
            upkeep.put(domain, new Upkeep(domain, instant(row, "next_charge_at"), money(row, "arrears"),
                    instant(row, "arrears_since"), row.getInt("exempt") != 0));
        });


        Map<DomainId, TreeMap<Integer, RegionView>> regions = new HashMap<>();
        reader.each("yiyundomain_region", "domain_id", row -> {
            var parts = regions.computeIfAbsent(domainId(row, "domain_id"), _ -> new TreeMap<>());
            var box = new Cuboid(row.getInt("min_x"), row.getInt("min_y"), row.getInt("min_z"),
                    row.getInt("max_x"), row.getInt("max_y"), row.getInt("max_z"));
            if (parts.put(row.getInt("sort_order"), new RegionView(row.getInt("region_id"), row.getString("name"), box)) != null) {
                throw new SQLException("Duplicate region order");
            }
        });
        List<DomainRecord> records = new ArrayList<>();
        reader.each("yiyundomain_domain", "id", row -> {
            DomainId id = domainId(row, "id");
            var parts = regions.get(id);
            if (parts == null) { throw new SQLException("Missing geometry: " + id); }
            DomainShape shape = new DomainShape(List.copyOf(parts.values()), row.getInt("next_region_id"), row.getInt("is_flat") != 0);
            if (row.getLong("footprint_area") != shape.footprintArea()) { throw new SQLException("Inconsistent area: " + id); }
            records.add(new DomainRecord(domain(row, id, shape, attachments.getOrDefault(id, Attachments.EMPTY), rules),
                    members.getOrDefault(id, Map.of()), rentals.get(id),
                    sales.get(id), upkeep.get(id), money(row, "spent")));
        });
        return records;
    }

    private static String ruleTable(String prefix) {
        return "yiyundomain_" + prefix + "_rule r JOIN yiyundomain_flag f ON f.id = r.flag_id";
    }

    private static FlagKey flag(ResultSet row, Map<Integer, FlagKey> keys) throws SQLException {
        int id = row.getInt("flag_id");
        FlagKey key = keys.get(id);
        if (key == null) {
            key = FlagKey.parse(row.getString("flag_key"));
            keys.put(id, key);
        }
        return key;
    }

    @Override
    public List<RoleBook> loadRoles(@Nullable Collection<UUID> owners) throws StoreException {
        return database.snapshot("加载身份", connection -> readRoles(connection, owners));
    }

    private static final com.google.gson.Gson AUTHORIZATION = new com.google.gson.Gson();

    private record Policy(Map<String, Map<Management, Boolean>> powers, Set<String> delegable) {
        static Policy of(RoleBook book) {
            return new Policy(book.authority().powers(), book.authority().delegable());
        }
    }

    private static final class Relations {
        private final List<Authority.Team> teams = new ArrayList<>();
        private final List<Authority.Estate> groups = new ArrayList<>();
        private final List<Authority.Binding> bindings = new ArrayList<>();

        Authority build(String json) {
            Policy policy = AUTHORIZATION.fromJson(json, Policy.class);
            return new Authority(policy.powers(), policy.delegable(), teams, bindings, groups);
        }
    }

    private Map<UUID, Relations> readRelations(Connection connection, String filter, Object[] owners) throws SQLException {
        record Key(UUID owner, UUID id) { }
        Map<UUID, Relations> relations = new HashMap<>();
        Map<Key, Map<UUID, Long>> members = new HashMap<>();
        Map<Key, Set<Authority.Plot>> plots = new HashMap<>();
        String ordered = filter + " ORDER BY owner, sort_order";
        each(connection, "SELECT * FROM yiyundomain_team_member" + filter, row -> members
                .computeIfAbsent(new Key(uuid(row, "owner"), uuid(row, "team_id")), _ -> new HashMap<>())
                .put(uuid(row, "player_id"), row.getLong("expires_at")), owners);
        each(connection, "SELECT * FROM yiyundomain_team" + ordered, row -> {
            UUID owner = uuid(row, "owner");
            UUID team = uuid(row, "team_id");
            relations.computeIfAbsent(owner, _ -> new Relations()).teams.add(new Authority.Team(team,
                    row.getString("name"), members.getOrDefault(new Key(owner, team), Map.of())));
        }, owners);
        each(connection, "SELECT * FROM yiyundomain_group_domain" + filter, row -> plots
                .computeIfAbsent(new Key(uuid(row, "owner"), uuid(row, "group_id")), _ -> new LinkedHashSet<>())
                .add(new Authority.Plot(domainId(row, "domain_id"), row.getLong("owner_since"))), owners);
        each(connection, "SELECT * FROM yiyundomain_domain_group" + ordered, row -> {
            UUID owner = uuid(row, "owner");
            UUID group = uuid(row, "group_id");
            relations.computeIfAbsent(owner, _ -> new Relations()).groups.add(new Authority.Estate(group,
                    row.getString("name"), row.getLong("version"), plots.getOrDefault(new Key(owner, group), Set.of())));
        }, owners);
        each(connection, "SELECT * FROM yiyundomain_authority_binding" + ordered, row -> {
            UUID domain = dialect.getUuid(row, "domain_id");
            UUID player = dialect.getUuid(row, "player_id");
            String role = row.getString("role_id");
            String flag = row.getString("flag_key");
            relations.computeIfAbsent(uuid(row, "owner"), _ -> new Relations()).bindings.add(new Authority.Binding(
                    domain == null ? null : new DomainId(domain), row.getLong("owner_since"), dialect.getUuid(row, "group_id"),
                    player == null ? row.getString("source_key") : "player:" + player, role == null ? null : new RoleId(role),
                    flag == null ? null : FlagKey.parse(flag), row.getLong("expires_at")));
        }, owners);
        return relations;
    }

    private List<RoleBook> readRoles(Connection connection, @Nullable Collection<UUID> owners) throws SQLException {
        List<UUID> all = owners == null ? List.of() : List.copyOf(new LinkedHashSet<>(owners));
        List<RoleBook> books = new ArrayList<>();
        for (int from = 0; from < (owners == null ? 1 : all.size()); from += MAX_KEYS) {
            List<UUID> part = all.subList(from, Math.min(all.size(), from + MAX_KEYS));
            String filter = owners == null ? "" : " WHERE owner IN (" + "?, ".repeat(part.size() - 1) + "?)";
            record Key(UUID owner, String role) { }
            Map<Key, Map<FlagKey, TriState>> rules = new HashMap<>();
            each(connection, "SELECT * FROM " + ruleTable("role") + filter, row -> rules
                    .computeIfAbsent(new Key(uuid(row, "owner"), row.getString("role_id")), _ -> new HashMap<>())
                    .put(FlagKey.parse(row.getString("flag_key")), TriState.of(row.getInt("value") == 1)), part.toArray());
            Map<UUID, List<MemberRole>> roles = new HashMap<>();
            each(connection, "SELECT * FROM yiyundomain_role" + filter + " ORDER BY owner, sort_order", row -> {
                UUID owner = uuid(row, "owner");
                String role = row.getString("role_id");
                roles.computeIfAbsent(owner, _ -> new ArrayList<>()).add(new MemberRole(new RoleId(role), row.getString("name"),
                        row.getString("icon"), RuleSet.of(rules.getOrDefault(new Key(owner, role), Map.of()))));
            }, part.toArray());
            var relations = readRelations(connection, filter, part.toArray());
            each(connection, "SELECT * FROM yiyundomain_role_book" + filter, row -> {
                UUID owner = uuid(row, "owner");
                String newcomer = row.getString("newcomer");
                books.add(new RoleBook(owner, row.getLong("version"), newcomer == null ? null : new RoleId(newcomer),
                        roles.getOrDefault(owner, List.of()), relations.computeIfAbsent(owner, _ -> new Relations()).build(row.getString("policy_json"))));
            }, part.toArray());
        }
        return books;
    }

    private void writeRoles(Connection connection, DomainSnapshot before, Collection<RoleBook> books, Batch batch) throws SQLException {
        for (RoleBook book : books) {
            String newcomer = book.newcomer() == null ? null : book.newcomer().value();
            RoleBook previous = before.roles(book.owner());
            Policy policy = Policy.of(book);
            boolean fresh = previous.version() == 0;
            if (fresh) {
                execute(connection, "INSERT INTO yiyundomain_role_book (owner, version, newcomer, policy_json) VALUES (?, ?, ?, ?)",
                        book.owner(), book.version(), newcomer, AUTHORIZATION.toJson(policy));
            } else {
                int changed = policy.equals(Policy.of(previous))
                        ? execute(connection, "UPDATE yiyundomain_role_book SET version = ?, newcomer = ? WHERE owner = ? AND version = ?",
                                book.version(), newcomer, book.owner(), previous.version())
                        : execute(connection, "UPDATE yiyundomain_role_book SET version = ?, newcomer = ?, policy_json = ? WHERE owner = ? AND version = ?",
                                book.version(), newcomer, AUTHORIZATION.toJson(policy), book.owner(), previous.version());
                if (changed != 1) { throw new SQLException("身份的版本冲突: " + book.owner()); }
            }
            if (fresh || !previous.roles().equals(book.roles())) {
                diff(batch, fresh ? List.of() : roleRows(previous), roleRows(book));
            }
            if (fresh || !previous.authority().equals(book.authority())) {
                diff(batch, fresh ? List.of() : authorityRows(previous), authorityRows(book));
            }
        }
    }

    private static List<Row> roleRows(RoleBook book) {
        List<Row> rows = new ArrayList<>();
        int position = 0;
        for (MemberRole role : book.roles()) {
            String id = role.id().value();
            rows.add(new Row(ChildTable.ROLE, List.of(book.owner(), id), List.of(position++, role.name(), role.icon())));
            role.rules().values().forEach((flag, value) -> rows.add(new Row(ChildTable.ROLE_RULE,
                    List.of(book.owner(), id, flag), List.of(value == TriState.ALLOW))));
        }
        return rows;
    }

    private static List<Row> authorityRows(RoleBook book) {
        UUID owner = book.owner();
        List<Row> rows = new ArrayList<>();
        int position = 0;
        for (var team : book.authority().teams()) {
            rows.add(new Row(ChildTable.TEAM, List.of(owner, team.id()), List.of(position++, team.name())));
            team.members().forEach((player, until) -> rows.add(new Row(ChildTable.TEAM_MEMBER,
                    List.of(owner, team.id(), player), List.of(until))));
        }
        position = 0;
        for (var group : book.authority().groups()) {
            rows.add(new Row(ChildTable.DOMAIN_GROUP, List.of(owner, group.id()), List.of(position++, group.name(), group.version())));
            group.plots().forEach(plot -> rows.add(new Row(ChildTable.GROUP_DOMAIN,
                    List.of(owner, group.id(), plot.id().value()), List.of(plot.since()))));
        }
        position = 0;
        for (var grant : book.authority().bindings()) {
            UUID player = grant.source().startsWith("player:") ? UUID.fromString(grant.source().substring(7)) : null;
            rows.add(new Row(ChildTable.BINDING, List.of(owner, position++), nullable(
                    optional(grant.domain() == null ? null : grant.domain().value(), Types.BINARY), grant.ownerSince(),
                    optional(grant.group(), Types.BINARY), optional(player, Types.BINARY), player == null ? grant.source() : null,
                    grant.role() == null ? null : grant.role().value(), grant.flag() == null ? null : grant.flag().asString(), grant.until())));
        }
        return rows;
    }

    /// 数据库里的版本和修改前的快照不一致的玩家。
    private Set<UUID> changedElsewhere(DomainSnapshot before, Collection<RoleBook> books) throws StoreException {
        Set<UUID> owners = new LinkedHashSet<>();
        if (!books.isEmpty()) {
            for (RoleBook stored : loadRoles(books.stream().map(RoleBook::owner).toList())) {
                if (stored.version() != before.roles(stored.owner()).version()) {
                    owners.add(stored.owner());
                }
            }
        }
        return owners;
    }

    @FunctionalInterface
    private interface RowReader {
        void each(String table, String column, RowConsumer consumer) throws SQLException;
    }

    private static Money money(ResultSet row, String column) throws SQLException {
        return Money.fromMinor(row.getLong(column + "_minor"));
    }

    @Override
    public SideEffects loadMail() throws StoreException {
        return database.snapshot("加载收件箱", connection -> readMail(connection, null));
    }

    @Override
    public SideEffects loadMail(SideEffects.Scope scope) throws StoreException {
        return database.snapshot("刷新收件箱", connection -> readMail(connection, scope));
    }

    private void selected(Connection connection, String sql, String column, @Nullable Set<UUID> ids, RowConsumer consumer) throws SQLException {
        if (ids == null) {
            each(connection, sql, consumer);
            return;
        }
        List<UUID> keys = List.copyOf(ids);
        for (int from = 0; from < keys.size(); from += MAX_KEYS) {
            var part = keys.subList(from, Math.min(keys.size(), from + MAX_KEYS));
            each(connection, sql + " WHERE " + column + " IN (" + "?, ".repeat(part.size() - 1) + "?)", consumer, part.toArray());
        }
    }

    private List<Template> readTemplates(Connection connection, String column, @Nullable Set<UUID> keys) throws SQLException {
        List<Template> result = new ArrayList<>();
        Map<UUID, Map<FlagKey, TriState>> rules = new HashMap<>();
        selected(connection, "SELECT r.template_id, f.flag_key, r.value FROM " + ruleTable("template")
                + " JOIN yiyundomain_template t ON t.id = r.template_id", "t." + column, keys, row -> rules
                .computeIfAbsent(uuid(row, "template_id"), _ -> new HashMap<>())
                .put(FlagKey.parse(row.getString("flag_key")), TriState.of(row.getInt("value") == 1)));
        selected(connection, "SELECT * FROM yiyundomain_template", column, keys, row -> result.add(new Template(
                new TemplateId(uuid(row, "id")), uuid(row, "owner"), row.getString("name"),
                RuleSet.of(rules.getOrDefault(uuid(row, "id"), Map.of())))));
        return result;
    }

    private SideEffects readMail(Connection connection, SideEffects.@Nullable Scope scope) throws SQLException {
        SideEffects.Builder mail = SideEffects.builder();
        readTemplates(connection, "owner", scope == null ? null : scope.owners()).forEach(mail::template);
        selected(connection, "SELECT * FROM yiyundomain_request", "id", scope == null ? null : scope.requests(), row -> {
            String flag = row.getString("flag_key");
            mail.request(new DomainRequest(uuid(row, "id"), DomainRequest.Kind.valueOf(row.getString("kind")),
                    domainId(row, "domain_id"), uuid(row, "requester"), dialect.getUuid(row, "target_player"),
                    flag == null ? null : FlagKey.parse(flag), row.getString("message"),
                    DomainRequest.Status.valueOf(row.getString("status")),
                    Instant.ofEpochMilli(row.getLong("created_at")), Instant.ofEpochMilli(row.getLong("expires_at")),
                    dialect.getUuid(row, "resolved_by"), instant(row, "resolved_at")));
        });
        selected(connection, "SELECT * FROM yiyundomain_inbox", "player_id", scope == null ? null : scope.players(), row -> {
            InboxEntry entry = new InboxEntry(uuid(row, "id"), uuid(row, "player_id"),
                    RecordJson.notice(row.getString("payload")), null, null,
                    Instant.ofEpochMilli(row.getLong("created_at")), row.getInt("is_read") != 0);
            UUID reference = dialect.getUuid(row, "ref_id");
            mail.send(reference == null ? entry : "request".equals(row.getString("ref_type"))
                    ? entry.forRequest(reference) : entry.forOffer(new DomainId(reference)));
        });
        selected(connection, "SELECT * FROM yiyundomain_quota", "player_id", scope == null ? null : scope.quotas(), row -> mail.quota(new Quota(uuid(row, "player_id"),
                row.getInt("domains"), row.getLong("area"))));
        return mail.build();
    }

    private void writeMail(Connection connection, SideEffects effects, Batch batch) throws SQLException {
        for (InboxEntry entry : effects.removedInbox()) {
            execute(connection, "DELETE FROM yiyundomain_inbox WHERE id = ?", entry.id());
        }
        for (InboxEntry entry : effects.inbox()) {
            // 条目的内容不会变，已经存在时只更新已读标记。
            if (execute(connection, "UPDATE yiyundomain_inbox SET is_read = ? WHERE id = ?", entry.read(),
                    entry.id()) == 0) {
                UUID reference = entry.request() != null ? entry.request()
                        : entry.offer() == null ? null : entry.offer().value();
                execute(connection, "INSERT INTO yiyundomain_inbox (id, player_id, payload, ref_type, ref_id, "
                                + "created_at, is_read) VALUES (?, ?, ?, ?, ?, ?, ?)", entry.id(), entry.player(),
                        RecordJson.notice(entry.notice()), reference == null ? null
                                : entry.request() != null ? "request" : "offer", optional(reference, Types.BINARY),
                        entry.createdAt(), entry.read());
            }
        }
        for (UUID request : effects.removedRequests()) {
            execute(connection, "DELETE FROM yiyundomain_request WHERE id = ?", request);
        }
        for (DomainRequest request : effects.requests()) {
            if (execute(connection, "UPDATE yiyundomain_request SET status = ?, resolved_by = ?, resolved_at = ? "
                            + "WHERE id = ?", request.status().name(), optional(request.resolvedBy(), Types.BINARY),
                    optional(request.resolvedAt(), Types.BIGINT), request.id()) == 0) {
                execute(connection, "INSERT INTO yiyundomain_request (id, kind, domain_id, requester, target_player, "
                                + "flag_key, message, status, created_at, expires_at, resolved_by, resolved_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", request.id(), request.kind().name(),
                        request.domain().value(), request.requester(), optional(request.target(), Types.BINARY),
                        request.flag() == null ? null : request.flag().asString(), request.message(),
                        request.status().name(), request.createdAt(), request.expiresAt(),
                        optional(request.resolvedBy(), Types.BINARY), optional(request.resolvedAt(), Types.BIGINT));
            }
        }
        for (Template template : effects.removedTemplates()) {
            execute(connection, "DELETE FROM yiyundomain_template WHERE id = ?", template.id().value());
        }
        if (!effects.templates().isEmpty()) {
            Map<UUID, Template> updated = new LinkedHashMap<>();
            effects.templates().forEach(template -> updated.put(template.id().value(), template));
            List<Template> existing = readTemplates(connection, "id", updated.keySet());
            diff(batch, templateRows(existing), templateRows(updated.values()));
        }
    }

    private static List<Row> templateRows(Collection<Template> templates) {
        List<Row> rows = new ArrayList<>();
        for (Template template : templates) {
            UUID id = template.id().value();
            rows.add(new Row(ChildTable.TEMPLATE, List.of(id), List.of(template.owner(), template.name())));
            template.rules().values().forEach((flag, value) -> rows.add(new Row(ChildTable.TEMPLATE_RULE,
                    List.of(id, flag), List.of(value == TriState.ALLOW))));
        }
        return rows;
    }

    private void writeQuotas(Connection connection, List<Quota> quotas) throws SQLException {
        if (quotas.isEmpty()) { return; }
        String upsert = "INSERT INTO yiyundomain_quota (player_id, domains, area) VALUES (?, ?, ?)" + switch (dialect) {
            case MYSQL, MARIADB -> " ON DUPLICATE KEY UPDATE domains = VALUES(domains), area = VALUES(area)";
            case POSTGRESQL, SQLITE -> " ON CONFLICT (player_id) DO UPDATE SET domains = excluded.domains, area = excluded.area";
        };
        for (Quota quota : quotas) {
            if (quota.isEmpty()) {
                execute(connection, "DELETE FROM yiyundomain_quota WHERE player_id = ?", quota.player());
            } else {
                execute(connection, upsert, quota.player(), quota.domains(), quota.area());
            }
        }
    }

    private Domain domain(ResultSet row, DomainId id, DomainShape shape, Attachments attachments,
                          Map<RuleOwner, Map<FlagKey, TriState>> rules) throws SQLException {
        UUID parent = dialect.getUuid(row, "parent_id");
        UUID detached = dialect.getUuid(row, "detached_from");
        double x = row.getDouble("tp_x");
        Position teleport = row.wasNull() ? null : new Position(x, row.getDouble("tp_y"), row.getDouble("tp_z"),
                row.getFloat("tp_yaw"), row.getFloat("tp_pitch"));
        return new Domain(id, row.getString("name"), row.getString("display_name"), uuid(row, "owner"),
                Instant.ofEpochMilli(row.getLong("owner_since")), new ServerId(row.getString("server_id")),
                uuid(row, "world_id"), shape,
                parent == null ? null : new DomainId(parent), row.getInt("depth"), state(row.getInt("state")),
                FreezeReason.fromBits(row.getInt("freeze_reasons")), instant(row, "archived_at"),
                detached == null ? null : new DomainId(detached), RecordJson.appearance(row.getString("appearance")),
                teleport, new DomainSettings(row.getInt("inherit_members") != 0, row.getInt("inherit_rules") != 0), attachments,
                rules(rules, id, ENVIRONMENT, NO_SUBJECT), rules(rules, id, GUEST, NO_SUBJECT),
                row.getLong("version"), Instant.ofEpochMilli(row.getLong("created_at")),
                Instant.ofEpochMilli(row.getLong("updated_at")));
    }

    private static RuleSet rules(Map<RuleOwner, Map<FlagKey, TriState>> rules, DomainId domain, int type, UUID subject) {
        return RuleSet.of(rules.getOrDefault(new RuleOwner(domain, type, subject), Map.of()));
    }

    /// 状态的数据库编号是固定的，不依赖枚举顺序。
    private static int state(DomainState state) {
        return switch (state) {
            case ACTIVE -> 0;
            case FROZEN -> 1;
            case ARCHIVED -> 2;
        };
    }

    private static DomainState state(int code) throws SQLException {
        return switch (code) {
            case 0 -> DomainState.ACTIVE;
            case 1 -> DomainState.FROZEN;
            case 2 -> DomainState.ARCHIVED;
            default -> throw new SQLException("未知的领地状态: " + code);
        };
    }

    // ———————————————————————— 提交 ————————————————————————

    /// 在事务里发现的版本冲突，用来触发回滚。
    private static final class VersionConflict extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final transient DomainId domain;

        VersionConflict(DomainId domain) {
            super("版本冲突: " + domain, null, false, false);
            this.domain = domain;
        }
    }

    @Override
    public void reservePayments(List<Commit> commits) throws StoreException {
        ledger.reserve(commits);
    }

    @Override
    public void paymentState(UUID operation, int line, PaymentState state) throws StoreException {
        ledger.state(operation, line, state);
    }

    @Override
    public void commit(DomainSnapshot before, Commit commit) throws StoreException, ConflictException {
        try {
            FlagDictionary flags = new FlagDictionary(flagIds, dialect);
            OutboxMessage message = database.transaction("保存领地", connection -> {
                try (var encoder = new HistoryPayload.Encoder()) {
                    return write(connection, before, commit, null, flags, encoder);
                }
            });
            flags.publish();
            if (message != null) {
                notifyCommitted(message);
            }
        } catch (StoreException e) {
            if (e.uncertain()) {
                throw e;
            }
            if (e.getCause() instanceof VersionConflict conflict) {
                throw new ConflictException(List.of(conflict.domain), null);
            }
            // 唯一约束失败时各数据库的错误码不同，直接查是谁先改了身份、占用了名称。
            Set<UUID> owners = changedElsewhere(before, commit.changes().roles().values());
            if (!owners.isEmpty()) {
                throw new ConflictException(owners);
            }
            for (DomainRecord record : commit.changes().upserts()) {
                DomainRecord previous = before.record(record.domain().id());
                if (previous == null || !DomainNames.normalize(previous.domain().name())
                        .equals(DomainNames.normalize(record.domain().name()))) {
                    DomainId holder = holder(record.domain().name());
                    if (holder != null && !holder.equals(record.domain().id())) {
                        throw new ConflictException(List.of(holder), record.domain().name());
                    }
                }
            }
            throw e;
        }
    }

    private @Nullable DomainId holder(String name) throws StoreException {
        return database.transaction("查询领地名称", connection -> {
            List<DomainId> found = new ArrayList<>();
            each(connection, "SELECT id FROM yiyundomain_domain WHERE name_key = ?", row -> found.add(domainId(row, "id")),
                    DomainNames.normalize(name));
            return found.isEmpty() ? null : found.getFirst();
        });
    }

    @Override
    public int maxGroup() {
        return dialect == Dialect.SQLITE ? MAX_GROUP : 32;
    }

    /// 冲突时不说明是哪一块领地：写入者会改为逐个提交，那时再给出准确的原因。
    @Override
    public void commitAll(List<Step> steps) throws StoreException {
        List<OutboxMessage> messages = new ArrayList<>();
        FlagDictionary flags = new FlagDictionary(flagIds, dialect);
        database.transaction("保存领地", connection -> {
            try (var encoder = new HistoryPayload.Encoder();
                 GroupStatements group = steps.size() > 1 ? new GroupStatements(connection) : null) {
                for (Step step : steps) {
                    OutboxMessage message = write(connection, step.before(), step.commit(), group, flags, encoder);
                    if (message != null) {
                        messages.add(message);
                    }
                }
            }
            return null;
        });
        flags.publish();
        messages.forEach(this::notifyCommitted);
    }

    private void notifyCommitted(OutboxMessage message) {
        try {
            outbox.committed(message);
        } catch (RuntimeException | LinkageError failure) {
            System.getLogger("YiyunDomain").log(System.Logger.Level.ERROR, "提交已完成，由发件箱补发", failure);
        }
    }

    private void guardQuota(Connection connection, DomainSnapshot before, UUID owner) throws SQLException {
        String suffix = switch (dialect) {
            case MYSQL, MARIADB -> " ON DUPLICATE KEY UPDATE revision = revision + 1";
            case SQLITE, POSTGRESQL -> " ON CONFLICT (owner) DO UPDATE SET revision = yiyundomain_owner_guard.revision + 1";
        };
        execute(connection, "INSERT INTO yiyundomain_owner_guard (owner, revision) VALUES (?, 1)" + suffix, owner);
        Set<DomainId> expected = new LinkedHashSet<>(before.ownedIds(owner));
        String lock = dialect == Dialect.SQLITE ? "" : " FOR UPDATE";
        each(connection, "SELECT id, version FROM yiyundomain_domain WHERE owner = ?" + lock, row -> {
            DomainId id = domainId(row, "id");
            if (!expected.remove(id) || Objects.requireNonNull(before.domain(id)).version() != row.getLong("version")) {
                throw new VersionConflict(id);
            }
        }, owner);
        if (!expected.isEmpty()) {
            throw new VersionConflict(expected.iterator().next());
        }
    }

    private @Nullable OutboxMessage write(Connection connection, DomainSnapshot before, Commit commit,
                                           @Nullable GroupStatements group, FlagDictionary flags,
                                           HistoryPayload.Encoder encoder) throws SQLException {
        UUID instance = outbox.instanceId();
        if (instance != null && (group == null || !instance.equals(group.verifiedInstance))) {
            String lock = dialect == Dialect.SQLITE ? "" : " FOR UPDATE";
            try (var check = connection.prepareStatement("SELECT instance_id FROM yiyundomain_server WHERE id = ? AND heartbeat <> 0" + lock)) {
                check.setString(1, Objects.requireNonNull(before.server()).value());
                try (var rows = check.executeQuery()) {
                    if (!rows.next() || !instance.equals(dialect.getUuid(rows, 1))) {
                        throw new SQLException("本服实例已失去写入资格");
                    }
                }
            }
            if (group != null) {
                group.verifiedInstance = instance;
            }
        }
        if (commit.guardedOwner() != null && before.server() != null) {
            guardQuota(connection, before, commit.guardedOwner());
        }
        ChangeSet changes = commit.changes();
        Batch batch = new Batch(flags, group, before.server(), encoder);
        boolean recorded = false;
        for (DomainId id : changes.removals()) {
            DomainRecord previous = Objects.requireNonNull(before.record(id));
            batch.removed.add(id);
            batch.deletes.add(new Object[] {id.value(), previous.domain().version()});
            writeContract(batch, commit.history(), previous, null);
            writeHistory(batch, commit, previous.domain().server(), id, previous, null, recorded);
            recorded = true;
        }
        for (DomainRecord after : changes.upserts()) {
            DomainRecord previous = before.record(after.domain().id());
            boolean auxiliary = previous != null && onlyRulesOrUpkeep(previous, after);
            boolean schedule = auxiliary && sameDebtAndExemption(previous.upkeep(), after.upkeep())
                    && previous.domain().envRules().equals(after.domain().envRules())
                    && previous.domain().guestRules().equals(after.domain().guestRules());
            if (auxiliary && changes.upserts().size() == 1) {
                batch.updateAuxiliary(previous, after);
            } else {
                writeDomain(batch, previous, after);
                writeContract(batch, commit.history(), previous, after);
                writeRows(batch, previous, after);
            }
            // 排期不算修改，不写历史，否则每个周期每块领地都会多一条没有内容的记录。
            if (!schedule || !commit.payments().isEmpty()) {
                writeHistory(batch, commit, after.domain().server(), after.domain().id(), schedule ? after : previous, after, recorded);
                recorded = true;
            }
        }
        // 传送费这类只有收支、没有修改领地的操作也要能审计。
        DomainRecord subject = before.record(commit.history().domain());
        if (!recorded && !commit.payments().isEmpty() && subject != null) {
            writeHistory(batch, commit, subject.domain().server(), subject.domain().id(), null, null, false);
        }
        writeRoles(connection, before, changes.roles().values(), batch);
        writeMail(connection, commit.effects(), batch);
        batch.write(connection);
        ledger.commit(connection, commit, group);
        writeQuotas(connection, commit.effects().quotas());
        if (!commit.removedFlags().isEmpty()) {
            if (group != null) { throw new SQLException("权限清理必须独立提交"); }
            flags.remove(connection, before, commit.removedFlags());
        }
        OutboxMessage message = outbox.encode(before, commit);
        if (message != null) {
            String suffix = switch (dialect) {
                case MYSQL, MARIADB -> " ON DUPLICATE KEY UPDATE head = head + 1";
                case SQLITE, POSTGRESQL -> " ON CONFLICT (origin) DO UPDATE SET head = yiyundomain_stream.head + 1";
            };
            execute(connection, "INSERT INTO yiyundomain_stream (origin, head) VALUES (?, 1)" + suffix, message.origin().value());
            execute(connection, "INSERT INTO yiyundomain_outbox (id, origin, payload, created_at, stream_seq) "
                            + "SELECT ?, origin, ?, ?, head FROM yiyundomain_stream WHERE origin = ?",
                    message.id(), message.payload(), message.createdAt(), message.origin().value());
        }
        return message;
    }

    static final class GroupStatements implements AutoCloseable {

        private final Connection connection;
        private final Map<String, PreparedStatement> statements = new HashMap<>();
        private @Nullable UUID verifiedInstance;

        GroupStatements(Connection connection) {
            this.connection = connection;
        }

        PreparedStatement get(String sql) throws SQLException {
            PreparedStatement statement = statements.get(sql);
            if (statement == null) {
                statement = connection.prepareStatement(sql);
                statements.put(sql, statement);
            }
            return statement;
        }

        @Override
        public void close() throws SQLException {
            SQLException failure = null;
            for (PreparedStatement statement : statements.values()) {
                try {
                    statement.close();
                } catch (SQLException error) {
                    if (failure == null) {
                        failure = error;
                    } else {
                        failure.addSuppressed(error);
                    }
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
    }

    /// 一次提交要执行的语句，按 SQL 归类后成批发送：导入上万块领地时，逐条发送的时间几乎都花在网络往返上。
    ///
    /// 顺序：删除领地 → 更新领地 → 新建领地 → 删除从属行 → 写入从属行和历史。先更新再新建，新领地才能用上刚刚让出来的名称。
    private final class Batch {

        private final @Nullable GroupStatements group;
        private String updateSql = UPDATE_DOMAIN;
        private final List<DomainId> removed = new ArrayList<>();
        private final List<@Nullable Object[]> deletes = new ArrayList<>();
        private final List<DomainId> updated = new ArrayList<>();
        private final List<@Nullable Object[]> updates = new ArrayList<>();
        private final List<@Nullable Object[]> creates = new ArrayList<>();
        private final Map<String, List<@Nullable Object[]>> rowDeletes = new LinkedHashMap<>();
        private final Map<String, List<@Nullable Object[]>> rowInserts = new LinkedHashMap<>();
        private final Map<ChildTable, List<@Nullable Object[]>> children = new java.util.EnumMap<>(ChildTable.class);

        private final FlagDictionary flags;
        private final HistoryPayload.Encoder encoder;

        private final @Nullable ServerId execution;

        Batch(FlagDictionary flags, @Nullable GroupStatements group, @Nullable ServerId execution, HistoryPayload.Encoder encoder) {
            this.encoder = encoder;
            this.execution = execution;
            this.flags = flags;
            this.group = group;
        }

        void updateAuxiliary(DomainRecord previous, DomainRecord after) {
            Domain domain = after.domain();
            UUID id = domain.id().value();
            updateSql = "UPDATE yiyundomain_domain SET version = ?, updated_at = ? WHERE id = ? AND version = ?";
            updated.add(domain.id());
            updates.add(new Object[] {domain.version(), domain.updatedAt(), id, previous.domain().version()});
            updateRules(id, ENVIRONMENT, previous.domain().envRules(), domain.envRules());
            updateRules(id, GUEST, previous.domain().guestRules(), domain.guestRules());
            if (!Objects.equals(previous.upkeep(), after.upkeep())) {
                if (after.upkeep() == null) {
                    delete(ChildTable.UPKEEP.delete, id);
                } else if (previous.upkeep() == null) {
                    insert(upkeepRow(after.upkeep()));
                } else {
                    update(upkeepRow(after.upkeep()));
                }
            }
        }

        private void updateRules(UUID domain, int type, RuleSet previous, RuleSet current) {
            if (previous == current) {
                return;
            }
            previous.values().forEach((key, value) -> {
                if (!current.values().containsKey(key)) {
                    delete(ChildTable.RULE.delete, domain, type, key);
                }
            });
            current.values().forEach((key, value) -> {
                if (!previous.values().containsKey(key)) {
                    insert(ChildTable.RULE.insert, domain, type, key, value == TriState.ALLOW);
                } else if (previous.get(key) != value) {
                    insert(ChildTable.RULE.update, value == TriState.ALLOW, domain, type, key);
                }
            });
        }

        void update(Row row) {
            List<Object> parameters = new ArrayList<>(row.values());
            parameters.addAll(row.key());
            insert(row.table().update, parameters.toArray());
        }

        void insert(Row row) {
            int keys = row.key().size();
            Object[] arguments = row.key().toArray(new Object[keys + row.values().size()]);
            for (int position = 0; position < row.values().size(); position++) {
                arguments[keys + position] = row.values().get(position);
            }
            children.computeIfAbsent(row.table(), _ -> new ArrayList<>()).add(arguments);
        }

        void delete(String sql, @Nullable Object... arguments) {
            rowDeletes.computeIfAbsent(sql, _ -> new ArrayList<>()).add(arguments);
        }

        void insert(String sql, @Nullable Object... arguments) {
            rowInserts.computeIfAbsent(sql, _ -> new ArrayList<>()).add(arguments);
        }

        void write(Connection connection) throws SQLException {
            matched(connection, "DELETE FROM yiyundomain_domain WHERE id = ? AND version = ?", deletes, removed);
            matched(connection, updateSql, updates, updated);
            send(connection, INSERT_DOMAIN, creates);
            for (Map.Entry<String, List<@Nullable Object[]>> entry : rowDeletes.entrySet()) {
                send(connection, entry.getKey(), entry.getValue());
            }
            for (Map.Entry<String, List<@Nullable Object[]>> entry : rowInserts.entrySet()) {
                send(connection, entry.getKey(), entry.getValue());
            }
            for (var entry : children.entrySet()) {
                send(connection, entry.getKey().insert, entry.getValue());
            }
        }

        /// 每条都必须正好影响一行，否则数据库里的版本和内存不一致。
        private void matched(Connection connection, String sql, List<@Nullable Object[]> rows, List<DomainId> ids) throws SQLException {
            int[] counts = send(connection, sql, rows);
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] != 1) {
                    throw new VersionConflict(ids.get(i));
                }
            }
        }

        private int[] send(Connection connection, String sql, List<@Nullable Object[]> rows) throws SQLException {
            for (Object[] row : rows) {
                for (int position = 0; position < row.length; position++) {
                    if (row[position] instanceof FlagKey key) {
                        row[position] = flags.id(connection, key);
                    }
                }
            }
            int[] counts = new int[rows.size()];
            if (rows.size() == 1) {
                if (group == null) {
                    counts[0] = execute(connection, sql, rows.getFirst());
                } else {
                    PreparedStatement statement = group.get(sql);
                    bind(statement, rows.getFirst());
                    counts[0] = statement.executeUpdate();
                }
                return counts;
            }
            if (rows.isEmpty()) {
                return counts;
            }
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (int from = 0; from < rows.size(); from += BATCH_SIZE) {
                    List<@Nullable Object[]> part = rows.subList(from, Math.min(rows.size(), from + BATCH_SIZE));
                    for (@Nullable Object[] row : part) {
                        bind(statement, row);
                        statement.addBatch();
                    }
                    int[] sent = statement.executeBatch();
                    System.arraycopy(sent, 0, counts, from, sent.length);
                }
            }
            return counts;
        }
    }

    private static boolean sameDebtAndExemption(@Nullable Upkeep before, @Nullable Upkeep after) {
        Money oldDebt = before == null ? Money.ZERO : before.arrears();
        Money newDebt = after == null ? Money.ZERO : after.arrears();
        return oldDebt.equals(newDebt) && (before != null && before.exempt()) == (after != null && after.exempt());
    }

    private static boolean onlyRulesOrUpkeep(DomainRecord before, DomainRecord after) {
        Domain old = before.domain();
        Domain same = after.domain();
        // 逐项比较，不能把新的内容和旧的领地拼成一条记录：例如挂牌出租会同时改成独立子领地，拼起来不合法。
        return after.members().equals(before.members())
                && Objects.equals(after.rental(), before.rental()) && Objects.equals(after.sale(), before.sale())
                && after.spent().equals(before.spent())
                && old.withRules(same.envRules(), same.guestRules(), same.updatedAt()).equals(same);
    }

    private static void writeDomain(Batch batch, @Nullable DomainRecord previous, DomainRecord record) {
        Domain d = record.domain();
        Position tp = d.teleport();
        List<@Nullable Object> values = new ArrayList<>();
        values.add(d.name());
        values.add(DomainNames.normalize(d.name()));
        values.add(d.displayName());
        values.add(d.owner());
        values.add(d.ownerSince());
        values.add(d.server().value());
        values.add(d.world());
        values.add(d.shape().nextId());
        values.add(d.isFlat());
        values.add(d.shape().footprintArea());
        values.add(optional(d.parentId() == null ? null : d.parentId().value(), Types.BINARY));
        values.add(d.depth());
        values.add(state(d.state()));
        values.add(FreezeReason.toBits(d.freezeReasons()));
        values.add(optional(d.archivedAt(), Types.BIGINT));
        values.add(optional(d.detachedFrom() == null ? null : d.detachedFrom().value(), Types.BINARY));
        values.add(optional(tp == null ? null : tp.x(), Types.DOUBLE));
        values.add(optional(tp == null ? null : tp.y(), Types.DOUBLE));
        values.add(optional(tp == null ? null : tp.z(), Types.DOUBLE));
        values.add(optional(tp == null ? null : tp.yaw(), Types.REAL));
        values.add(optional(tp == null ? null : tp.pitch(), Types.REAL));
        values.add(RecordJson.appearance(d.appearance()));
        values.add(d.settings().inheritMembers());
        values.add(d.settings().inheritRules());
        values.add(d.version());
        values.add(d.createdAt());
        values.add(d.updatedAt());
        values.add(record.spent().minorUnits());
        values.add(d.id().value());
        if (previous == null) {
            batch.creates.add(values.toArray());
        } else {
            values.add(previous.domain().version());
            batch.updated.add(d.id());
            batch.updates.add(values.toArray());
        }
    }

    private enum ChildTable {
        REGION("region", List.of("domain_id", "region_id"), "name", "sort_order", "min_x", "min_y", "min_z", "max_x", "max_y", "max_z"),
        RULE("domain_rule", List.of("domain_id", "subject_type", "flag_id"), "value"),
        MEMBER("member", List.of("domain_id", "player_id"), "role_id", "manager", "joined_at", "expires_at"),
        MEMBER_RULE("member_rule", List.of("domain_id", "player_id", "flag_id"), "value"),
        ATTACHMENT("attachment", List.of("domain_id", "namespace", "data_key"), "data_value"),
        LISTING("market_listing", List.of("domain_id"), "listing_id", "listed_at", "deadline", "target_id", "listing_kind", "price_minor", "keep_members"),
        RENTAL("rental", List.of("domain_id"), "period_seconds", "max_periods", "auto_renew_allowed", "tenant_preset",
                "tenant_member_cap", "auto_relist", "minimum_periods", "contract_periods", "stop_at", "renewable", "grace_seconds",
                "move_out_seconds", "refund_on_quit", "deposit_minor", "compensation_minor", "reclaim_allowed"),
        LEASE("lease", List.of("domain_id"), "tenant_id", "started_at", "expires_at", "auto_renew", "grace_until",
                "contract_id", "invoice_no", "budget_minor", "reserve_minor", "move_out_until"),
        LEASE_RULE("lease_rule", List.of("domain_id", "flag_id"), "value"),
        LEASE_GUEST("lease_guest", List.of("domain_id", "player_id")),
        UPKEEP("upkeep", List.of("domain_id"), "next_charge_at", "arrears_minor", "arrears_since", "exempt"),
        TEAM("team", List.of("owner", "team_id"), "sort_order", "name"),
        TEAM_MEMBER("team_member", List.of("owner", "team_id", "player_id"), "expires_at"),
        DOMAIN_GROUP("domain_group", List.of("owner", "group_id"), "sort_order", "name", "version"),
        GROUP_DOMAIN("group_domain", List.of("owner", "group_id", "domain_id"), "owner_since"),
        BINDING("authority_binding", List.of("owner", "sort_order"), "domain_id", "owner_since", "group_id", "player_id", "source_key", "role_id", "flag_key", "expires_at"),
        ROLE("role", List.of("owner", "role_id"), "sort_order", "name", "icon"),
        ROLE_RULE("role_rule", List.of("owner", "role_id", "flag_id"), "value"),
        TEMPLATE("template", List.of("id"), "owner", "name"),
        TEMPLATE_RULE("template_rule", List.of("template_id", "flag_id"), "value");

        private final String update;
        private final String delete;
        private final String insert;

        ChildTable(String name, List<String> keys, String... values) {
            String table = "yiyundomain_" + name;
            String where = " WHERE " + String.join(" = ? AND ", keys) + " = ?";
            delete = "DELETE FROM " + table + where;
            update = "UPDATE " + table + " SET " + String.join(" = ?, ", values) + " = ?" + where;
            List<String> columns = new ArrayList<>(keys);
            columns.addAll(List.of(values));
            insert = "INSERT INTO " + table + " (" + String.join(", ", columns)
                    + ") VALUES (" + "?, ".repeat(columns.size() - 1) + "?)";
        }
    }

    /// 从属表中的一行：`key` 是主键列，`values` 是其余列。
    private record Row(ChildTable table, List<Object> key, List<@Nullable Object> values) {
        Object identity() {
            return List.of(table, key);
        }
    }

    private static void writeContract(Batch batch, HistoryEntry entry, @Nullable DomainRecord before, @Nullable DomainRecord after) {
        Lease previous = before == null || before.rental() == null ? null : before.rental().lease();
        Rental rental = after == null ? null : after.rental();
        Lease lease = rental == null ? null : rental.lease();
        boolean same = previous != null && lease != null && previous.contractId().equals(lease.contractId());
        if (previous != null && !same) {
            batch.insert("UPDATE yiyundomain_lease_contract SET ended_at = ?, end_reason = ?, release_operation = ? WHERE id = ? AND ended_at IS NULL",
                    entry.at(), entry.action(), optional(before.rental().plan().deposit().isZero() ? null : entry.operationId(), Types.BINARY), previous.contractId());
        }
        if (after == null || rental == null || lease == null) {
            return;
        }
        Domain domain = after.domain();
        if (!same) {
            LeasePlan plan = rental.plan();
            batch.insert("INSERT INTO yiyundomain_lease_contract (id, listing_id, domain_id, domain_name, landlord_id, tenant_id, "
                            + "started_at, price_minor, period_seconds, max_periods, ends_by, renewable, auto_renew_allowed, member_cap, "
                            + "grace_seconds, move_out_seconds, refund_on_quit, deposit_minor, compensation_minor, reclaim_allowed, deposit_operation) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    lease.contractId(), rental.listing().id(), domain.id().value(), domain.name(), domain.owner(), lease.tenant(),
                    lease.startedAt(), rental.price().minorUnits(), rental.period().toSeconds(), rental.maxPeriods(),
                    optional(plan.endsAt(lease.startedAt(), rental.period()), Types.BIGINT), plan.renewable(), rental.autoRenewAllowed(),
                    rental.tenantMemberCap(), plan.grace().toSeconds(), plan.moveOut().toSeconds(), plan.refundOnQuit(),
                    plan.deposit().minorUnits(), plan.compensation().minorUnits(), plan.reclaimAllowed(),
                    optional(plan.deposit().isZero() ? null : entry.operationId(), Types.BINARY));
        }
        if (!same || previous.invoiceNumber() != lease.invoiceNumber()) {
            Instant from = same ? previous.expiresAt() : lease.startedAt();
            if (same && !from.plus(rental.period()).isAfter(entry.at())) {
                from = entry.at();
            }
            long periods = Duration.between(from, lease.expiresAt()).dividedBy(rental.period());
            batch.insert("INSERT INTO yiyundomain_lease_invoice (contract_id, invoice_no, operation_id, payee_id, created_at, "
                            + "period_start, period_end, amount_minor) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    lease.contractId(), lease.invoiceNumber(), entry.operationId(), domain.owner(), entry.at(), from,
                    lease.expiresAt(), rental.price().times(periods).minorUnits());
        }
    }

    private static void writeRows(Batch batch, @Nullable DomainRecord previous, DomainRecord after) {
        if (previous == null) {
            rows(after).forEach(batch::insert);
            return;
        }
        diff(batch, rows(previous), rows(after));
    }

    private static void diff(Batch batch, List<Row> before, List<Row> after) {
        Map<Object, Row> old = indexedRows(before);
        Map<Object, Row> current = indexedRows(after);
        old.forEach((identity, row) -> {
            if (!current.containsKey(identity)) {
                batch.delete(row.table().delete, row.key().toArray());
            }
        });
        current.forEach((identity, row) -> {
            Row prior = old.get(identity);
            if (prior == null) {
                batch.insert(row);
            } else if (!row.equals(prior)) {
                batch.update(row);
            }
        });
    }

    private static Row upkeepRow(Upkeep upkeep) {
        return new Row(ChildTable.UPKEEP, List.of(upkeep.domain().value()),
                nullable(optional(upkeep.nextChargeAt(), Types.BIGINT), upkeep.arrears().minorUnits(),
                        optional(upkeep.arrearsSince(), Types.BIGINT), upkeep.exempt()));
    }

    private static List<Row> rows(DomainRecord record) {
        List<Row> rows = new ArrayList<>();
        Domain d = record.domain();
        UUID id = d.id().value();
        int order = 0;
        for (RegionView part : d.shape().regions()) {
            Cuboid box = part.bounds();
            rows.add(new Row(ChildTable.REGION, List.of(id, part.id()), List.of(part.name(), order++, box.minX(),
                    box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())));
        }
        addRules(rows, id, ENVIRONMENT, NO_SUBJECT, d.envRules());
        addRules(rows, id, GUEST, NO_SUBJECT, d.guestRules());
        for (Member member : record.members().values()) {
            rows.add(new Row(ChildTable.MEMBER, List.of(id, member.player()),
                    nullable(member.role() == null ? null : member.role().value(),
                            member.manager(), member.joinedAt(), optional(member.expiresAt(), Types.BIGINT))));
            addRules(rows, id, MEMBER, member.player(), member.overrides());
        }
        d.attachments().data().forEach((namespace, values) -> values.forEach((key, value) ->
                rows.add(new Row(ChildTable.ATTACHMENT, List.of(id, namespace, key), nullable(value)))));
        Rental rental = record.rental();
        SaleListing sale = record.sale();
        if (rental != null || sale != null) {
            MarketListing listing = rental != null ? rental.listing() : sale.listing();
            rows.add(new Row(ChildTable.LISTING, List.of(id), nullable(listing.id(), listing.listedAt(),
                    optional(listing.deadline(), Types.BIGINT), optional(listing.target(), Types.BINARY),
                    rental != null ? "RENT" : "SALE", (rental != null ? rental.price() : sale.price()).minorUnits(),
                    sale == null ? new Null(Types.SMALLINT) : sale.keepMembers())));
        }
        if (rental != null) {
            LeasePlan plan = rental.plan();
            Lease lease = rental.lease();
            rows.add(new Row(ChildTable.RENTAL, List.of(id),
                    nullable(rental.period().toSeconds(), rental.maxPeriods(),
                            rental.autoRenewAllowed(),
                            optional(rental.tenantPreset() == null ? null : rental.tenantPreset().value(), Types.BINARY),
                            rental.tenantMemberCap(), rental.autoRelist(), plan.minimum(), plan.maxContractPeriods(),
                            optional(plan.stopAt(), Types.BIGINT), plan.renewable(), plan.grace().toSeconds(), plan.moveOut().toSeconds(),
                            plan.refundOnQuit(), plan.deposit().minorUnits(), plan.compensation().minorUnits(), plan.reclaimAllowed())));
            if (lease != null) {
                rows.add(new Row(ChildTable.LEASE, List.of(id), nullable(lease.tenant(), lease.startedAt(),
                        lease.expiresAt(), lease.autoRenew(), optional(lease.graceUntil(), Types.BIGINT),
                        lease.contractId(), lease.invoiceNumber(), optional(lease.limit().remaining() == null ? null
                                : lease.limit().remaining().minorUnits(), Types.BIGINT), lease.limit().reserve().minorUnits(),
                        optional(lease.moveOutUntil(), Types.BIGINT))));
                lease.guests().forEach(player -> rows.add(new Row(ChildTable.LEASE_GUEST, List.of(id, player), List.of())));
                lease.rules().values().forEach((flag, value) -> rows.add(new Row(ChildTable.LEASE_RULE, List.of(id, flag),
                        nullable(value == TriState.ALLOW))));
            }
        }
        Upkeep upkeep = record.upkeep();
        if (upkeep != null) {
            rows.add(upkeepRow(upkeep));
        }
        return rows;
    }

    private static Map<Object, Row> indexedRows(List<Row> rows) {
        Map<Object, Row> byIdentity = new LinkedHashMap<>();
        rows.forEach(row -> byIdentity.put(row.identity(), row));
        return byIdentity;
    }

    private static void addRules(List<Row> rows, UUID domain, int type, UUID subject, RuleSet rules) {
        rules.values().forEach((flag, value) -> rows.add(new Row(type == MEMBER ? ChildTable.MEMBER_RULE : ChildTable.RULE,
                List.of(domain, type == MEMBER ? subject : type, flag),
                nullable(value == TriState.ALLOW))));
    }

    /// @param recorded 这次提交已经写过别的记录
    private void writeHistory(Batch batch, Commit commit, ServerId server, DomainId id,
                              @Nullable DomainRecord before, @Nullable DomainRecord after, boolean recorded) {
        HistoryEntry entry = commit.history();
        DomainRecord subject = after == null ? before : after;
        ServerId origin = entry.actor().origin();
        if (!recorded) {
            batch.insert("INSERT INTO yiyundomain_operation (id, actor_id, actor_name, action, plugin_name, origin_server, "
                            + "execution_server, mode, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    entry.operationId(), optional(entry.actor().player(), Types.BINARY), entry.actor().name(), entry.action(),
                    entry.actor().plugin(), (origin == null ? server : origin).value(), (batch.execution == null ? server : batch.execution).value(),
                    entry.actor().mode().name().toLowerCase(Locale.ROOT), entry.at());
        }
        HistoryJson.Change change = HistoryJson.difference(before, after);
        HistoryPayload payload = change.encode(batch.encoder);
        int topics = 0;
        for (HistoryStore.Topic topic : change.topics()) {
            topics |= topic.bit;
        }
        batch.insert("INSERT INTO yiyundomain_history (id, operation_id, domain_id, version, created_at, topics, reversible, "
                        + "codec, payload_version, payload) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UuidV7.next(), entry.operationId(), id.value(), subject == null ? 0 : subject.domain().version(), entry.at(),
                topics, change.isReversible(), payload.codec(), HistoryPayload.VERSION, payload.bytes());
    }

    // ———————————————————————— JDBC 小工具 ————————————————————————

    /// 可能为空的非文本值：带上类型，驱动才知道绑定哪种 NULL。
    private record Null(int type) {
    }

    private static Object optional(@Nullable Object value, int type) {
        return value == null ? new Null(type) : value;
    }

    private static List<@Nullable Object> nullable(@Nullable Object... values) {
        List<@Nullable Object> list = new ArrayList<>(values.length);
        for (Object value : values) {
            list.add(value);
        }
        return list;
    }

    private int execute(Connection connection, String sql, @Nullable Object... arguments) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, arguments);
            return statement.executeUpdate();
        }
    }

    private void bind(PreparedStatement statement, @Nullable Object[] arguments) throws SQLException {
        for (int i = 0; i < arguments.length; i++) {
            int index = i + 1;
            switch (arguments[i]) {
                case null -> statement.setNull(index, Types.VARCHAR);
                case Null(int type) when type == Types.BINARY -> dialect.setUuid(statement, index, null);
                case Null(int type) -> statement.setNull(index, type);
                case UUID uuid -> dialect.setUuid(statement, index, uuid);
                case Instant instant -> statement.setLong(index, instant.toEpochMilli());
                case Boolean flag -> statement.setInt(index, flag ? 1 : 0);
                case Integer number -> statement.setInt(index, number);
                case Long number -> statement.setLong(index, number);
                case Double number -> statement.setDouble(index, number);
                case Float number -> statement.setFloat(index, number);
                case byte[] bytes -> statement.setBytes(index, bytes);
                case String text -> statement.setString(index, text);
                case Object other -> throw new IllegalArgumentException("不支持的参数类型: " + other.getClass());
            }
        }
    }

    private interface RowConsumer {
        void accept(ResultSet row) throws SQLException;
    }

    private void each(Connection connection, String sql, RowConsumer consumer, Object... arguments) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, arguments);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    consumer.accept(rows);
                }
            }
        }
    }

    private DomainId domainId(ResultSet row, String column) throws SQLException {
        return new DomainId(uuid(row, column));
    }

    private UUID uuid(ResultSet row, String column) throws SQLException {
        return Objects.requireNonNull(dialect.getUuid(row, column), column);
    }

    private static @Nullable Instant instant(ResultSet row, String column) throws SQLException {
        long value = row.getLong(column);
        return row.wasNull() ? null : Instant.ofEpochMilli(value);
    }
}
