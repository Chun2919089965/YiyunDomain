package cn.chlchun.yiyundomain.core.model;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

public record RenewalLimit(@Nullable Money remaining, Money reserve) {
    public static final RenewalLimit UNLIMITED = new RenewalLimit(null, Money.ZERO);

    public RenewalLimit {
        Objects.requireNonNull(reserve).minorUnits();
        if (remaining != null) {
            remaining.minorUnits();
        }
    }

    public boolean covers(Money price) {
        return remaining == null || remaining.compareTo(price) >= 0;
    }

    public RenewalLimit paid(Money price) {
        return remaining == null ? this : new RenewalLimit(remaining.minus(price), reserve);
    }
}
