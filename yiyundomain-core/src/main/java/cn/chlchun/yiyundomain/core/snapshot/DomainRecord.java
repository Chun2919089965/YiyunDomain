/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.snapshot;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/// 一块领地连同它自己的成员、出租、出售、维护费和花费。快照以它为单位更新。不可变。
///
/// @param members 主人名下的成员。租约期间不生效，见 [#residents]
/// @param spent   圈现在这块范围实际付给服务器多少钱，缩小、删除时按它退（见 [cn.chlchun.yiyundomain.core.economy.PricePolicy]）
public record DomainRecord(
        Domain domain,
        Map<UUID, Member> members,
        @Nullable Rental rental,
        @Nullable SaleListing sale,
        @Nullable Upkeep upkeep,
        Money spent) {

    public DomainRecord {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(spent, "spent");
        members = Map.copyOf(members);
        spent = spent.isZero() ? Money.ZERO : spent;
        for (Map.Entry<UUID, Member> entry : members.entrySet()) {
            UUID player = entry.getKey();
            Member member = entry.getValue();
            check(member.player().equals(player), "成员表的键与成员不一致: " + player);
            check(member.domain().equals(domain.id()), "成员不属于这块领地: " + player);
        }
        if (rental != null) {
            check(rental.domain().equals(domain.id()), "出租信息不属于这块领地");
            check(!domain.isTopLevel() && domain.settings().isIndependent(), "只有独立子领地可以出租: " + domain.id());
        }
        check(sale == null || rental == null, "出售与出租不能同时挂牌");
        check(sale == null || sale.domain().equals(domain.id()), "出售挂牌不属于这块领地");
        check(sale == null || domain.state() == DomainState.ACTIVE, "只有正常状态的领地可以挂牌出售: " + domain.id());
        check(upkeep == null || upkeep.domain().equals(domain.id()), "维护费状态不属于这块领地");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    public static DomainRecord of(Domain domain) {
        return new DomainRecord(domain, Map.of(), null, null, null, Money.ZERO);
    }

    public boolean isLeased() {
        return rental != null && rental.isLeased();
    }

    boolean offered() {
        return domain.state() == DomainState.ACTIVE && (sale != null || rental != null && !rental.isLeased());
    }

    public @Nullable UUID invitedPlayer() {
        return sale != null ? sale.designatedBuyer() : rental != null && !isLeased() ? rental.listing().target() : null;
    }

    public boolean invited(UUID viewer, Instant now) {
        return viewer.equals(invitedPlayer()) && offeredTo(viewer, now);
    }

    public boolean offeredTo(UUID viewer, Instant now) {
        return offeredTo(viewer) && (sale != null ? !sale.listing().expired(now) : !Objects.requireNonNull(rental).expired(now));
    }

    public boolean offeredTo(UUID viewer) {
        return offered() && (sale != null && (!sale.isDirected() || viewer.equals(sale.designatedBuyer()))
                || rental != null && !rental.isLeased() && rental.listing().visibleTo(viewer));
    }

    /// 现在生效的成员：租约期间是租户和他的朋友，否则是领地自己的成员。权限检查只看这些。
    public Collection<Member> residents() {
        Lease lease = rental == null ? null : rental.lease();
        return lease == null ? members.values() : lease.occupants(domain.id());
    }

    public int residentCount() {
        Lease lease = rental == null ? null : rental.lease();
        return lease == null ? members.size() : lease.guests().size() + 1;
    }

    /// 见 [#residents]。
    public @Nullable Member resident(UUID player) {
        Lease lease = rental == null ? null : rental.lease();
        return lease == null ? members.get(player) : lease.occupant(domain.id(), player);
    }

    public DomainRecord withDomain(Domain domain) {
        return new DomainRecord(domain, members, rental, sale, upkeep, spent);
    }

    public DomainRecord withMember(Member member) {
        Map<UUID, Member> copy = new HashMap<>(members);
        copy.put(member.player(), member);
        return new DomainRecord(domain, copy, rental, sale, upkeep, spent);
    }

    public DomainRecord withoutMember(UUID player) {
        Map<UUID, Member> copy = new HashMap<>(members);
        copy.remove(player);
        return new DomainRecord(domain, copy, rental, sale, upkeep, spent);
    }

    public DomainRecord withRental(@Nullable Rental rental) {
        return new DomainRecord(domain, members, rental, sale, upkeep, spent);
    }

    public DomainRecord withSale(@Nullable SaleListing sale) {
        return new DomainRecord(domain, members, rental, sale, upkeep, spent);
    }

    public DomainRecord withUpkeep(@Nullable Upkeep upkeep) {
        return new DomainRecord(domain, members, rental, sale, upkeep, spent);
    }

    public DomainRecord withSpent(Money spent) {
        return new DomainRecord(domain, members, rental, sale, upkeep, spent);
    }

    /// 把所有规则里的分类换成具体的权限，见 [FlagTable#expand]。没有写分类时返回自己。
    public DomainRecord expandRules(FlagTable flags) {
        return mapRules(flags::expand);
    }

    public DomainRecord mapRules(UnaryOperator<RuleSet> change) {
        RuleSet environment = change.apply(domain.envRules());
        RuleSet guests = change.apply(domain.guestRules());
        Domain changed = environment == domain.envRules() && guests == domain.guestRules() ? domain
                : domain.amend(editor -> editor.envRules(environment).guestRules(guests));
        Map<UUID, Member> updated = null;
        for (Member member : members.values()) {
            RuleSet rules = change.apply(member.overrides());
            if (rules != member.overrides()) {
                if (updated == null) { updated = new HashMap<>(members); }
                updated.put(member.player(), member.withOverrides(rules));
            }
        }
        Rental terms = rental;
        Lease lease = rental == null ? null : rental.lease();
        if (rental != null && lease != null) {
            RuleSet rules = change.apply(lease.rules());
            if (rules != lease.rules()) { terms = rental.with(lease.withRules(rules)); }
        }
        return changed == domain && updated == null && terms == rental ? this
                : new DomainRecord(changed, updated == null ? members : updated, terms, sale, upkeep, spent);
    }

    /// 移除全部成员。
    public DomainRecord withoutMembers() {
        return new DomainRecord(domain, Map.of(), rental, sale, upkeep, spent);
    }
}
