package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.PricePolicy;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.rules.CreateProposal;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

final class Structure {
    private Structure() { }

    private static final List<Failure> BLOCKED = List.of(new Failure.InvalidRequest("yiyundomain.failure.structure_blocked"));

    private static List<Failure> validate(DomainSnapshot snapshot, Actor actor, DomainRecord record, long version) {
        Domain domain = record.domain();
        if (!domain.owner().equals(actor.player())) { return List.of(new Failure.NoPermission(domain.id(), true)); }
        if (domain.version() != version) { return List.of(new Failure.Stale(domain.id(), version, domain.version())); }
        if (domain.state() != DomainState.ACTIVE || record.sale() != null || record.rental() != null
                || !domain.attachments().data().isEmpty() || !DomainService.arrears(snapshot, domain).isZero()
                || record.upkeep() != null && record.upkeep().exempt()) { return BLOCKED; }
        if (domain.parentId() != null) {
            var parent = snapshot.record(domain.parentId());
            if (parent == null || !parent.domain().owner().equals(actor.player()) || parent.sale() != null || parent.rental() != null
                    || Delivery.blocked(parent.domain()) || parent.domain().state() != DomainState.ACTIVE) { return BLOCKED; }
        }
        return List.of();
    }

    static Result<DomainWriter.Plan<Domain>, List<Failure>> merge(DomainRules rules, DomainSnapshot snapshot,
            Actor actor, DomainAction.MergeDomains request, Instant now) {
        DomainRecord target = snapshot.record(request.domain());
        DomainRecord source = snapshot.record(request.source());
        if (target == null || source == null) { return Result.err(BLOCKED); }
        var failures = validate(snapshot, actor, target, request.version());
        if (!failures.isEmpty()) { return Result.err(failures); }
        failures = validate(snapshot, actor, source, request.sourceVersion());
        if (!failures.isEmpty()) { return Result.err(failures); }
        Domain keep = target.domain();
        Domain drop = source.domain();
        if (keep.id().equals(drop.id()) || keep.isFlat() != drop.isFlat() || !keep.server().equals(drop.server()) || !keep.world().equals(drop.world())
                || !Objects.equals(keep.parentId(), drop.parentId()) || drop.teleport() != null || !source.members().isEmpty()
                || keep.shape().regions().size() + drop.shape().regions().size() > DomainShape.MAX_REGIONS
                || !rules.canClaim(keep.world())) { return Result.err(BLOCKED); }
        DomainShape combined = keep.shape();
        for (var part : drop.shape().regions()) { combined = combined.add(part.name(), part.bounds()); }
        var changes = ChangeSet.builder().remove(drop.id());
        var children = snapshot.children(drop.id());
        if (children.size() + snapshot.children(keep.id()).size() > request.limits().maxSubdomainsPerDomain()) {
            return Result.err(BLOCKED);
        }
        for (Domain child : children) {
            DomainRecord record = Objects.requireNonNull(snapshot.record(child.id()));
            if (!validate(snapshot, actor, record, child.version()).isEmpty()) { return Result.err(BLOCKED); }
            changes.upsert(record.withDomain(child.update(now, edit -> edit.parent(keep.id(), child.depth()))));
        }
        DomainShape result = combined;
        DomainSnapshot withoutSource = snapshot.apply(changes.build());
        failures = rules.checkResize(withoutSource, keep.id(), result, request.limits(), request.height());
        if (!failures.isEmpty()) { return Result.err(failures); }
        changes.upsert(target.withDomain(keep.update(now, edit -> edit.shape(result))).withSpent(target.spent().plus(source.spent())));
        return DomainService.plan(changes.build(), actor, keep.id(), "merge", now)
                .map(plan -> plan.guardQuota(keep.owner(), request.limits()));
    }

    static Result<DomainWriter.Plan<Domain>, List<Failure>> separate(DomainRules rules, PricePolicy prices,
            DomainSnapshot snapshot, Actor actor, DomainAction.SeparateDomain request, Instant now) {
        DomainRecord record = snapshot.record(request.domain());
        if (record == null) { return Result.err(List.of(new Failure.NotFound(request.domain()))); }
        var failures = validate(snapshot, actor, record, request.version());
        if (!failures.isEmpty()) { return Result.err(failures); }
        Domain current = record.domain();
        var selected = current.shape().regions().stream().filter(part -> part.id() == request.region()).findFirst();
        if (selected.isEmpty() || current.shape().regions().size() == 1 || !rules.canClaim(current.world())) {
            return Result.err(BLOCKED);
        }
        var box = selected.get().bounds();
        DomainShape separated = current.isFlat() ? DomainShape.flat(box) : DomainShape.of(box);
        var spot = current.teleport();
        if (spot != null && separated.contains((int) Math.floor(spot.x()), (int) Math.floor(spot.y()), (int) Math.floor(spot.z()))) {
            return Result.err(BLOCKED);
        }
        DomainShape remaining = current.shape().remove(request.region());
        failures = rules.checkResize(snapshot, current.id(), remaining, request.limits(), request.height());
        if (!failures.isEmpty()) { return Result.err(failures); }
        Money share = prices.released(current.world(), current.shape(), remaining, !current.isTopLevel(), record.spent());
        var retained = record.withDomain(current.update(now, edit -> edit.shape(remaining))).withSpent(record.spent().minus(share));
        var reduced = snapshot.apply(ChangeSet.upsert(retained));
        var proposal = new CreateProposal(request.name(), current.owner(), current.world(), separated, current.parentId());
        failures = rules.checkCreate(reduced, proposal, request.limits(), request.height());
        if (!failures.isEmpty()) { return Result.err(failures); }
        Domain parent = current.parentId() == null ? null : snapshot.domain(current.parentId());
        Domain created = Domain.create(new DomainId(UuidV7.next()), request.name(), current.owner(), current.server(),
                current.world(), separated, parent, now).amend(edit -> edit.settings(current.settings())
                .guestRules(current.guestRules()).envRules(current.envRules()));
        var changes = ChangeSet.builder().upsert(retained).upsert(DomainRecord.of(created).withSpent(share)).build();
        return DomainService.plan(changes, actor, created.id(), "separate", now)
                .map(plan -> plan.guardQuota(current.owner(), request.limits()));
    }
}
