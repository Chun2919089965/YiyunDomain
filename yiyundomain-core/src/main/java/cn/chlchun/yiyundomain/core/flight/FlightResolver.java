package cn.chlchun.yiyundomain.core.flight;

import cn.chlchun.yiyundomain.api.DomainFlight.Policy;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public final class FlightResolver {
    private final int permission;
    private final int grant;

    public FlightResolver(DomainSnapshot snapshot) {
        permission = snapshot.flags().requireId(BuiltinFlags.FLY);
        grant = snapshot.flags().requireId(BuiltinFlags.GRANT_FLIGHT);
    }

    public Policy policy(DomainSnapshot snapshot, UUID world, @Nullable Domain domain, UUID player, boolean bypass) {
        return Policy.resolve(bypass || snapshot.privilegeAt(world, domain, player, permission),
                snapshot.privilegeAt(world, domain, player, grant));
    }

    public record Transition(boolean manage, boolean enable, boolean disable, boolean stop) {}

    public static Transition reconcile(Policy policy, boolean provider, boolean managed, boolean external,
                                       boolean allowed, boolean flying) {
        boolean needed = policy == Policy.GRANT || policy == Policy.PASS_THROUGH && provider;
        boolean own = managed && allowed && (needed || !external);
        boolean enable = needed && !allowed;
        boolean disable = !needed && own;
        return new Transition(enable || needed && own, enable, disable, flying && (policy == Policy.DENY || disable));
    }
}
