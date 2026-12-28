/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.core.id.UuidV7;
import java.util.Objects;

/// 身份的标识，在一名玩家的 [RoleBook] 里唯一。自带的身份用固定的标识，例如 `builder`。
public record RoleId(String value) {

    public static final int MAX_LENGTH = 64;
    /// 访客：没有身份。不会出现在 [RoleBook] 里，只用来表示"新成员没有身份"。
    public static final RoleId VISITOR = new RoleId("visitor");

    public RoleId {
        Objects.requireNonNull(value, "value");
        if (value.isEmpty() || value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("身份标识的长度不对: " + value.length());
        }
    }

    public static RoleId random() {
        return new RoleId(UuidV7.next().toString());
    }

    @Override
    public String toString() {
        return value;
    }
}
