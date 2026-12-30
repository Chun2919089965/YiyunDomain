package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

public final class AccessTrace {
    private final ConcurrentHashMap<UUID, Watch> active = new ConcurrentHashMap<>();
    private static final class Watch {
        final @Nullable UUID player;
        final @Nullable DomainId domain;
        final boolean environment;
        final long until;
        final ArrayDeque<String> entries = new ArrayDeque<>();
        private long second;
        private int accepted;

        Watch(@Nullable UUID player, @Nullable DomainId domain, boolean environment, long until) {
            this.player = player;
            this.domain = domain;
            this.environment = environment;
            this.until = until;
        }
    }

    public synchronized boolean start(UUID viewer, @Nullable UUID player, @Nullable DomainId domain, boolean environment, int seconds) {
        active.values().removeIf(watch -> watch.until < System.currentTimeMillis() - 60_000);
        if (seconds < 1 || seconds > 120 || active.size() >= 16 && !active.containsKey(viewer)) { return false; }
        active.put(viewer, new Watch(player, domain, environment, System.currentTimeMillis() + seconds * 1000L));
        return true;
    }
    public List<String> results(UUID viewer, boolean stop) {
        Watch watch = stop ? active.remove(viewer) : active.get(viewer);
        if (watch == null || watch.until < System.currentTimeMillis() - 60_000) { return List.of(); }
        synchronized (watch) { return List.copyOf(watch.entries); }
    }
    void record(DomainSnapshot snapshot, @Nullable UUID player, UUID world, int east, int height, int south,
                int flag, String outcome) {
        if (active.isEmpty()) { return; }
        long now = System.currentTimeMillis();
        for (var entry : active.entrySet()) {
            var watch = entry.getValue();
            if (watch.until < now) {
                if (watch.until < now - 60_000) { active.remove(entry.getKey(), watch); }
                continue;
            }
            if (watch.environment && player != null || watch.player != null && !watch.player.equals(player)) { continue; }
            var domain = snapshot.at(world, east, height, south);
            if (watch.domain != null && (domain == null || !watch.domain.equals(domain.id()))) { continue; }
            synchronized (watch) {
                if (watch.second != now / 1000) {
                    watch.second = now / 1000;
                    watch.accepted = 0;
                }
                if (watch.accepted >= 12) { continue; }
                String line = watch.second + " · " + (player == null ? "ENV" : player) + " · " + (domain == null ? "-" : domain.name())
                        + " · " + world + ":" + east + "," + height + "," + south + " · " + snapshot.flags().key(flag) + " · " + outcome;
                if (line.equals(watch.entries.peekLast())) { continue; }
                watch.accepted++;
                if (watch.entries.size() >= 48) { watch.entries.removeFirst(); }
                watch.entries.addLast(line);
            }
        }
    }
}
