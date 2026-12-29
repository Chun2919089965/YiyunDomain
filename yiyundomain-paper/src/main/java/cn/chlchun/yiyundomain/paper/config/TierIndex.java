package cn.chlchun.yiyundomain.paper.config;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

public final class TierIndex {
    private final List<Tier> ordered;
    private final Map<String, Tier> byName;

    public TierIndex(List<Tier> tiers) {
        ordered = List.copyOf(tiers);
        byName = ordered.stream().collect(Collectors.toUnmodifiableMap(Tier::name, Function.identity()));
    }

    public List<Tier> ordered() {
        return ordered;
    }

    public Tier named(@Nullable String name) {
        return name == null ? ordered.getLast() : byName.getOrDefault(Limits.id(name), ordered.getLast());
    }

    public boolean contains(String name) {
        return byName.containsKey(Limits.id(name));
    }

    public Tier match(Predicate<String> hasPermission) {
        for (int position = 0; position < ordered.size(); position++) {
            Tier tier = ordered.get(position);
            List<String> permissions = tier.permissions();
            if (permissions.isEmpty()) {
                return tier;
            }
            for (int index = 0; index < permissions.size(); index++) {
                if (hasPermission.test(permissions.get(index))) {
                    return tier;
                }
            }
        }
        return ordered.getLast();
    }
}
