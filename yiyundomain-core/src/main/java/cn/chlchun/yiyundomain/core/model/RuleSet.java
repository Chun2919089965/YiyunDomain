/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/// 一组三态规则：只保存明确设置为允许或拒绝的 flag，"继承"不占位置。
///
/// 不可变。未注册的 flag 键（例如附属已卸载）也原样保留，不会丢失。
public final class RuleSet {

    public static final RuleSet EMPTY = new RuleSet(Map.of());

    private final Map<FlagKey, TriState> values;

    private RuleSet(Map<FlagKey, TriState> values) {
        this.values = values;
    }

    /// 从映射构造；值为 [TriState#INHERIT] 的条目会被丢弃。
    public static RuleSet of(Map<FlagKey, TriState> values) {
        Map<FlagKey, TriState> filtered = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (value.isSet()) {
                filtered.put(Objects.requireNonNull(key), value);
            }
        });
        return filtered.isEmpty() ? EMPTY : new RuleSet(Map.copyOf(filtered));
    }

    public static Builder builder() {
        return new Builder();
    }

    public TriState get(FlagKey key) {
        return values.getOrDefault(key, TriState.INHERIT);
    }

    public RuleSet with(FlagKey key, TriState value) {
        Map<FlagKey, TriState> copy = new LinkedHashMap<>(values);
        if (value.isSet()) {
            copy.put(key, value);
        } else {
            copy.remove(key);
        }
        return of(copy);
    }

    /// 所有明确设置的规则（不包含"继承"）。
    public Map<FlagKey, TriState> values() {
        return values;
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public int size() {
        return values.size();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RuleSet other && values.equals(other.values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }

    @Override
    public String toString() {
        return "RuleSet" + new TreeMap<>(values);
    }

    /// [RuleSet] 的构建器。
    public static final class Builder {
        private final Map<FlagKey, TriState> values = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder allow(FlagKey key) {
            values.put(key, TriState.ALLOW);
            return this;
        }

        public Builder deny(FlagKey key) {
            values.put(key, TriState.DENY);
            return this;
        }

        public Builder set(FlagKey key, TriState value) {
            values.put(key, value);
            return this;
        }

        public RuleSet build() {
            return of(values);
        }
    }
}
