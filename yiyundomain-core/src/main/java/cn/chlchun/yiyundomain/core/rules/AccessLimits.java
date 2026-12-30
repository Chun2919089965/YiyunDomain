package cn.chlchun.yiyundomain.core.rules;

import cn.chlchun.yiyundomain.core.model.Authority;
import java.util.HashSet;
import java.util.Objects;

public record AccessLimits(int teams, int members, int groups, int plots, int grants, int templates,
                           boolean teamGrants, boolean identities, boolean permanent, int minutes) {
    public static final AccessLimits MAX = new AccessLimits(64, 256, 64, 256, 1024, 27, true, true, true, 43200);

    public AccessLimits restrict(boolean allowPermanent, int maximum) {
        return new AccessLimits(teams, members, groups, plots, grants, templates, teamGrants, identities,
                permanent && allowPermanent, Math.min(minutes, maximum));
    }

    public boolean exceededBy(Authority value) {
        return value.teams().size() > teams || value.groups().size() > groups || value.bindings().size() > grants
                || value.teams().stream().anyMatch(team -> team.members().size() > members)
                || value.groups().stream().anyMatch(group -> group.plots().size() > plots);
    }

    public boolean accepts(Authority previous, Authority next, long now) {
        if (next.teams().size() > Math.max(teams, previous.teams().size())
                || next.groups().size() > Math.max(groups, previous.groups().size())
                || next.bindings().size() > Math.max(grants, previous.bindings().size())) { return false; }
        for (var team : next.teams()) {
            var old = previous.team(team.key());
            if (team.members().size() > Math.max(members, old == null ? 0 : old.members().size())) { return false; }
            for (var entry : team.members().entrySet()) {
                if ((old == null || !Objects.equals(entry.getValue(), old.members().get(entry.getKey())))
                        && !valid(entry.getValue(), now)) { return false; }
            }
        }
        for (var group : next.groups()) {
            var old = previous.groups().stream().filter(item -> item.id().equals(group.id())).findFirst().orElse(null);
            if (group.plots().size() > Math.max(plots, old == null ? 0 : old.plots().size())) { return false; }
        }
        var existing = new HashSet<>(previous.bindings());
        for (var grant : next.bindings()) {
            if (!existing.contains(grant) && (!valid(grant.until(), now) || grant.priority() == 1 && !teamGrants
                    || grant.priority() == 2 && !identities)) { return false; }
        }
        return true;
    }

    private boolean valid(long until, long now) {
        return until == Long.MAX_VALUE ? permanent : until > now && until - now <= minutes * 60_000L;
    }
}
