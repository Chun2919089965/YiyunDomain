package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.core.id.UuidV7;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record MarketListing(UUID id, Instant listedAt, @Nullable Instant deadline, @Nullable UUID target) {
    public MarketListing {
        Objects.requireNonNull(id);
        Objects.requireNonNull(listedAt);
        if (deadline != null && !deadline.isAfter(listedAt)) {
            throw new IllegalArgumentException("挂牌截止时间必须晚于上架时间");
        }
    }

    public static MarketListing open(Instant now, Duration lifetime, @Nullable UUID target) {
        return new MarketListing(UuidV7.next(), now, lifetime.isZero() ? null : now.plus(lifetime), target);
    }

    public boolean expired(Instant now) {
        return deadline != null && !now.isBefore(deadline);
    }

    public boolean visibleTo(UUID viewer) {
        return target == null || target.equals(viewer);
    }

    public Duration lifetime() {
        return deadline == null ? Duration.ZERO : Duration.between(listedAt, deadline);
    }
}
