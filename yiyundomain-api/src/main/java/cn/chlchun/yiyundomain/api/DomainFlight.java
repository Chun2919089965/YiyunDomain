package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.util.Optional;
import java.util.UUID;

public interface DomainFlight {
    enum Policy {
        DENY, PASS_THROUGH, GRANT;

        public static Policy resolve(boolean permitted, boolean granted) {
            return !permitted ? DENY : granted ? GRANT : PASS_THROUGH;
        }
    }

    record Decision(Optional<DomainId> domain, DomainPermissions.Decision permission, DomainPermissions.Decision grant) {
        public Policy policy() { return Policy.resolve(permission.allowed(), grant.allowed()); }
    }

    Decision decision(UUID player, UUID world, int east, int height, int south);
}
