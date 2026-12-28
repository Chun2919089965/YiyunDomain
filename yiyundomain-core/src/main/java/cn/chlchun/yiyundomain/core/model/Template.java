/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.util.Objects;
import java.util.UUID;

/// 玩家自定义的权限模板。模板只包含规则。
public record Template(TemplateId id, UUID owner, String name, RuleSet rules) {

    public Template {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(rules, "rules");
    }
}
