package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import org.jspecify.annotations.Nullable;

public interface DomainHistory {
    record Entry(UUID id, Instant timestamp, String actor, String action, String origin, String mode,
                 Set<String> topics, boolean reversible) {
        public Entry {
            topics = Set.copyOf(topics);
        }
    }

    CompletionStage<List<Entry>> recent(DomainId domain, int limit);

    record Query(@Nullable DomainId domain, @Nullable UUID actor, @Nullable String action, @Nullable String origin,
                 @Nullable Instant from, @Nullable Instant until, int offset, int limit) {
        public Query {
            if (limit < 1 || limit > 100 || offset < 0) {
                throw new IllegalArgumentException("每页 1 到 100 条，偏移量不能为负");
            }
            if (from != null && until != null && !from.isBefore(until)) {
                throw new IllegalArgumentException("开始时间必须早于结束时间");
            }
        }
    }

    record Audit(UUID id, DomainId domain, long version, Instant timestamp, Optional<UUID> actorId,
                 String actor, String action, String origin, String mode) {}

    CompletionStage<List<Audit>> query(Query query);
}
