package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/// 在一个领地内管理多个区域。操作基于完整形状及领地版本，不使用外包框替代真实范围。
public interface DomainRegions {
    enum Connectivity { CONNECTED, NEARBY, UNRESTRICTED }
    record Limits(int perDomain, int perChild, int perOwner, Connectivity connectivity, int maxGap, long used) {
        public long remaining() { return Math.max(0, perOwner - used); }
    }

    Limits regionLimits(UUID owner);

    record Preview(DomainId domain, long version, DomainShape shape, BigDecimal price, List<Failure> failures) {
        public Preview {
            Objects.requireNonNull(domain);
            Objects.requireNonNull(shape);
            Objects.requireNonNull(price);
            failures = List.copyOf(failures);
        }
        public boolean allowed() { return failures.isEmpty(); }
    }

    /// 检查新形状并报价，不扣费、不预留土地。用户确认前请保留这份预览。
    Preview preview(DomainActor actor, DomainView base, DomainShape proposed);
    /// 按预览中的版本与价格提交；领地被其他人修改后需重新预检。
    CompletionStage<Result<DomainView, List<Failure>>> commit(DomainActor actor, Preview preview);
}
