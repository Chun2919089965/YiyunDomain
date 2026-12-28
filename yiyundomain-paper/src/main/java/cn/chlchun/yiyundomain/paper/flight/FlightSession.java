package cn.chlchun.yiyundomain.paper.flight;

import cn.chlchun.yiyundomain.api.DomainFlight.Policy;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;

public final class FlightSession {
    final AtomicBoolean queued = new AtomicBoolean();
    volatile @Nullable UUID world;
    volatile @Nullable DomainId domain;
    Policy policy = Policy.PASS_THROUGH;
    Set<String> providers = Set.of();
    boolean managed;
    boolean initialized;
    boolean interruptedFlight;
    int elapsed;
    FlightProtection.@Nullable Fall fall;
}
