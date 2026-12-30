package example;

import cn.chlchun.yiyundomain.api.DomainOperations;
import cn.chlchun.yiyundomain.api.DomainProtection;
import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.paper.AddonContext;
import java.util.Optional;
import java.util.function.Consumer;

public final class ProtectionHooks {
    private ProtectionHooks() { }

    public static Optional<Registration> listen(YiyunDomainApi api, AddonContext scope,
                                                 Consumer<DomainOperations.Presence> handler) {
        if (!api.capabilities().contains("presence")) { return Optional.empty(); }
        return Optional.of(scope.onPresence(handler));
    }

    public static Optional<DomainProtection.Snapshot> inspect(YiyunDomainApi api, DomainId domain) {
        if (!api.capabilities().contains("protection")) { return Optional.empty(); }
        return api.protection().snapshot(domain);
    }

    public static Optional<DomainProtection.Status> enforcement(YiyunDomainApi api) {
        if (!api.capabilities().contains("protection")) { return Optional.empty(); }
        return Optional.of(api.protection().status());
    }
}
