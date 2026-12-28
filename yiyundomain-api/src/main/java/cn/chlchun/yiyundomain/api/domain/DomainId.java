/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.domain;

import java.util.Objects;
import java.util.UUID;

/// 领地的全网唯一标识。
///
/// 内部是一个 UUIDv7：按时间有序，多台服务器各自生成也不会冲突，不依赖数据库自增。
///
/// @param value UUID 值
public record DomainId(UUID value) implements Comparable<DomainId> {

    public DomainId {
        Objects.requireNonNull(value, "value");
    }

    public static DomainId of(UUID value) {
        return new DomainId(value);
    }

    /// 从标准 UUID 字符串解析。
    ///
    /// @throws IllegalArgumentException 字符串不是合法的 UUID
    public static DomainId parse(String text) {
        return new DomainId(UUID.fromString(text));
    }

    @Override
    public int compareTo(DomainId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
