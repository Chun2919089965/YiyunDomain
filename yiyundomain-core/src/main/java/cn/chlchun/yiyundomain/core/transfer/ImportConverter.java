package cn.chlchun.yiyundomain.core.transfer;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.model.Attachments;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.NamePolicy;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.ForeignDomain;
import cn.chlchun.yiyundomain.core.transfer.ImportReport.Kind;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

final class ImportConverter {
    static final String NAMESPACE = "yiyundomain";
    static final String BATCH = "import-batch";
    static final String SOURCE = "import-source";

    private final DomainService service;
    private final String batch;
    private final ImportReport.Builder report;
    private final List<ForeignDomain> roots = new ArrayList<>();
    private final Map<String, List<ForeignDomain>> children = new HashMap<>();

    ImportConverter(ForeignData data, DomainService service, String batch, ImportReport.Builder report) {
        this.service = service;
        this.batch = batch;
        this.report = report;
        Set<String> unique = new HashSet<>();
        Set<String> duplicates = new HashSet<>();
        for (ForeignDomain domain : data.domains()) {
            if (!unique.add(domain.source())) { duplicates.add(domain.source()); }
        }
        for (ForeignDomain domain : data.domains()) {
            if (duplicates.contains(domain.source())) {
                report.issue(Kind.BROKEN, domain.name(), domain.source());
            } else if (domain.parent() == null) {
                roots.add(domain);
            } else {
                children.computeIfAbsent(domain.parent(), _ -> new ArrayList<>()).add(domain);
            }
        }
        List<ForeignDomain> reachable = new ArrayList<>(roots);
        for (int index = 0; index < reachable.size(); index++) {
            ForeignDomain domain = reachable.get(index);
            unique.remove(domain.source());
            reachable.addAll(children.getOrDefault(domain.source(), List.of()));
        }
        for (ForeignDomain domain : data.domains()) {
            if (unique.contains(domain.source()) && !duplicates.contains(domain.source())) {
                report.issue(Kind.PARENT, domain.name(), String.valueOf(domain.parent()));
            }
        }
    }

    List<ForeignDomain> roots() { return roots; }

    void convert(List<ForeignDomain> part, DomainSnapshot snapshot, Instant now, ChangeSet.Builder changes) {
        Map<String, Domain> existing = new HashMap<>();
        snapshot.forEachRecord(record -> {
            Domain domain = record.domain();
            if (snapshot.isLocal(domain)) {
                domain.attachments().get(NAMESPACE, SOURCE).ifPresent(key -> existing.put(key, domain));
            }
        });
        DomainSnapshot working = snapshot;
        for (ForeignDomain root : part) {
            List<ForeignDomain> tree = new ArrayList<>(List.of(root));
            Map<String, Domain> parents = new HashMap<>();
            for (int index = 0; index < tree.size(); index++) {
                ForeignDomain source = tree.get(index);
                tree.addAll(children.getOrDefault(source.source(), List.of()));
                Domain parent = parents.get(source.parent());
                if (source.parent() != null && parent == null) {
                    report.issue(Kind.PARENT, source.name(), source.parent());
                    continue;
                }
                if (source.world() == null) {
                    report.issue(Kind.WORLD, source.name(), source.sourceWorld());
                    continue;
                }
                String key = source.source().startsWith("dominion:")
                        ? source.source() + ":" + source.sourceWorld() : source.source();
                Domain previous = existing.getOrDefault(key, existing.get(source.source()));
                if (previous != null) {
                    if (!previous.world().equals(source.world().id())) {
                        report.issue(Kind.REMAPPED, source.name(), previous.world().toString());
                        continue;
                    }
                    report.existing();
                    if (previous.version() == 1 && previous.owner().equals(source.owner())
                            && previous.shape().equals(source.shape()) && previous.state().isInWorld()
                            && Objects.equals(previous.parentId(), parent == null ? null : parent.id())) {
                        parents.put(source.source(), previous);
                    }
                    continue;
                }
                try {
                    Domain domain = create(source, key, parent, working, now);
                    if (domain == null) { continue; }
                    DomainRecord record = DomainRecord.of(domain);
                    working = working.apply(ChangeSet.upsert(record));
                    changes.upsert(record);
                    parents.put(source.source(), domain);
                    report.imported(domain);
                } catch (IllegalArgumentException | ArithmeticException failure) {
                    report.issue(Kind.BROKEN, source.name(), String.valueOf(failure.getMessage()));
                }
            }
        }
    }

    private @Nullable Domain create(ForeignDomain source, String key, @Nullable Domain parent,
                                    DomainSnapshot snapshot, Instant now) {
        var world = Objects.requireNonNull(source.world());
        var shape = source.shape();
        DomainRules rules = service.rules();
        if (source.owner().equals(new UUID(0, 0))) {
            report.issue(Kind.OWNER, source.name(), source.source());
            return null;
        }
        if (!rules.safe(shape, parent == null ? 0 : parent.depth() + 1)
                || shape.envelope().minY() < world.height().minY() || shape.envelope().maxY() > world.height().maxY()
                || shape.envelope().minX() < -30_000_000 || shape.envelope().maxX() >= 30_000_000
                || shape.envelope().minZ() < -30_000_000 || shape.envelope().maxZ() >= 30_000_000) {
            report.issue(Kind.LIMIT, source.name(), shape.envelope().toString());
            return null;
        }
        var policy = rules.regionPolicy();
        int count = shape.regions().size();
        int limit = parent == null ? policy.perDomain() : policy.perChild();
        if (count > limit) {
            report.issue(Kind.REGIONS, source.name(), (parent == null ? "max-regions=" : "max-child-regions=") + limit);
            return null;
        }
        if (!policy.allows(shape)) {
            report.issue(Kind.REGIONS, source.name(), "connectivity=" + policy.connectivity());
            return null;
        }
        if (DomainRules.regionCount(snapshot, source.owner()) + count > policy.perOwner()) {
            report.issue(Kind.REGIONS, source.name(), "max-owner-regions=" + policy.perOwner());
            return null;
        }
        if (parent != null && (!parent.world().equals(world.id()) || !parent.shape().strictlyCovers(shape))) {
            report.issue(Kind.PARENT, source.name(), parent.name());
            return null;
        }
        Set<DomainId> ancestors = new HashSet<>();
        for (Domain level = parent; level != null;
             level = level.parentId() == null ? null : snapshot.domain(level.parentId())) {
            ancestors.add(level.id());
        }
        for (Domain other : snapshot.intersecting(world.id(), shape)) {
            if (!ancestors.contains(other.id())) {
                report.issue(Kind.OVERLAP, source.name(), other.name());
                return null;
            }
        }
        String name = uniqueName(source.name(), rules.names(), snapshot);
        if (!name.equals(source.name())) { report.issue(Kind.RENAMED, source.name(), name); }
        Position teleport = validTeleport(source);
        Instant created = source.createdAt() != null && !source.createdAt().isAfter(now) ? source.createdAt() : now;
        DomainSettings settings = parent == null || parent.owner().equals(source.owner())
                ? DomainSettings.DEFAULT : DomainSettings.INDEPENDENT;
        return Domain.create(new DomainId(UuidV7.next()), name, source.owner(), service.server(), world.id(), shape,
                parent, created).amend(editor -> editor.settings(settings).teleport(teleport)
                .attachments(Attachments.EMPTY.put(NAMESPACE, BATCH, batch).put(NAMESPACE, SOURCE, key)));
    }

    private @Nullable Position validTeleport(ForeignDomain source) {
        Position point = source.teleport();
        if (point == null) { return null; }
        if (Double.isFinite(point.x()) && Double.isFinite(point.y()) && Double.isFinite(point.z())
                && Float.isFinite(point.yaw()) && Float.isFinite(point.pitch())
                && source.shape().contains((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z()))) {
            return point;
        }
        report.issue(Kind.TELEPORT, source.name(), "");
        return null;
    }

    private static String uniqueName(String name, NamePolicy names, DomainSnapshot snapshot) {
        StringBuilder text = new StringBuilder();
        name.strip().codePoints().limit(names.maxLength()).forEach(code -> {
            String symbol = Character.toString(code);
            text.append(names.validate(symbol).isEmpty() ? symbol : "_");
        });
        String base = names.validate(name).isEmpty() ? name : text.toString();
        if (names.validate(base).isPresent()) { base = "domain"; }
        String candidate = base;
        for (int number = 2; snapshot.byName(candidate).isPresent(); number++) {
            String suffix = "-" + number;
            int keep = Math.min(base.codePointCount(0, base.length()), names.maxLength() - suffix.length());
            if (keep < 0) { throw new IllegalArgumentException(name); }
            candidate = base.substring(0, base.offsetByCodePoints(0, keep)) + suffix;
        }
        if (names.validate(candidate).isPresent()) { throw new IllegalArgumentException(name); }
        return candidate;
    }
}
