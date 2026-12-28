package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.DomainDelivery.Hold;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.lifecycle.Holds;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public final class Delivery {
    private static final String KEY = "rental-delivery";
    static final Failure BLOCKED = new Failure.InvalidRequest("yiyundomain.failure.delivery_pending");

    private Delivery() { }

    public static Optional<Hold> pending(Domain domain) {
        return domain.attachments().get(Holds.NAMESPACE, KEY).map(value -> {
            String[] fields = value.split("\n", 4);
            return new Hold(UUID.fromString(fields[0]), fields[1], Instant.ofEpochMilli(Long.parseLong(fields[2])), fields[3]);
        });
    }

    public static boolean blocked(Domain domain) {
        return domain.attachments().get(Holds.NAMESPACE, KEY).isPresent();
    }

    static boolean blockedSubtree(DomainSnapshot snapshot, Domain domain) {
        return snapshot.sameOwnerSubtree(domain, ignored -> true).stream().anyMatch(Delivery::blocked);
    }

    static Result<DomainWriter.Plan<Domain>, List<Failure>> change(DomainSnapshot snapshot, Actor actor,
            DomainId id, UUID contract, @Nullable String reason, Instant now) {
        var record = snapshot.record(id);
        if (record == null) { return Result.err(List.of(new Failure.NotFound(id))); }
        Domain domain = record.domain();
        var hold = pending(domain).orElse(null);
        var data = domain.attachments();
        String provider = actor.plugin();
        if (!actor.bypassChecks()) { return Result.err(List.of(new Failure.NoPermission(id, true))); }
        if (reason != null) {
            if (provider == null || provider.contains("\n") || reason.isBlank() || reason.length() > 256
                    || reason.chars().anyMatch(Character::isISOControl) || record.rental() == null || record.rental().lease() == null
                    || !record.rental().lease().contractId().equals(contract)) { return Result.err(List.of(BLOCKED)); }
            if (hold != null) {
                if (!hold.provider().equals(provider) || !hold.contract().equals(contract)) { return Result.err(List.of(BLOCKED)); }
                return DomainService.plan(ChangeSet.builder().build(), actor, id, "delivery.hold", now);
            }
            data = data.put(Holds.NAMESPACE, KEY, contract + "\n" + provider + "\n" + now.toEpochMilli() + "\n" + reason);
        } else {
            if (hold == null || !hold.contract().equals(contract) || provider != null && (!provider.equals(hold.provider()) || record.isLeased())) {
                return Result.err(List.of(BLOCKED));
            }
            data = data.remove(Holds.NAMESPACE, KEY);
        }
        var updated = data;
        return DomainService.plan(ChangeSet.upsert(record.withDomain(domain.update(now, edit -> edit.attachments(updated)))),
                actor, id, reason == null ? "delivery.release" : "delivery.hold", now);
    }
}
