package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record LeaseQuote(Instant from, Instant until, Money amount, int periods) {
    public static @Nullable LeaseQuote calculate(Rental rental, Instant now, int periods) {
        return calculate(rental, now, periods, false);
    }

    static @Nullable LeaseQuote automatic(Rental rental, Instant now) {
        Lease lease = rental.lease();
        if (lease == null || !lease.autoRenew() || !rental.autoRenewAllowed() || now.isBefore(lease.expiresAt())) {
            return null;
        }
        return calculate(rental, now, 1, true);
    }

    private static @Nullable LeaseQuote calculate(Rental rental, Instant now, int periods, boolean automatic) {
        Lease lease = rental.lease();
        if (periods < 1 || periods > rental.maxPeriods()) {
            return null;
        }
        Instant from = now;
        if (lease == null) {
            if (periods < rental.plan().minimum() || rental.expired(now)) {
                return null;
            }
        } else {
            if (!rental.plan().renewable() || lease.moveOutUntil() != null
                    || !now.isBefore(lease.expiresAt()) && lease.graceUntil() == null && !automatic
                    || lease.graceUntil() != null && !now.isBefore(lease.graceUntil())) {
                return null;
            }
            if (lease.expiresAt().plus(rental.period()).isAfter(now)) {
                from = lease.expiresAt();
            }
        }
        Instant until = from.plus(rental.period().multipliedBy(periods));
        Instant limit = rental.plan().endsAt(lease == null ? now : lease.startedAt(), rental.period());
        if (!until.isAfter(now) || limit != null && until.isAfter(limit)
                || until.isAfter(now.plus(rental.period().multipliedBy(rental.maxPeriods())))) {
            return null;
        }
        Money amount = rental.price().times(periods);
        return new LeaseQuote(from, until, lease == null ? amount.plus(rental.plan().deposit()) : amount, periods);
    }
}
