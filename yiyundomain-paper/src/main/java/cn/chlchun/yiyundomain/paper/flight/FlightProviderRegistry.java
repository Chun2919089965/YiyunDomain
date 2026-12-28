package cn.chlchun.yiyundomain.paper.flight;

import cn.chlchun.yiyundomain.api.Registration;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bukkit.entity.Player;
import org.slf4j.Logger;

final class FlightProviderRegistry {
    private final Map<String, Predicate<Player>> providers = new ConcurrentHashMap<>();
    private final Set<String> failed = ConcurrentHashMap.newKeySet();
    private final Runnable changed;
    private final Logger logger;

    FlightProviderRegistry(Runnable changed, Logger logger) {
        this.changed = changed;
        this.logger = logger;
    }

    Registration register(String key, Predicate<Player> provider) {
        Objects.requireNonNull(provider);
        Predicate<Player> entry = provider::test;
        if (providers.putIfAbsent(key, entry) != null) {
            throw new IllegalArgumentException("重复的飞行来源: " + key);
        }
        changed.run();
        return () -> {
            if (providers.remove(key, entry)) {
                failed.remove(key);
                changed.run();
            }
        };
    }

    Set<String> active(Player player) {
        if (providers.isEmpty()) { return Set.of(); }
        Set<String> active = new HashSet<>();
        providers.forEach((key, provider) -> {
            try {
                if (provider.test(player) && providers.get(key) == provider) { active.add(key); }
                failed.remove(key);
            } catch (RuntimeException | LinkageError failure) {
                if (failed.add(key)) { logger.warn("飞行来源 {} 查询失败，暂停其授飞", key, failure); }
            }
        });
        return Set.copyOf(active);
    }
}
