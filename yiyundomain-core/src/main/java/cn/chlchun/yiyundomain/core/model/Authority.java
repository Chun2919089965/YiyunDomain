package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.DomainGroups.Group;
import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.TriState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Objects;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

public record Authority(Map<String, Map<Management, Boolean>> powers, Set<String> delegable,
                        List<Team> teams, List<Binding> bindings, List<Estate> groups) {
    public static final Authority EMPTY = new Authority(Map.of(), Set.of("friend", "neighbor", "builder", "tenant"), List.of(), List.of(), List.of());

    public record Team(UUID id, String name, Map<UUID, Long> members) {
        public Team {
            Objects.requireNonNull(id);
            members = Map.copyOf(members);
            if (!validName(name) || members.size() > 256) {
                throw new IllegalArgumentException("Invalid team name or size");
            }
        }
        public static boolean validName(String name) { return name.matches("[\\p{L}\\p{N}_+-]{1,32}"); }
        public String key() { return "team:" + id; }
        public Team member(UUID player, long until) {
            var changed = new HashMap<>(members);
            long now = System.currentTimeMillis();
            changed.values().removeIf(expiry -> expiry <= now);
            if (until <= 0) { changed.remove(player); } else { changed.put(player, until); }
            return new Team(id, name, changed);
        }
    }

    public record Plot(DomainId id, long since) {
        public static Plot of(Domain domain) { return new Plot(domain.id(), domain.ownerSince().toEpochMilli()); }
    }

    public record Estate(UUID id, String name, long version, Set<Plot> plots) {
        public Estate {
            Objects.requireNonNull(id);
            plots = Set.copyOf(plots);
            name = name.strip();
            if (!validName(name) || version < 1
                    || plots.size() > 256 || plots.stream().map(Plot::id).distinct().count() != plots.size()) {
                throw new IllegalArgumentException("Invalid domain group");
            }
        }
        public static boolean validName(String name) {
            return !name.isBlank() && name.length() <= 64 && name.chars().noneMatch(Character::isISOControl);
        }
        public Group describe(UUID owner) {
            return new Group(id, owner, name, version, plots.stream().map(Plot::id).collect(Collectors.toSet()));
        }
        public Estate retire(Domain domain) {
            var retained = new HashSet<>(plots);
            return retained.removeIf(plot -> plot.id.equals(domain.id())) ? new Estate(id, name, version + 1, retained) : this;
        }
    }

    public record Binding(@Nullable DomainId domain, long ownerSince, @Nullable UUID group, String source,
                          @Nullable RoleId role, @Nullable FlagKey flag, long until) {
        public Binding {
            if ((domain == null) == (group == null) || (role == null) == (flag == null) || until <= 0
                    || !source.matches("[a-z0-9_-]+:[a-zA-Z0-9_.+-]{1,96}")) { throw new IllegalArgumentException("Invalid grant"); }
            if (source.startsWith("player:") && !source.equals("player:" + UUID.fromString(source.substring(7)))) {
                throw new IllegalArgumentException("Invalid player");
            }
        }
        public static Binding at(Domain target, String source, @Nullable RoleId role, @Nullable FlagKey flag, long until) {
            return new Binding(target.id(), target.ownerSince().toEpochMilli(), null, source, role, flag, until);
        }
        public boolean applies(Domain target) {
            return target.id().equals(domain) && ownerSince == target.ownerSince().toEpochMilli();
        }
        public boolean applies(Domain target, Authority authority) {
            return group == null ? applies(target) : authority.group(group).plots.contains(Plot.of(target));
        }
        public String key() { return (group == null ? "domain:" + domain : "group:" + group) + "/" + source + "/" + flag; }
        public int priority() { return source.startsWith("player:") ? 0 : source.startsWith("team:") ? 1 : 2; }
    }

    public Authority {
        powers = powers.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
        delegable = Set.copyOf(delegable);
        teams = List.copyOf(teams);
        bindings = List.copyOf(bindings);
        Set<String> names = new HashSet<>();
        Set<String> identities = new HashSet<>();
        for (Team team : teams) {
            if (!names.add(team.name.toLowerCase(java.util.Locale.ROOT)) || !identities.add(team.key())) {
                throw new IllegalArgumentException("Duplicate team");
            }
        }
        groups = List.copyOf(groups);
        Set<UUID> groupIds = new HashSet<>();
        names.clear();
        for (Estate estate : groups) {
            if (!groupIds.add(estate.id) || !names.add(DomainNames.normalize(estate.name))) { throw new IllegalArgumentException("Duplicate group"); }
        }
        Set<String> targets = new HashSet<>();
        for (Binding binding : bindings) {
            if (!targets.add(binding.key()) || binding.group != null && !groupIds.contains(binding.group) || binding.source().startsWith("team:") && !identities.contains(binding.source())) {
                throw new IllegalArgumentException("Invalid team binding");
            }
        }
        if (groups.size() > 64 || teams.size() > 64 || bindings.size() > 1024 || powers.size() > 2048) { throw new IllegalArgumentException("Authorization limit exceeded"); }
    }

    public static String personal(Domain domain, Member member) {
        return member.domain() + ":" + member.player() + ":" + member.joinedAt().toEpochMilli() + ":" + domain.ownerSince().toEpochMilli();
    }

    public Authority retire(Domain domain, java.util.Collection<Member> previous, @Nullable Map<UUID, Member> retained) {
        var updated = new HashMap<>(powers);
        for (Member member : previous) {
            Member remaining = retained == null ? null : retained.get(member.player());
            if (remaining == null || !remaining.joinedAt().equals(member.joinedAt())) { updated.remove(personal(domain, member)); }
        }
        var kept = retained != null ? bindings : bindings.stream().filter(binding -> !domain.id().equals(binding.domain())).toList();
        var remaining = retained != null ? groups : groups.stream().map(group -> group.retire(domain)).toList();
        return kept.size() == bindings.size() && updated.size() == powers.size() && remaining.equals(groups)
                ? this : new Authority(updated, delegable, teams, kept, remaining);
    }

    public Authority restrictedTo(Set<Plot> included) {
        var retained = new ArrayList<Estate>();
        var ids = new HashSet<UUID>();
        for (Estate group : groups) {
            var plots = new HashSet<>(group.plots);
            plots.retainAll(included);
            if (!plots.isEmpty()) {
                retained.add(new Estate(group.id, group.name, group.version, plots));
                ids.add(group.id);
            }
        }
        var grants = bindings.stream().filter(binding -> binding.group == null
                ? included.contains(new Plot(Objects.requireNonNull(binding.domain), binding.ownerSince)) : ids.contains(binding.group)).toList();
        var sources = grants.stream().map(Binding::source).collect(Collectors.toSet());
        var roster = teams.stream().filter(team -> sources.contains(team.key())).toList();
        var domains = included.stream().map(plot -> plot.id.toString()).collect(Collectors.toSet());
        var rules = new HashMap<>(powers);
        rules.keySet().removeIf(key -> key.contains(":") && !domains.contains(key.substring(0, key.indexOf(':'))));
        return new Authority(rules, delegable, roster, grants, retained);
    }

    public Authority power(String target, Management key, TriState value) {
        var updated = new HashMap<>(powers);
        var rules = new HashMap<>(powers.getOrDefault(target, Map.of()));
        if (value == TriState.INHERIT) { rules.remove(key); } else { rules.put(key, value == TriState.ALLOW); }
        if (rules.isEmpty()) { updated.remove(target); } else { updated.put(target, rules); }
        return new Authority(updated, delegable, teams, bindings, groups);
    }

    public Authority delegate(RoleId role, boolean enabled) {
        var updated = new HashSet<>(delegable);
        if (enabled) { updated.add(role.value()); } else { updated.remove(role.value()); }
        return new Authority(powers, updated, teams, bindings, groups);
    }

    public Authority without(RoleId role) {
        var updated = new HashMap<>(powers);
        updated.remove(role.value());
        return new Authority(updated, delegate(role, false).delegable, teams,
                bindings.stream().filter(binding -> !role.equals(binding.role)).toList(), groups);
    }

    public @Nullable Team team(String name) {
        return teams.stream().filter(team -> team.name.equalsIgnoreCase(name) || team.key().equals(name)).findFirst().orElse(null);
    }

    public boolean teamNameTaken(String name, @Nullable UUID except) {
        String normalized = DomainNames.normalize(name);
        return teams.stream().anyMatch(team -> !team.id.equals(except) && (team.name.equalsIgnoreCase(name)
                || DomainNames.normalize(team.name).equals(normalized)));
    }

    public boolean groupNameTaken(String name, @Nullable UUID except) {
        String normalized = DomainNames.normalize(name);
        return groups.stream().anyMatch(group -> !group.id.equals(except) && DomainNames.normalize(group.name).equals(normalized));
    }

    public Authority update(Team team, boolean remove) {
        var result = new ArrayList<>(teams);
        result.removeIf(old -> old.id.equals(team.id));
        if (!remove) {
            if (teamNameTaken(team.name, team.id)) { throw new IllegalArgumentException("Duplicate team"); }
            result.add(team);
        }
        return new Authority(powers, delegable, result, remove
                ? bindings.stream().filter(binding -> !binding.source.equals(team.key())).toList() : bindings, groups);
    }

    public Estate group(UUID id) {
        return groups.stream().filter(estate -> estate.id.equals(id)).findFirst().orElseThrow(IllegalArgumentException::new);
    }

    public Set<UUID> groupsOf(Plot plot) {
        return groups.stream().filter(group -> group.plots.contains(plot)).map(Estate::id).collect(Collectors.toUnmodifiableSet());
    }

    public Authority withGroups(Plot plot, Set<UUID> selected) {
        var unmatched = new HashSet<>(selected);
        var changed = new ArrayList<Estate>(groups.size());
        for (Estate group : groups) {
            boolean included = unmatched.remove(group.id);
            if (included == group.plots.contains(plot)) {
                changed.add(group);
            } else {
                var plots = new HashSet<>(group.plots);
                if (included) { plots.add(plot); } else { plots.remove(plot); }
                changed.add(new Estate(group.id, group.name, group.version + 1, plots));
            }
        }
        if (!unmatched.isEmpty()) { throw new IllegalArgumentException("Unknown domain group"); }
        return new Authority(powers, delegable, teams, bindings, changed);
    }

    public Authority update(Estate estate, boolean remove) {
        var result = new ArrayList<>(groups);
        if (remove || estate.version > 1) {
            Estate previous = group(estate.id);
            if (previous.version != (remove ? estate.version : estate.version - 1)) { throw new IllegalArgumentException("Stale group"); }
            result.remove(previous);
        }
        if (!remove) { result.add(estate); }
        return new Authority(powers, delegable, teams, remove
                ? bindings.stream().filter(binding -> !estate.id.equals(binding.group)).toList() : bindings, result);
    }

    public Authority bind(Domain domain, String source, @Nullable RoleId role) {
        if (role != null) { return grant(List.of(Binding.at(domain, source, role, null, Long.MAX_VALUE))); }
        return new Authority(powers, delegable, teams, bindings.stream().filter(binding -> !domain.id().equals(binding.domain)
                || !source.equals(binding.source) || binding.flag != null).toList(), groups);
    }

    public Authority grant(List<Binding> changes) {
        var updated = new java.util.LinkedHashMap<String, Binding>();
        long now = System.currentTimeMillis();
        for (Binding binding : bindings) { if (binding.until > now) { updated.put(binding.key(), binding); } }
        for (Binding binding : changes) { updated.put(binding.key(), binding); }
        return new Authority(powers, delegable, teams, List.copyOf(updated.values()), groups);
    }

    public Authority withoutFlags(Set<FlagKey> removed) {
        var retained = bindings.stream().filter(binding -> binding.flag == null || !removed.contains(binding.flag)).toList();
        return retained.size() == bindings.size() ? this : new Authority(powers, delegable, teams, retained, groups);
    }

    public Authority revoke(Binding binding) {
        var result = new ArrayList<>(bindings);
        if (!result.remove(binding)) { throw new IllegalArgumentException("Stale grant"); }
        return new Authority(powers, delegable, teams, result, groups);
    }
}
