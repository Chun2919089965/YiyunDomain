package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

public interface DomainDelivery {
    record Hold(UUID contract, String provider, Instant createdAt, String reason) {}
    Optional<Hold> pending(DomainId domain);
    CompletionStage<Result<DomainView, List<Failure>>> acquire(DomainId domain, UUID contract, String reason);
    CompletionStage<Result<DomainView, List<Failure>>> release(DomainId domain, UUID contract);
}
