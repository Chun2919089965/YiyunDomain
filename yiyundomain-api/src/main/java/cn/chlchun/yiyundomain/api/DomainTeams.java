package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import org.jspecify.annotations.Nullable;

public interface DomainTeams {
    record Team(UUID id, String name, Map<UUID, Long> memberExpiryMillis) {
        public Team { memberExpiryMillis = Map.copyOf(memberExpiryMillis); }
    }
    record Binding(@Nullable DomainId domain, @Nullable UUID group, String source, @Nullable String role,
                   @Nullable FlagKey flag, long expiryMillis) { }
    record Snapshot(long version, List<Team> teams, List<Binding> bindings) {
        public Snapshot { teams = List.copyOf(teams); bindings = List.copyOf(bindings); }
    }
    CompletionStage<Result<Snapshot, List<Failure>>> bindGroup(DomainActor actor, long version, UUID group, String source,
                                                               @Nullable String role, long expiryMillis);
    Snapshot ownedBy(UUID owner);
    CompletionStage<Result<Snapshot, List<Failure>>> create(DomainActor actor, long version, String name);
    CompletionStage<Result<Snapshot, List<Failure>>> rename(DomainActor actor, long version, UUID team, String name);
    CompletionStage<Result<Snapshot, List<Failure>>> remove(DomainActor actor, long version, UUID team);
    CompletionStage<Result<Snapshot, List<Failure>>> member(DomainActor actor, long version, UUID team, UUID player, long expiryMillis);
    CompletionStage<Result<Snapshot, List<Failure>>> bind(DomainActor actor, long version, DomainId domain, String source, @Nullable String role);
}
