package cn.chlchun.yiyundomain.paper.placeholder;

import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;

final class QuotaValues {
    static final Set<String> KEYS = Set.of("owned", "owned_limit", "owned_remaining", "owned_percent", "area", "area_limit",
            "area_remaining", "area_percent");

    private QuotaValues() {
    }

    static Component value(String key, LimitProfile limits, Supplier<DomainRules.Usage> usage, String unlimited) {
        boolean area = key.startsWith("area");
        long max = area ? limits.areaBudget() : limits.maxDomains();
        boolean infinite = max == (area ? Long.MAX_VALUE : Integer.MAX_VALUE);
        if (key.endsWith("_limit")) { return infinite ? Component.text(unlimited) : Component.text(max); }
        DomainRules.Usage used = usage.get();
        long count = area ? used.area() : used.count();
        if (key.endsWith("_remaining")) {
            if (!area && limits.maxDomainsInWorld() != Integer.MAX_VALUE) {
                return Component.text(Math.max(0, used.slots(limits).left()));
            }
            return infinite ? Component.text(unlimited) : Component.text(Math.max(0, max - count));
        }
        if (key.endsWith("_percent")) {
            if (infinite) { return Component.text(0); }
            if (max == 0) { return Component.text(100); }
            return Component.text(BigDecimal.valueOf(count).movePointRight(2).divide(BigDecimal.valueOf(max), 1, RoundingMode.HALF_UP)
                    .stripTrailingZeros().toPlainString());
        }
        return Component.text(count);
    }
}
