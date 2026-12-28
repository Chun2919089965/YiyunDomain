/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 进行中的租约。
///
/// 租户和他的朋友只记在这里，不写进领地的成员名单：出租人自己的成员在租约期间不生效，也不受影响，租约结束后照旧。
///
/// @param rules      租户和朋友的权限，签约时按出租人选的模板定下来，之后不再变
/// @param guests     租户添加的朋友
/// @param graceUntil 自动续租扣款失败后的宽限期截止时间
public record Lease(
        UUID tenant,
        RuleSet rules,
        Set<UUID> guests,
        Instant startedAt,
        Instant expiresAt,
        boolean autoRenew,
        @Nullable Instant graceUntil,
        UUID contractId,
        int invoiceNumber,
        RenewalLimit limit,
        @Nullable Instant moveOutUntil) {

    public Lease {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
        Objects.requireNonNull(contractId);
        Objects.requireNonNull(limit);
        if (!expiresAt.isAfter(startedAt) || invoiceNumber < 1 || graceUntil != null && moveOutUntil != null
                || moveOutUntil != null && autoRenew) {
            throw new IllegalArgumentException("无效合约状态");
        }
        guests = Set.copyOf(guests);
        if (guests.contains(tenant)) {
            throw new IllegalArgumentException("租户不能是自己的朋友: " + tenant);
        }
    }

    public static Lease starting(UUID tenant, RuleSet rules, Instant now, Instant expiresAt, boolean autoRenew) {
        return new Lease(tenant, rules, Set.of(), now, expiresAt, autoRenew, null,
                cn.chlchun.yiyundomain.core.id.UuidV7.next(), 1, RenewalLimit.UNLIMITED, null);
    }

    public Lease withRules(RuleSet rules) {
        return new Lease(tenant, rules, guests, startedAt, expiresAt, autoRenew, graceUntil, contractId, invoiceNumber, limit, moveOutUntil);
    }

    public Lease withGuest(UUID player) {
        Set<UUID> copy = new HashSet<>(guests);
        copy.add(player);
        return new Lease(tenant, rules, copy, startedAt, expiresAt, autoRenew, graceUntil, contractId, invoiceNumber, limit, moveOutUntil);
    }

    public Lease withoutGuest(UUID player) {
        Set<UUID> copy = new HashSet<>(guests);
        copy.remove(player);
        return new Lease(tenant, rules, copy, startedAt, expiresAt, autoRenew, graceUntil, contractId, invoiceNumber, limit, moveOutUntil);
    }

    public Lease withAutoRenew(boolean autoRenew) {
        return new Lease(tenant, rules, guests, startedAt, expiresAt, autoRenew, graceUntil, contractId, invoiceNumber, limit, moveOutUntil);
    }

    public Lease withLimit(RenewalLimit limit) {
        return new Lease(tenant, rules, guests, startedAt, expiresAt, autoRenew, graceUntil, contractId, invoiceNumber, limit, moveOutUntil);
    }

    public Lease renewed(Instant until, Money automaticCharge) {
        return new Lease(tenant, rules, guests, startedAt, until, autoRenew, null, contractId, invoiceNumber + 1,
                limit.paid(automaticCharge), null);
    }

    public Lease inGrace(Instant until) {
        return new Lease(tenant, rules, guests, startedAt, expiresAt, autoRenew, until, contractId, invoiceNumber, limit, null);
    }

    public Lease movingOut(Instant until, RuleSet restricted) {
        return new Lease(tenant, restricted, Set.of(), startedAt, expiresAt, false, null, contractId, invoiceNumber, limit, until);
    }

    public enum Phase { ACTIVE, GRACE, MOVING_OUT }

    public Phase phase() {
        return moveOutUntil != null ? Phase.MOVING_OUT : graceUntil != null ? Phase.GRACE : Phase.ACTIVE;
    }

    /// 这名玩家是不是租户或租户的朋友。
    public boolean houses(UUID player) {
        return tenant.equals(player) || guests.contains(player);
    }

    /// 租约期间，这块领地里的人：权限检查把他们当成成员。
    public Collection<Member> occupants(DomainId domain) {
        Set<UUID> players = new HashSet<>(guests);
        players.add(tenant);
        return players.stream().map(player -> occupant(domain, player)).toList();
    }

    public @Nullable Member occupant(DomainId domain, UUID player) {
        return houses(player) ? new Member(domain, player, null, false, rules, startedAt, null) : null;
    }
}
