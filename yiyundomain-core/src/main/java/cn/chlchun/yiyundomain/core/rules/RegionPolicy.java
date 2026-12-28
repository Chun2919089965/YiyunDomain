package cn.chlchun.yiyundomain.core.rules;

import cn.chlchun.yiyundomain.api.domain.DomainShape;

public record RegionPolicy(int perDomain, int perChild, int perOwner, Connectivity connectivity, int gap) {
    public enum Connectivity { CONNECTED, NEARBY, UNRESTRICTED }
    public static final RegionPolicy DEFAULT = new RegionPolicy(8, 4, 64, Connectivity.CONNECTED, 16);

    public RegionPolicy {
        if (perDomain < 1 || perChild < 1 || perDomain > DomainShape.MAX_REGIONS || perChild > DomainShape.MAX_REGIONS
                || perOwner < 1 || gap < 0 || gap > 65536 || connectivity == null) {
            throw new IllegalArgumentException("Invalid region policy");
        }
    }

    public boolean allows(DomainShape shape) {
        return switch (connectivity) {
            case CONNECTED -> shape.connected();
            case NEARBY -> shape.connected(gap);
            case UNRESTRICTED -> true;
        };
    }
}
