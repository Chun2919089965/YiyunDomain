package cn.chlchun.yiyundomain.core.snapshot;

import cn.chlchun.yiyundomain.api.DomainFlags;
import cn.chlchun.yiyundomain.api.DomainFlight;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.api.DomainPermissions;
import cn.chlchun.yiyundomain.api.DomainProtection;
import cn.chlchun.yiyundomain.api.DomainQuery;
import cn.chlchun.yiyundomain.api.DomainSearch;
import cn.chlchun.yiyundomain.api.DomainSpatial;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.PvpMode;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

public final class SnapshotQueries implements DomainQuery, DomainPermissions, DomainSpatial, DomainFlags {
    private final Supplier<DomainSnapshot> snapshots;
    private final Executor executor;
    private final Supplier<PvpMode> pvpMode;

    public SnapshotQueries(Supplier<DomainSnapshot> snapshots, Executor executor) {
        this(snapshots, executor, () -> PvpMode.MUTUAL);
    }

    public SnapshotQueries(Supplier<DomainSnapshot> snapshots, Executor executor, Supplier<PvpMode> pvpMode) {
        this.pvpMode = pvpMode;
        this.snapshots = snapshots;
        this.executor = executor;
    }

    @Override
    public DomainSearch search() {
        return new DomainSearch(filter -> CompletableFuture.supplyAsync(() -> find(snapshots.get(), filter), executor).minimalCompletionStage());
    }

    @Override
    public Statistics statistics(UUID owner) { return statistics(snapshots.get(), owner, Instant.now()); }

    public static Statistics statistics(DomainSnapshot snapshot, UUID owner, Instant now) {
        var active = snapshot.activeOwnedRecords(owner);
        return new Statistics(active.size(),
                active.stream().map(DomainRecord::domain).filter(Domain::isTopLevel).mapToLong(domain -> domain.shape().footprintArea()).sum(),
                active.stream().flatMap(record -> record.members().values().stream()).filter(member -> activeAt(member, now))
                        .map(Member::player).distinct().count(),
                active.stream().filter(record -> record.domain().state() == DomainState.FROZEN).count(),
                active.stream().filter(DomainRecord::offered).filter(record -> record.sale() != null
                        ? !record.sale().listing().expired(now) : !record.rental().expired(now)).count());
    }

    private static boolean activeAt(@Nullable Member member, Instant now) {
        return member != null && (member.expiresAt() == null || member.expiresAt().isAfter(now));
    }

    private static List<DomainView> find(DomainSnapshot snapshot, DomainSearch.Filter filter) {
        Stream<DomainRecord> candidates = filter.owner() != null
                ? snapshot.ownedIds(filter.owner()).stream().map(snapshot::record)
                : filter.forSale() || filter.forRent() ? snapshot.listedRecords().stream() : snapshot.records().stream();
        Comparator<Domain> order = switch (filter.order()) {
            case NAME -> Comparator.comparing(Domain::name, String.CASE_INSENSITIVE_ORDER);
            case NEWEST -> Comparator.comparing(Domain::createdAt).reversed();
            case LARGEST -> Comparator.comparingLong((Domain domain) -> domain.shape().footprintArea()).reversed();
        };
        Instant now = Instant.now();
        return candidates.filter(record -> filter.member() == null || activeAt(record.resident(filter.member()), now))
                .filter(record -> !filter.forSale() && !filter.forRent() || record.offered())
                .filter(record -> !filter.forSale() || record.sale() != null && !record.sale().listing().expired(now))
                .filter(record -> !filter.forRent() || record.rental() != null && !record.isLeased() && !record.rental().expired(now))
                .map(DomainRecord::domain)
                .filter(domain -> filter.state() == null || domain.state() == filter.state())
                .filter(domain -> filter.world() == null || domain.world().equals(filter.world()))
                .filter(domain -> filter.server() == null || domain.server().value().equals(filter.server()))
                .filter(domain -> !filter.roots() || domain.isTopLevel())
                .filter(domain -> domain.shape().footprintArea() >= filter.minArea() && !domain.createdAt().isBefore(filter.since()))
                .filter(domain -> filter.text().isEmpty() || domain.name().toLowerCase(Locale.ROOT).contains(filter.text()))
                .sorted(order.thenComparing(domain -> domain.id().value())).skip(filter.offset()).limit(filter.limit())
                .map(DomainView.class::cast).toList();
    }

    @Override
    public Optional<DomainView> at(UUID world, int east, int height, int south) {
        return Optional.ofNullable(snapshots.get().at(world, east, height, south));
    }

    @Override
    public Optional<DomainView> byId(DomainId id) { return Optional.ofNullable(snapshots.get().domain(id)); }

    @Override
    public Optional<DomainView> byName(String name) { return snapshots.get().byName(name).map(DomainView.class::cast); }

    @Override
    public List<DomainView> ownedBy(UUID player) { return List.copyOf(snapshots.get().ownedBy(player)); }

    @Override
    public List<DomainView> children(DomainId id) { return List.copyOf(snapshots.get().children(id)); }

    @Override
    public List<DomainView> descendants(DomainId id) {
        DomainSnapshot snapshot = snapshots.get();
        List<DomainView> result = new ArrayList<>(snapshot.children(id));
        for (int index = 0; index < result.size(); index++) {
            result.addAll(snapshot.children(result.get(index).id()));
        }
        return List.copyOf(result);
    }

    private static List<DomainView> chain(DomainSnapshot snapshot, @Nullable Domain start) {
        List<DomainView> result = new ArrayList<>();
        for (Domain current = start; current != null; current = current.parentId() == null ? null : snapshot.domain(current.parentId())) {
            result.add(current);
        }
        return List.copyOf(result);
    }

    @Override
    public List<DomainView> ancestors(DomainId id) {
        DomainSnapshot snapshot = snapshots.get();
        Domain domain = snapshot.domain(id);
        return domain == null || domain.parentId() == null ? List.of() : chain(snapshot, snapshot.domain(domain.parentId()));
    }

    @Override
    public List<DomainView> stackAt(UUID world, int east, int height, int south) {
        DomainSnapshot snapshot = snapshots.get();
        return chain(snapshot, snapshot.at(world, east, height, south));
    }

    @Override
    public Optional<DomainView> flatAt(UUID world, int east, int south) {
        DomainSnapshot snapshot = snapshots.get();
        Domain current = snapshot.at(world, east, 0, south);
        while (current != null && !current.isFlat()) {
            current = current.parentId() == null ? null : snapshot.domain(current.parentId());
        }
        return Optional.ofNullable(current);
    }

    @Override
    public boolean isWilderness(UUID world, int east, int height, int south) {
        return snapshots.get().at(world, east, height, south) == null;
    }

    @Override
    public List<DomainView> intersecting(UUID world, Cuboid bounds) {
        return List.copyOf(snapshots.get().intersecting(world, bounds));
    }

    @Override
    public List<DomainView> intersecting(UUID world, DomainShape shape) {
        return List.copyOf(snapshots.get().intersecting(world, shape));
    }

    @Override
    public Optional<DomainView> enclosing(UUID world, Cuboid bounds) {
        return stackAt(world, bounds.minX(), bounds.minY(), bounds.minZ()).stream()
                .filter(domain -> domain.shape().covers(bounds)).findFirst();
    }

    @Override
    public List<FlagKey> keys() { return snapshots.get().flags().keys(); }

    @Override
    public Optional<Definition> definition(FlagKey key) {
        var flags = snapshots.get().flags();
        int index = flags.id(key);
        return index < 0 ? Optional.empty() : Optional.of(new Definition(flags.spec(index), !flags.isDisabled(index),
                flags.defaultValue(index), flags.grantsOwner(index), Optional.ofNullable(flags.forced(index)), flags.leaves(key)));
    }

    private static int require(DomainSnapshot snapshot, FlagKey key, FlagKind kind) {
        int index = snapshot.flags().requireId(key);
        if (snapshot.flags().kind(index) != kind) {
            throw new IllegalArgumentException("权限类别不匹配: " + key + "，应为 " + kind);
        }
        return index;
    }

    @Override
    public ManagementDecision management(UUID player, DomainId domain, cn.chlchun.yiyundomain.api.Management operation) {
        DomainSnapshot snapshot = snapshots.get();
        var target = snapshot.domain(domain);
        if (target == null) { return new ManagementDecision(false, "missing"); }
        var result = cn.chlchun.yiyundomain.core.permission.ManagementAccess.explain(snapshot, target, player, operation);
        return new ManagementDecision(result.allowed(), result.source());
    }

    @Override
    public boolean check(UUID player, UUID world, int east, int height, int south, FlagKey flag) {
        DomainSnapshot snapshot = snapshots.get();
        return snapshot.checkPrivilege(world, east, height, south, Objects.requireNonNull(player), require(snapshot, flag, FlagKind.PRIVILEGE));
    }

    @Override
    public boolean checkEnvironment(UUID world, int east, int height, int south, FlagKey flag) {
        DomainSnapshot snapshot = snapshots.get();
        return snapshot.checkEnvironment(world, east, height, south, require(snapshot, flag, FlagKind.ENVIRONMENT));
    }

    @Override
    public Batch batch(UUID player, UUID world, FlagKey flag) {
        Objects.requireNonNull(player);
        DomainSnapshot snapshot = snapshots.get();
        int index = require(snapshot, flag, FlagKind.PRIVILEGE);
        var lookup = snapshot.new Crossing(world, 0, 0, 0);
        return (east, height, south) -> {
            lookup.locate(east, height, south);
            return lookup.privilege(player, index);
        };
    }

    @Override
    public Batch environmentBatch(UUID world, FlagKey flag) {
        DomainSnapshot snapshot = snapshots.get();
        int index = require(snapshot, flag, FlagKind.ENVIRONMENT);
        var lookup = snapshot.new Crossing(world, 0, 0, 0);
        return (east, height, south) -> {
            lookup.locate(east, height, south);
            return lookup.environment(index);
        };
    }

    @Override
    public Crossing crossing(UUID world, int east, int height, int south, FlagKey flag) {
        DomainSnapshot snapshot = snapshots.get();
        int index = require(snapshot, flag, FlagKind.ENVIRONMENT);
        var lookup = snapshot.new Crossing(world, east, height, south);
        return (targetX, targetY, targetZ) -> !lookup.select(targetX, targetY, targetZ) || lookup.environment(index);
    }

    @Override
    public PvpDecision pvp(UUID attacker, UUID victim, Point origin, Point target) {
        DomainSnapshot snapshot = snapshots.get();
        PvpMode mode = pvpMode.get();
        int flag = snapshot.flags().requireId(BuiltinFlags.COMBAT_PVP);
        if (!attacker.equals(victim)) {
            for (Point point : List.of(target, origin)) {
                PvpDenial denial = snapshot.pvpAt(point.world(), point.east(), point.height(), point.south(), attacker, victim, mode, flag);
                if (denial != PvpDenial.NONE) {
                    return new PvpDecision(mode, denial, Optional.of(point));
                }
            }
        }
        return new PvpDecision(mode, PvpDenial.NONE, Optional.empty());
    }

    public Optional<DomainProtection.Snapshot> protection(DomainId domain) {
        var snapshot = snapshots.get();
        var entry = snapshot.indexed(domain);
        if (entry == null || entry.access() == null) { return Optional.empty(); }
        var table = snapshot.flags();
        var guest = new java.util.HashMap<FlagKey, Boolean>();
        var environment = new java.util.HashMap<FlagKey, Boolean>();
        var disabled = new java.util.HashSet<FlagKey>();
        for (int index = 0; index < table.size(); index++) {
            if (table.isCategory(index)) { continue; }
            var key = table.key(index);
            if (table.isDisabled(index)) { disabled.add(key); }
            if (table.kind(index) == FlagKind.ENVIRONMENT) {
                environment.put(key, entry.access().environment(index));
            } else {
                guest.put(key, entry.access().guest(index));
            }
        }
        return Optional.of(new DomainProtection.Snapshot(domain, entry.domain().version(), guest, environment, disabled));
    }

    @Override
    public Decision decision(UUID player, UUID world, int east, int height, int south, FlagKey flag) {
        DomainSnapshot snapshot = snapshots.get();
        var result = snapshot.flags().kind(snapshot.flags().requireId(flag)) == FlagKind.ENVIRONMENT
                ? snapshot.explainEnvironment(world, east, height, south, flag)
                : snapshot.explainPrivilege(world, east, height, south, player, flag);
        return describe(result);
    }

    public static DomainFlight.Decision flight(DomainSnapshot snapshot, UUID player, UUID world, int east, int height, int south) {
        return new DomainFlight.Decision(Optional.ofNullable(snapshot.at(world, east, height, south)).map(Domain::id),
                describe(snapshot.explainPrivilege(world, east, height, south, player, BuiltinFlags.FLY)),
                describe(snapshot.explainPrivilege(world, east, height, south, player, BuiltinFlags.GRANT_FLIGHT)));
    }

    private static Decision describe(cn.chlchun.yiyundomain.core.permission.Decision result) {
        return new Decision(result.allowed(), Reason.valueOf(result.reason().name()), Optional.ofNullable(result.domain()),
                Optional.ofNullable(result.decidingFlag()), Optional.ofNullable(result.role()).map(role -> role.value()), result.landlordRestricted(), result.sources());
    }

    @Override
    public Explanation explain(UUID player, UUID world, int east, int height, int south, FlagKey flag) {
        Decision result = decision(player, world, east, height, south, flag);
        return new Explanation(result.allowed(), result.reason().name(), result.domain());
    }
}
