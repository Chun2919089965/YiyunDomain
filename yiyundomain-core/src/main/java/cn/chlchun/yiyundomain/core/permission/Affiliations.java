package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.flag.Bits;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.flag.ResolvedRules;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record Affiliations(FlagTable flags, Set<UUID> excluded, List<Layer> layers) {
    record Layer(DomainId domain, Authority.Binding binding, Authority.@Nullable Team team, @Nullable UUID player, ResolvedRules rules) { }

    static @Nullable Affiliations compile(DomainGraph graph, Chain chain, FlagTable flags) {
        return compile(graph, chain, flags, null);
    }

    static @Nullable Affiliations compile(DomainGraph graph, Chain chain, FlagTable flags, Authority.@Nullable Binding omitted) {
        List<Layer> layers = new ArrayList<>();
        for (Domain level : chain.memberLevels()) {
            if (graph.isLeased(level.id())) { break; }
            var book = graph.book(level.owner());
            if (book == null || book.authority().bindings().isEmpty()) { continue; }
            var plot = Authority.Plot.of(level);
            var groups = new HashSet<UUID>();
            for (var group : book.authority().groups()) { if (group.plots().contains(plot)) { groups.add(group.id()); } }
            var teams = new HashMap<String, Authority.Team>();
            for (var team : book.authority().teams()) { teams.put(team.key(), team); }
            var resolved = new HashMap<RuleSet, ResolvedRules>();
            for (var binding : book.authority().bindings()) {
                if (binding.equals(omitted) || (binding.group() == null ? !binding.applies(level) : !groups.contains(binding.group()))) { continue; }
                var role = book.find(binding.role());
                RuleSet rules;
                if (binding.flag() != null) {
                    int index = flags.id(binding.flag());
                    if (index < 0 || flags.isCategory(index) || flags.kind(index) != FlagKind.PRIVILEGE || flags.spec(index).grant()) { continue; }
                    rules = RuleSet.EMPTY.with(binding.flag(), TriState.ALLOW);
                } else if (role != null) { rules = role.rules(); } else { continue; }
                var team = teams.get(binding.source());
                if (team == null && binding.source().startsWith("team:")) { continue; }
                UUID player = binding.priority() == 0 ? UUID.fromString(binding.source().substring(7)) : null;
                layers.add(new Layer(level.id(), binding, team, player, resolved.computeIfAbsent(rules, flags::resolve)));
            }
        }
        if (layers.isEmpty()) { return null; }
        layers.sort(java.util.Comparator.comparingInt(layer -> layer.binding.priority()));
        return new Affiliations(flags, chain.lockedOwners(), List.copyOf(layers));
    }

    @Nullable Layer match(UUID player, int flag) { return match(player, flag, null); }

    @Nullable Layer match(UUID player, int flag, @Nullable List<String> details) {
        return match(player, flag, details, null);
    }

    @Nullable Layer match(UUID player, int flag, @Nullable List<String> details, @Nullable List<Layer> candidates) {
        if (excluded.contains(player) || flags.isDisabled(flag) || flags.forced(flag) != null || flags.spec(flag).grant()) { return null; }
        Layer allowed = null;
        Layer denied = null;
        long now = System.currentTimeMillis();
        int best = Integer.MAX_VALUE;
        var identities = layers.getLast().binding.priority() == 2 ? flags.identities().sample(player) : java.util.Map.<String, Boolean>of();
        for (int index = 0; index < layers.size(); index++) {
            Layer layer = layers.get(index);
            int priority = layer.binding.priority();
            if (priority > best && candidates == null) { break; }
            if (layer.binding.until() <= now) { continue; }
            boolean deny = Bits.test(layer.rules.deny(), flag);
            if (!deny && !Bits.test(layer.rules.allow(), flag)) { continue; }
            boolean unknown = false;
            if (layer.player != null) {
                if (!player.equals(layer.player)) { continue; }
            } else if (layer.team != null) {
                Long until = layer.team.members().get(player);
                if (until == null || until <= now) { continue; }
            } else {
                Boolean includes = identities.get(layer.binding.source());
                if (includes == null ? !deny : !includes) { continue; }
                unknown = includes == null;
            }
            if (candidates != null) { candidates.add(layer); }
            if (priority > best) { continue; }
            best = priority;
            if (details != null && details.size() < 32) {
                String source = layer.team == null ? layer.binding.source() : layer.team.name() + " (" + layer.team.key() + ")";
                details.add((deny ? "DENY " : "ALLOW ") + source + " → " + (layer.binding.role() == null ? layer.binding.flag() : layer.binding.role())
                        + (layer.binding.group() == null ? "" : " @group:" + layer.binding.group()) + (unknown ? " [unavailable]" : ""));
            }
            if (deny) {
                if (details == null && candidates == null) { return layer; }
                if (denied == null) { denied = layer; }
                continue;
            }
            if (allowed == null) { allowed = layer; }
        }
        return denied == null ? allowed : denied;
    }
}
