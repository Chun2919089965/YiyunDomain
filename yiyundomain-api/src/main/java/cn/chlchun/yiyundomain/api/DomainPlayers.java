package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

public interface DomainPlayers {
    record Selection(UUID world, Cuboid bounds, Optional<DomainId> domain, long baseVersion, boolean flat) {
        public DomainShape shape() { return flat ? DomainShape.flat(bounds) : DomainShape.of(bounds); }
    }
    enum Status { STARTED, OFFLINE, NOT_FOUND, NOT_LOCAL, DENIED, WRONG_WORLD, OUT_OF_RANGE }

    CompletionStage<Optional<Selection>> selection(UUID player);
    CompletionStage<Status> select(UUID player, UUID world, Cuboid bounds);
    CompletionStage<Status> cancelSelection(UUID player);
    CompletionStage<Status> showBorders(UUID player, List<DomainId> domains);
    CompletionStage<Status> hideBorders(UUID player);
    CompletionStage<Status> teleport(UUID player, DomainId domain);
}
