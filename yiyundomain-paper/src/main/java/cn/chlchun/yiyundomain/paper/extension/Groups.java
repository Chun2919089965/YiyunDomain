package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainActor;
import cn.chlchun.yiyundomain.api.DomainEdit;
import cn.chlchun.yiyundomain.api.DomainGroups;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.core.model.Authority;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

record Groups(YiyunDomainPlatform platform) implements DomainGroups {
    private static UUID owner(DomainActor actor) {
        if (actor.player() == null || actor.bypassChecks()) { throw new IllegalArgumentException("Player required"); }
        return actor.player();
    }

    @Override
    public CompletionStage<List<Group>> ownedBy(UUID owner) {
        var groups = platform.snapshot().roles(owner).authority().groups().stream().map(group -> group.describe(owner))
                .sorted(java.util.Comparator.comparing(Group::name)).toList();
        return CompletableFuture.completedStage(groups);
    }

    @Override
    public CompletionStage<Group> create(DomainActor actor, String name, Set<DomainId> domains) {
        return save(actor, new Group(UUID.randomUUID(), owner(actor), name, 1, domains));
    }

    @Override
    public CompletionStage<Group> update(DomainActor actor, Group previous, String name, Set<DomainId> domains) {
        if (!owner(actor).equals(previous.owner())) { throw new IllegalArgumentException("Not owned"); }
        return save(actor, new Group(previous.id(), owner(actor), name, Math.incrementExact(previous.version()), domains));
    }

    private CompletionStage<Group> save(DomainActor actor, Group group) {
        var snapshot = platform.snapshot();
        var book = snapshot.roles(group.owner());
        var plots = new java.util.HashSet<Authority.Plot>();
        for (DomainId id : group.domains()) {
            var domain = snapshot.domain(id);
            if (domain == null || !domain.owner().equals(group.owner())) { throw new IllegalArgumentException("Not owned"); }
            plots.add(Authority.Plot.of(domain));
        }
        var updated = new Authority.Estate(group.id(), group.name(), group.version(), plots);
        return platform.services().roles().authority(Actor.player(group.owner(), actor.name()), book.version(),
                current -> current.update(updated, false)).thenApply(result -> result.value().authority().group(group.id()).describe(group.owner()));
    }

    @Override
    public CompletionStage<Boolean> delete(DomainActor actor, Group previous) {
        UUID player = owner(actor);
        var book = platform.snapshot().roles(player);
        if (!player.equals(previous.owner())) { return CompletableFuture.completedStage(false); }
        return platform.services().roles().authority(Actor.player(player, actor.name()), book.version(), current -> {
            var group = current.group(previous.id());
            if (!group.describe(player).equals(previous)) { throw new IllegalArgumentException("Stale group"); }
            return current.update(group, true);
        }).thenApply(Result::isOk);
    }

    @Override
    public CompletionStage<Map<DomainId, Result<DomainView, List<Failure>>>> apply(DomainActor actor, Group group,
            Map<DomainId, DomainEdit.Patch> edits) {
        var proposed = Map.copyOf(edits);
        UUID player = owner(actor);
        return ownedBy(player).thenCompose(groups -> {
            if (!groups.contains(group) || !group.domains().containsAll(proposed.keySet())) {
                throw new IllegalArgumentException("Group changed");
            }
            var results = new LinkedHashMap<DomainId, Result<DomainView, List<Failure>>>();
            CompletionStage<Void> chain = CompletableFuture.completedStage(null);
            for (var entry : proposed.entrySet()) {
                DomainId id = entry.getKey();
                chain = chain.thenCompose(ignored -> {
                    var current = platform.snapshot().domain(id);
                    if (current == null || !current.owner().equals(player)) {
                        results.put(id, Result.err(List.of(new Failure.NoPermission(id, true))));
                        return CompletableFuture.completedStage(null);
                    }
                    return Modifications.view(platform.service().patch(Actor.player(player, actor.name()), id, entry.getValue(),
                            platform.limits(current))).thenAccept(result -> results.put(id, result));
                });
            }
            return chain.thenApply(ignored -> Map.copyOf(results));
        });
    }
}
