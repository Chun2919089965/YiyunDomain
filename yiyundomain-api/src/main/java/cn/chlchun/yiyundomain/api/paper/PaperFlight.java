package cn.chlchun.yiyundomain.api.paper;

import cn.chlchun.yiyundomain.api.DomainFlight;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.bukkit.entity.Player;

public interface PaperFlight extends DomainFlight {
    record State(Policy policy, Optional<DomainId> domain, boolean managed, boolean allowed, boolean flying,
                 Set<String> providers, boolean protectedFall) {
        public State { providers = Set.copyOf(providers); }
    }

    State state(Player player);
    void refresh(UUID player);
}
