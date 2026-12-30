package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class FlagCleanup {
    public record Usage(int rules, int requests) { }

    public record Review(@Nullable String namespace, Map<FlagKey, Usage> flags, Map<DomainId, DomainRecord> domains,
                         Map<UUID, RoleBook> roles, Map<TemplateId, Template> templates, Map<UUID, DomainRequest> requests) {
        public Review {
            flags = Collections.unmodifiableMap(new TreeMap<>(flags));
            domains = Map.copyOf(domains);
            roles = Map.copyOf(roles);
            templates = Map.copyOf(templates);
            requests = Map.copyOf(requests);
        }

        public int rules() { return flags.values().stream().mapToInt(Usage::rules).sum(); }
    }

    private final FlagTable table;
    private final @Nullable String namespace;
    private final Map<FlagKey, Usage> flags = new HashMap<>();
    private int rules;

    private FlagCleanup(FlagTable table, @Nullable String namespace) {
        this.table = table;
        this.namespace = namespace;
    }

    private boolean unused(FlagKey key) {
        return !key.namespace().equals(FlagKey.BUILTIN_NAMESPACE) && table.id(key) < 0
                && (namespace == null || namespace.equals(key.namespace()));
    }

    private void count(RuleSet values) {
        values.values().keySet().forEach(this::count);
    }

    private void count(FlagKey key) {
        if (unused(key)) {
            flags.merge(key, new Usage(1, 0), (old, _) -> new Usage(old.rules() + 1, old.requests()));
            rules++;
        }
    }

    public static Review inspect(DomainSnapshot snapshot, Mailbox mailbox, Set<FlagKey> known, @Nullable String namespace) {
        FlagCleanup scan = new FlagCleanup(snapshot.flags(), namespace);
        known.stream().filter(scan::unused).forEach(key -> scan.flags.put(key, new Usage(0, 0)));
        Map<DomainId, DomainRecord> domains = new HashMap<>();
        Map<UUID, RoleBook> roles = new HashMap<>();
        Map<TemplateId, Template> templates = new HashMap<>();
        Map<UUID, DomainRequest> requests = new HashMap<>();
        snapshot.forEachRecord(record -> {
            int before = scan.rules;
            scan.count(record.domain().envRules());
            scan.count(record.domain().guestRules());
            record.members().values().forEach(member -> scan.count(member.overrides()));
            var lease = record.rental() == null ? null : record.rental().lease();
            if (lease != null) { scan.count(lease.rules()); }
            if (scan.rules != before) { domains.put(record.domain().id(), record); }
        });
        for (RoleBook book : snapshot.roleBooks()) {
            int before = scan.rules;
            book.roles().forEach(role -> scan.count(role.rules()));
            for (var binding : book.authority().bindings()) {
                if (binding.flag() != null) { scan.count(binding.flag()); }
            }
            if (scan.rules != before) { roles.put(book.owner(), book); }
        }
        for (Template template : mailbox.templates()) {
            int before = scan.rules;
            scan.count(template.rules());
            if (scan.rules != before) { templates.put(template.id(), template); }
        }
        for (DomainRequest request : mailbox.requests()) {
            FlagKey key = request.flag();
            if (request.isPending() && key != null && scan.unused(key)) {
                requests.put(request.id(), request);
                scan.flags.merge(key, new Usage(0, 1), (old, _) -> new Usage(old.rules(), old.requests() + 1));
            }
        }
        return new Review(namespace, scan.flags, domains, roles, templates, requests);
    }

    public static CompletableFuture<Result<Boolean, List<Failure>>> clean(DomainWriter writer, Actor actor, Review preview) {
        return writer.submit((snapshot, now) -> {
            if (snapshot.server() != null) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.flag_cleanup.network")));
            }
            Set<FlagKey> keys = preview.flags().keySet();
            if (preview.namespace() == null || keys.isEmpty()
                    || !preview.equals(inspect(snapshot, writer.mailbox(), keys, preview.namespace()))) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.flag_cleanup.stale")));
            }
            ChangeSet.Builder changes = ChangeSet.builder();
            SideEffects.Builder effects = SideEffects.builder();
            preview.domains().values().forEach(record -> changes.upsert(DomainService.touch(
                    record.mapRules(rules -> without(rules, keys)), now)));
            preview.roles().values().forEach(book -> changes.roles(book.mapRules(rules -> without(rules, keys))
                    .withAuthority(book.authority().withoutFlags(keys))));
            preview.templates().values().forEach(template -> effects.template(new Template(template.id(), template.owner(),
                    template.name(), without(template.rules(), keys))));
            preview.requests().values().forEach(request -> effects.request(request.resolved(DomainRequest.Status.EXPIRED, null, now)));
            DomainId subject = preview.domains().keySet().stream().findFirst().orElse(new DomainId(new UUID(0, 0)));
            HistoryEntry history = new HistoryEntry(subject, actor, "flag-clean", now);
            Commit commit = new Commit(changes.build(), effects.build(), List.of(), history, null, keys);
            return Result.ok(new DomainWriter.Plan<>(commit, _ -> true));
        });
    }

    private static RuleSet without(RuleSet rules, Set<FlagKey> keys) {
        if (Collections.disjoint(rules.values().keySet(), keys)) { return rules; }
        var remaining = new HashMap<>(rules.values());
        remaining.keySet().removeAll(keys);
        return RuleSet.of(remaining);
    }
}
