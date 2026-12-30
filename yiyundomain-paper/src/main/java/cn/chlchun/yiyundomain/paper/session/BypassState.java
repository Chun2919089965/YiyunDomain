package cn.chlchun.yiyundomain.paper.session;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;

final class BypassState {
    private static final long MAX_AGE = TimeUnit.MILLISECONDS.toNanos(500);
    record Grant(Set<String> categories, @Nullable UUID world, @Nullable DomainId domain, long until) {
        Grant { categories = Set.copyOf(categories); }
        boolean covers(String category, UUID at, @Nullable DomainId target) {
            return categories.contains(category) && (world == null || world.equals(at)) && (domain == null || domain.equals(target));
        }
    }
    private volatile @Nullable Grant grant;
    private volatile long verified;
    private final java.util.Map<String, Long> audit = new java.util.HashMap<>();

    boolean enabled() { return grant != null; }
    @Nullable Grant grant() { return grant; }
    boolean valid(long now) {
        Grant current = grant;
        return current != null && now - verified < MAX_AGE && System.currentTimeMillis() < current.until();
    }
    void enable(Grant value, long now) {
        verified = now;
        grant = value;
    }
    void set(boolean requested, boolean authorized, long now) {
        if (!requested || !authorized) { grant = null; return; }
        if (grant == null) { enable(new Grant(AccessSettings.CATEGORIES, null, null, System.currentTimeMillis() + 900_000), now); }
        else { verified = now; }
    }
    synchronized boolean audit(String category) {
        long now = System.nanoTime();
        Long last = audit.get(category);
        if (last != null && now - last < TimeUnit.SECONDS.toNanos(5)) { return false; }
        audit.put(category, now);
        return true;
    }
}
