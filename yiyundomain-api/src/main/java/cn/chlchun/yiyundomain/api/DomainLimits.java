package cn.chlchun.yiyundomain.api;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public interface DomainLimits {
    record Limit(long maximum) {
        public Limit {
            if (maximum < -1) { throw new IllegalArgumentException("无限制请使用 -1"); }
        }
        public boolean isUnlimited() { return maximum == -1; }
        public boolean allows(long used) { return used >= 0 && (isUnlimited() || used <= maximum); }
        public long remaining(long used) {
            if (used < 0) { throw new IllegalArgumentException("已用数量不能为负"); }
            return isUnlimited() ? Long.MAX_VALUE : Math.max(0, maximum - used);
        }
    }

    record Range(int minimum, Limit maximum) {}
    record Profile(String name, Map<String, String> sources, Range width, Range height, Range depth,
                   int minY, int maxY, Limit maxNesting, Limit maxSubdomains, Limit maxDomains,
                   Limit maxInWorld, Limit maxArea, Limit maxMembers, Limit maxRoles, String scope,
                   boolean countSubdomains, int minDistance, BigDecimal claimRate, BigDecimal feeRate,
                   BigDecimal upkeepRate, BigDecimal teleportPrice) {
        public Profile { sources = Map.copyOf(sources); }
    }
    record Usage(long domains, long inWorld, long area, int active) {}

    Profile resolve(UUID player, UUID world);
    Usage usage(UUID player, UUID world);
}
