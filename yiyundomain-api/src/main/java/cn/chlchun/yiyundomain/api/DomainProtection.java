package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface DomainProtection {
    record Status(boolean observeOnly, Set<String> disabledModules) {
        public Status { disabledModules = Set.copyOf(disabledModules); }
    }

    record Snapshot(DomainId domain, long version, Map<FlagKey, Boolean> guest,
                    Map<FlagKey, Boolean> environment, Set<FlagKey> disabled) {
        public Snapshot {
            guest = Map.copyOf(guest);
            environment = Map.copyOf(environment);
            disabled = Set.copyOf(disabled);
        }
    }

    Optional<Snapshot> snapshot(DomainId domain);
    Status status();
}
