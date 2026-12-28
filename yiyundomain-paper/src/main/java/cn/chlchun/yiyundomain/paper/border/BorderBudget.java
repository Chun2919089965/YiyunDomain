package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.paper.config.BorderConfig;

final class BorderBudget {
    static final class Global {
        private long second = Long.MIN_VALUE;
        private int used;

        synchronized int reserve(long window, int limit, int amount) {
            if (window < second) {
                return 0;
            }
            if (window != second) {
                second = window;
                used = 0;
            }
            int granted = Math.clamp(limit - used, 0, amount);
            used += granted;
            return granted;
        }

        synchronized void refund(long window, int amount) {
            if (window == second) {
                used -= amount;
            }
        }
    }

    private long second = Long.MIN_VALUE;
    private int used;
    private int left;
    private int reserved;
    private int globalLimit;
    private int fairShare;
    private Global global;
    int sent;
    int dropped;
    int fallback;

    void begin(BorderConfig.Network network, Global shared, long nanos) {
        long window = Math.floorDiv(nanos, 1_000_000_000L);
        if (window != second) {
            second = window;
            used = 0;
        }
        BorderConfig.PerPlayer personal = network.perPlayer();
        fairShare = personal.enabled() ? Math.ceilDiv(personal.particlesPerSecond(), 20 / BorderCues.STEP_TICKS) : Integer.MAX_VALUE;
        left = personal.enabled() ? Math.min(personal.particlesPerRefresh(), personal.particlesPerSecond() - used) : Integer.MAX_VALUE;
        global = shared;
        globalLimit = network.global().enabled() ? network.global().particlesPerSecond() : 0;
        sent = dropped = fallback = 0;
    }

    boolean take() {
        if (left > 0 && globalLimit != 0 && reserved == 0) {
            reserved = global.reserve(second, globalLimit, Math.min(16, left));
            if (reserved == 0) {
                left = 0;
            }
        }
        if (left <= 0) {
            dropped++;
            return false;
        }
        if (reserved > 0) {
            reserved--;
        }
        left--;
        used++;
        sent++;
        return true;
    }

    void preserveOutline() {
        if (fallback > 0) {
            left = Math.min(left, Math.max(0, fairShare - sent));
        }
    }

    void finish() {
        if (reserved > 0) {
            global.refund(second, reserved);
            reserved = 0;
        }
    }
}
