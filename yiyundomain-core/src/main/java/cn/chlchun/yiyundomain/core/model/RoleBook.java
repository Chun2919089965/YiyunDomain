/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/// 一名玩家的全部身份，用在他名下的每一块领地。没有改过的玩家使用自带的身份，不保存。
///
/// @param version  每次修改加 1；0 表示没有保存过
/// @param newcomer 新成员的身份；`null` 表示按服务器的设置，[RoleId#VISITOR] 表示没有身份
/// @param roles    按显示顺序
public record RoleBook(UUID owner, long version, @Nullable RoleId newcomer, List<MemberRole> roles, Authority authority) {

    public RoleBook(UUID owner, long version, @Nullable RoleId newcomer, List<MemberRole> roles) {
        this(owner, version, newcomer, roles, Authority.EMPTY);
    }

    public RoleBook withAuthority(Authority changed) {
        return new RoleBook(owner, version, newcomer, roles, changed);
    }

    public RoleBook {
        Objects.requireNonNull(authority, "authority");
        Objects.requireNonNull(owner, "owner");
        roles = List.copyOf(roles);
        Set<RoleId> ids = new HashSet<>();
        for (MemberRole role : roles) {
            if (role.id().equals(RoleId.VISITOR) || !ids.add(role.id())) {
                throw new IllegalArgumentException("身份标识重复或不能使用: " + role.id());
            }
        }
    }

    public @Nullable MemberRole find(@Nullable RoleId id) {
        if (id != null) {
            for (MemberRole role : roles) {
                if (role.id().equals(id)) {
                    return role;
                }
            }
        }
        return null;
    }

    /// 按名称查找，不区分大小写。
    public @Nullable MemberRole byName(String name) {
        String key = DomainNames.normalize(name);
        return roles.stream().filter(role -> DomainNames.normalize(role.name()).equals(key)).findFirst().orElse(null);
    }

    /// 还没有用过的名称：重名时加上编号。
    public String unusedName(String name) {
        String candidate = name;
        for (int i = 2; byName(candidate) != null; i++) {
            candidate = name + "-" + i;
        }
        return candidate;
    }

    /// 加在最后；标识已经存在时替换原来的。
    public RoleBook with(MemberRole role) {
        List<MemberRole> copy = new ArrayList<>(roles);
        for (int i = 0; i < copy.size(); i++) {
            if (copy.get(i).id().equals(role.id())) {
                copy.set(i, role);
                return withRoles(copy);
            }
        }
        copy.add(role);
        return withRoles(copy);
    }

    /// 删除一个身份。它是新成员的身份时，新成员改为没有身份。
    public RoleBook without(RoleId id) {
        RoleBook rest = withRoles(roles.stream().filter(role -> !role.id().equals(id)).toList()).withAuthority(authority.without(id));
        return id.equals(newcomer) ? rest.withNewcomer(RoleId.VISITOR) : rest;
    }

    public RoleBook withRoles(List<MemberRole> roles) {
        return new RoleBook(owner, version, newcomer, roles, authority);
    }

    public RoleBook withNewcomer(@Nullable RoleId newcomer) {
        return new RoleBook(owner, version, newcomer, roles, authority);
    }

    public RoleBook withVersion(long version) {
        return new RoleBook(owner, version, newcomer, roles, authority);
    }

    /// 改写每个身份的权限；没有变化时返回自己。
    public RoleBook mapRules(UnaryOperator<RuleSet> change) {
        List<MemberRole> mapped = roles.stream().map(role -> {
            RuleSet rules = change.apply(role.rules());
            return rules == role.rules() ? role : role.withRules(rules);
        }).toList();
        return mapped.equals(roles) ? this : withRoles(mapped);
    }

    /// 只比较内容，不看版本。
    public boolean sameContent(RoleBook other) {
        return Objects.equals(newcomer, other.newcomer) && roles.equals(other.roles) && authority.equals(other.authority);
    }
}
