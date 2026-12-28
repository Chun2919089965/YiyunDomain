/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.flag;

/// 规则的取值。`INHERIT` 表示这一层没有设置，由下一层决定（身份、访客、父领地、世界默认……）。
public enum TriState {
    ALLOW,
    DENY,
    INHERIT;

    public static TriState of(boolean allowed) {
        return allowed ? ALLOW : DENY;
    }

    public boolean isSet() {
        return this != INHERIT;
    }
}
