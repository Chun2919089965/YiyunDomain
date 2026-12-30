package cn.chlchun.yiyundomain.core.permission;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public final class ExternalIdentities {
    private record Sample(Map<String, Boolean> values, long at) { }
    private final Map<UUID, Sample> players = new ConcurrentHashMap<>();

    public void publish(UUID player, Map<String, Boolean> values) {
        players.put(player, new Sample(Map.copyOf(values), System.nanoTime()));
    }

    public void remove(UUID player) { players.remove(player); }

    Map<String, Boolean> sample(UUID player) {
        Sample sample = players.get(player);
        return sample == null || System.nanoTime() - sample.at() > TimeUnit.SECONDS.toNanos(2)
                ? Map.of() : sample.values();
    }
}
