package cn.chlchun.yiyundomain.api.flag;

import java.util.Objects;

public record FlagCategory(String id, String name, String icon, int order) {
    public FlagCategory {
        if (!id.matches("[a-z0-9_-]{1,40}") || id.equals("other")) {
            throw new IllegalArgumentException("非法分类标识: " + id);
        }
        Objects.requireNonNull(name);
        Objects.requireNonNull(icon);
    }
}
