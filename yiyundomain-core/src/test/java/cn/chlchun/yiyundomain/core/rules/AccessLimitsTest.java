package cn.chlchun.yiyundomain.core.rules;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.RoleId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccessLimitsTest {
    private final AccessLimits limited = new AccessLimits(1, 1, 1, 1, 2, 1, false, false, false, 10);
    private final long now = System.currentTimeMillis();

    @Test void loweringQuotasKeepsExistingDataAndAllowsRemovalButNotExpansion() {
        var team = new Authority.Team(UUID.randomUUID(), "builders", Map.of(UUID.randomUUID(), Long.MAX_VALUE));
        var other = new Authority.Team(UUID.randomUUID(), "helpers", Map.of());
        var existing = Authority.EMPTY.update(team, false).update(other, false);
        assertTrue(limited.accepts(existing, existing, now));
        assertTrue(limited.accepts(existing, existing.update(other, true), now));
        assertFalse(limited.accepts(Authority.EMPTY, existing, now));
        assertFalse(limited.accepts(existing, existing.update(team.member(UUID.randomUUID(), now + 60000), false), now));
        assertFalse(limited.accepts(Authority.EMPTY, Authority.EMPTY.update(team, false), now));
    }

    @Test void newBindingsCheckSourcesDurationAndPermanenceAtCommitTime() {
        var team = new Authority.Team(UUID.randomUUID(), "builders", Map.of());
        var group = new Authority.Estate(UUID.randomUUID(), "spawn", 1, Set.of());
        var before = Authority.EMPTY.update(team, false).update(group, false);
        String personal = "player:" + UUID.randomUUID();
        for (String source : List.of(personal, team.key(), "permission:vip")) {
            for (long expiry : List.of(now, now + 600_000, now + 600_001, Long.MAX_VALUE)) {
                var binding = new Authority.Binding(null, 0, group.id(), source, new RoleId("builder"), null, expiry);
                var after = before.grant(List.of(binding));
                if (source.equals(personal) && expiry == now + 600_000) { assertTrue(limited.accepts(before, after, now)); }
                else { assertFalse(limited.accepts(before, after, now)); }
            }
        }
    }
}
