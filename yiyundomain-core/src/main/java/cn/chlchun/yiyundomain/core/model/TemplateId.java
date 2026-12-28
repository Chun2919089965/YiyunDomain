/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.core.id.UuidV7;
import java.util.Objects;
import java.util.UUID;

/// 权限模板标识。
public record TemplateId(UUID value) {

    public TemplateId {
        Objects.requireNonNull(value, "value");
    }

    public static TemplateId random() {
        return new TemplateId(UuidV7.next());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
