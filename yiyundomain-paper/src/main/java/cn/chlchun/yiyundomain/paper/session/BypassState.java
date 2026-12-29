package cn.chlchun.yiyundomain.paper.session;

import java.util.concurrent.TimeUnit;

final class BypassState {
    private static final long MAX_AGE = TimeUnit.MILLISECONDS.toNanos(500);
    private volatile boolean enabled;
    private volatile long verified;

    boolean enabled() { return enabled; }

    boolean valid(long now) {
        return enabled && now - verified < MAX_AGE;
    }

    void set(boolean requested, boolean authorized, long now) {
        if (requested && authorized) {
            verified = now;
            enabled = true;
        } else {
            enabled = false;
        }
    }
}
