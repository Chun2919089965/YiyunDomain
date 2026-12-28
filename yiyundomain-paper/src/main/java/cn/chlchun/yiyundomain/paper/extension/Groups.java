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
import cn.chlchun.yiyundomain.storage.JdbcGroupStore;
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
        return platform.schedulers().query(() -> new JdbcGroupStore(platform.database()).ownedBy(owner));
    }

    @Override
    public CompletionStage<Group> create(DomainActor actor, String name, Set<DomainId> domains) {
        return save(new Group(UUID.randomUUID(), owner(actor), name, 1, domains));
    }

    @Override
    public CompletionStage<Group> update(DomainActor actor, Group previous, String name, Set<DomainId> domains) {
        return save(new Group(previous.id(), owner(actor), name, Math.incrementExact(previous.version()), domains));
    }

    private CompletionStage<Group> save(Group group) {
        return platform.schedulers().query(() -> new JdbcGroupStore(platform.database()).save(group));
    }

    @Override
    public CompletionStage<Boolean> delete(DomainActor actor, Group previous) {
        UUID player = owner(actor);
        return platform.schedulers().query(() -> new JdbcGroupStore(platform.database()).delete(player, previous.id(), previous.version()));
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
