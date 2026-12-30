package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainActor;
import cn.chlchun.yiyundomain.api.DomainTeams;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

record Teams(YiyunDomainPlatform platform) implements DomainTeams {
    private static Snapshot describe(DomainSnapshot snapshot, RoleBook book) {
        return new Snapshot(book.version(), book.authority().teams().stream()
                .map(team -> new Team(team.id(), team.name(), team.members())).toList(),
                book.authority().bindings().stream().filter(binding -> {
                    if (binding.group() != null) { return true; }
                    var target = snapshot.domain(binding.domain());
                    return target != null && target.owner().equals(book.owner()) && binding.applies(target);
                }).map(binding -> new Binding(binding.domain(), binding.group(), binding.source(),
                        binding.role() == null ? null : binding.role().value(), binding.flag(), binding.until())).toList());
    }
    @Override public Snapshot ownedBy(UUID owner) {
        var snapshot = platform.snapshot();
        return describe(snapshot, snapshot.roles(owner));
    }
    private CompletionStage<Result<Snapshot, List<Failure>>> change(DomainActor actor, long version, UnaryOperator<Authority> operation) {
        if (actor.player() == null || actor.bypassChecks()) { throw new IllegalArgumentException("Player required"); }
        return platform.services().roles().authority(Actor.player(actor.player(), actor.name()), version, operation)
                .thenApply(result -> result.map(book -> describe(platform.snapshot(), book))).minimalCompletionStage();
    }
    private static Authority.Team require(Authority current, UUID id) {
        var team = current.team("team:" + id);
        if (team == null) { throw new IllegalArgumentException("Unknown team"); }
        return team;
    }
    @Override public CompletionStage<Result<Snapshot, List<Failure>>> create(DomainActor actor, long version, String name) {
        return change(actor, version, current -> current.update(new Authority.Team(UUID.randomUUID(), name, Map.of()), false));
    }
    @Override public CompletionStage<Result<Snapshot, List<Failure>>> rename(DomainActor actor, long version, UUID team, String name) {
        return change(actor, version, current -> current.update(new Authority.Team(team, name, require(current, team).members()), false));
    }
    @Override public CompletionStage<Result<Snapshot, List<Failure>>> remove(DomainActor actor, long version, UUID team) {
        return change(actor, version, current -> current.update(require(current, team), true));
    }
    @Override public CompletionStage<Result<Snapshot, List<Failure>>> member(DomainActor actor, long version, UUID team, UUID player, long expiryMillis) {
        return change(actor, version, current -> current.update(require(current, team).member(player, expiryMillis), false));
    }
    @Override public CompletionStage<Result<Snapshot, List<Failure>>> bindGroup(DomainActor actor, long version, UUID group,
            String source, @Nullable String role, long expiryMillis) {
        return change(actor, version, current -> {
            current.group(group);
            if (role == null) {
                return current.revoke(current.bindings().stream().filter(entry -> group.equals(entry.group())
                        && source.equals(entry.source()) && entry.role() != null).findFirst().orElseThrow(IllegalArgumentException::new));
            }
            return current.grant(List.of(new Authority.Binding(null, 0, group, source, new RoleId(role), null, expiryMillis)));
        });
    }
    @Override public CompletionStage<Result<Snapshot, List<Failure>>> bind(DomainActor actor, long version, DomainId domain, String source, @Nullable String role) {
        var target = platform.snapshot().domain(domain);
        if (target == null || !target.owner().equals(actor.player())) { throw new IllegalArgumentException("Not owned"); }
        return change(actor, version, current -> current.bind(target, source, role == null ? null : new RoleId(role)));
    }
}
