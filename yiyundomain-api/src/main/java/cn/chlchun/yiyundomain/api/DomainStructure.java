package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.util.List;
import java.util.concurrent.CompletionStage;

public interface DomainStructure {
    CompletionStage<Result<DomainView, List<Failure>>> mergeDomains(DomainActor actor, DomainView target, DomainView source);
    CompletionStage<Result<DomainView, List<Failure>>> separateDomain(DomainActor actor, DomainView base, int region, String name);
}
