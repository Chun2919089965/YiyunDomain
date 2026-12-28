package cn.chlchun.yiyundomain.api.domain;

import java.util.Objects;

public record RegionView(int id, String name, Cuboid bounds) {
    public RegionView {
        Objects.requireNonNull(bounds);
        name = name.strip();
        if (id < 1 || name.length() > 64 || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid region identity");
        }
    }
}
