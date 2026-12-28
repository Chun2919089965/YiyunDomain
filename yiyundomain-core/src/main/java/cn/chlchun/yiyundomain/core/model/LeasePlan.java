package cn.chlchun.yiyundomain.core.model;

import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record LeasePlan(int minimum, int maxContractPeriods, @Nullable Instant stopAt, boolean renewable,
                        Duration grace, Duration moveOut, boolean refundOnQuit, Money deposit,
                        Money compensation, boolean reclaimAllowed) {
    public LeasePlan(int minimum, int maxContractPeriods, @Nullable Instant stopAt, boolean renewable,
                     Duration grace, Duration moveOut, boolean refundOnQuit) {
        this(minimum, maxContractPeriods, stopAt, renewable, grace, moveOut, refundOnQuit, Money.ZERO, Money.ZERO, true);
    }

    public static final LeasePlan DEFAULT = new LeasePlan(1, 0, null, true, Duration.ZERO, Duration.ZERO, false);

    public LeasePlan {
        deposit.minorUnits();
        compensation.minorUnits();
        if (minimum < 1 || maxContractPeriods < 0 || maxContractPeriods > 100000
                || maxContractPeriods > 0 && minimum > maxContractPeriods
                || !valid(grace) || !valid(moveOut)) {
            throw new IllegalArgumentException("无效租赁期限");
        }
        if (stopAt != null) {
            stopAt = Instant.ofEpochMilli(stopAt.toEpochMilli());
        }
    }

    private static boolean valid(Duration duration) {
        return !duration.isNegative() && duration.getNano() == 0 && duration.compareTo(Duration.ofDays(3650)) <= 0;
    }

    public @Nullable Instant endsAt(Instant start, Duration period) {
        if (maxContractPeriods == 0) {
            return stopAt;
        }
        Instant limit = start.plus(period.multipliedBy(maxContractPeriods));
        return stopAt == null || limit.isBefore(stopAt) ? limit : stopAt;
    }
}
