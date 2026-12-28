/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.util.Objects;
import java.util.regex.Pattern;

/// 服务器标识，即该服在 Velocity 配置里的名字。
public record ServerId(String value) {

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_.-]{1,64}");

    public ServerId {
        Objects.requireNonNull(value, "value");
        if (!VALID.matcher(value).matches()) {
            throw new IllegalArgumentException("非法的服务器标识: " + value);
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
