package cn.chlchun.yiyundomain.core.transfer;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ForeignData(List<ForeignDomain> domains, List<ForeignPlayer> players, List<ImportReport.Issue> issues) {
    public ForeignData {
        domains = List.copyOf(domains);
        players = List.copyOf(players);
        issues = List.copyOf(issues);
    }

    public record TargetWorld(UUID id, WorldBounds height) { }

    public record ForeignDomain(String source, @Nullable String parent, UUID owner, String name, String sourceWorld,
                                @Nullable TargetWorld world, DomainShape shape, @Nullable Position teleport,
                                @Nullable Instant createdAt) { }

    public record ForeignPlayer(UUID id, String name) { }
}
