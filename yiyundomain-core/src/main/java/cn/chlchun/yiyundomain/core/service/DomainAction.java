/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.DomainFlight;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.RenewalLimit;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/// 可以转发给归属服执行的修改。每一种对应服务层的一个方法，参数完全相同，所以在哪台服上发起，行为都一样。
///
/// 只包含数据，不包含回调：回调在发起的服务器上先算出结果。
public sealed interface DomainAction {

    /// 被操作的领地。
    DomainId domain();

    /// 在归属服（或代管的服务器）上执行。
    CompletableFuture<? extends Result<?, List<Failure>>> run(Services services, Actor actor);

    // ———————————————————————— 领地 ————————————————————————

    record Resize(DomainId domain, Cuboid bounds, @Nullable Long expectedVersion, LimitProfile limits, WorldBounds height)
            implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().resize(actor, domain, bounds, expectedVersion, limits, height);
        }
    }

    record DeliveryHold(DomainId domain, UUID contract, @Nullable String reason) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().delivery(actor, this);
        }
    }

    record MergeDomains(DomainId domain, long version, DomainId source, long sourceVersion, LimitProfile limits,
                        WorldBounds height) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().merge(actor, this);
        }
    }

    record SeparateDomain(DomainId domain, long version, int region, String name, LimitProfile limits,
                          WorldBounds height) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().separate(actor, this);
        }
    }

    record Reshape(DomainId domain, DomainShape shape, long version, LimitProfile limits, WorldBounds height,
                   @Nullable BigDecimal expected) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().reshape(actor, domain, shape, version, limits, height, expected);
        }
    }

    record Patch(DomainId domain, cn.chlchun.yiyundomain.api.DomainEdit.Patch edits, LimitProfile limits) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().patch(actor, domain, edits, limits);
        }
    }

    record Rename(DomainId domain, String name) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().rename(actor, domain, name);
        }
    }

    record Delete(DomainId domain) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().delete(actor, domain);
        }
    }

    record Purge(DomainId domain) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().purge(actor, domain);
        }
    }

    record SetTeleport(DomainId domain, @Nullable Position position) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().setTeleport(actor, domain, position);
        }
    }

    record MapAppearance(DomainId domain, long version, Appearance.MapLook look) implements DomainAction {
        @Override public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().mapAppearance(actor, this);
        }
    }

    record Decorate(DomainId domain, @Nullable String name, @Nullable String displayName, Appearance appearance) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().decorate(actor, domain, name, displayName, _ -> appearance);
        }
    }

    /// `values` 中为空的值表示删除。
    record SetAttachments(DomainId domain, String namespace, Map<String, Optional<String>> values, long expectedVersion) implements DomainAction {
        public SetAttachments(DomainId domain, String namespace, Map<String, Optional<String>> values) {
            this(domain, namespace, values, 0);
        }
        public SetAttachments {
            values = Map.copyOf(values);
        }

        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().setAttachments(actor, domain, namespace, values, expectedVersion);
        }
    }

    record SetSettings(DomainId domain, DomainSettings settings) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().setSettings(actor, domain, settings);
        }
    }

    record SetRules(DomainId domain, RuleSubject subject, List<FlagKey> flags, TriState value) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().setRules(actor, domain, subject, flags, value);
        }
    }

    record SetFlight(DomainId domain, RuleSubject subject, DomainFlight.@Nullable Policy policy) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().setFlight(actor, domain, subject, policy);
        }
    }

    record ApplyRules(DomainId domain, RuleSubject subject, RuleSet rules) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().applyRules(actor, domain, subject, rules);
        }
    }

    // ———————————————————————— 成员 ————————————————————————

    record AddMember(DomainId domain, UUID player, @Nullable Instant expiresAt, @Nullable RoleId role, LimitProfile limits)
            implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().addMember(actor, domain, player, expiresAt, role, limits);
        }
    }

    record RemoveMember(DomainId domain, UUID player) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().removeMember(actor, domain, player);
        }
    }

    record SetMemberRole(DomainId domain, UUID player, RoleId role) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().setMemberRole(actor, domain, player, role);
        }
    }

    record SetMemberManager(DomainId domain, UUID player, boolean manager) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().setMemberManager(actor, domain, player, manager);
        }
    }

    // ———————————————————————— 状态（管理员） ————————————————————————

    record Freeze(DomainId domain) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().freeze(actor, domain);
        }
    }

    record Unfreeze(DomainId domain) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().unfreeze(actor, domain);
        }
    }

    record Archive(DomainId domain) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().archive(actor, domain);
        }
    }

    record Restore(DomainId domain, WorldBounds height) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().restore(actor, domain, height);
        }
    }

    record Rewind(DomainId domain, long expectedVersion, Revision revision, WorldBounds height) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.domains().rewind(actor, domain, expectedVersion, revision, height);
        }
    }

    record Assign(DomainId domain, UUID owner, boolean keepMembers) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.sales().assign(actor, domain, owner, keepMembers);
        }
    }

    record ExemptUpkeep(DomainId domain, boolean exempt) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.upkeep().setExempt(actor, domain, exempt);
        }
    }

    record ExemptInactivity(DomainId domain, boolean exempt) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.inactivity().setExempt(actor, domain, exempt);
        }
    }

    /// 把几棵领地树迁到另一台服务器的世界（见 [RelocationService]）。
    ///
    /// @param domain 其中任意一块，用来确定归属服
    /// @param roots  全部顶层领地
    record Relocate(DomainId domain, List<DomainId> roots, ServerId server, UUID world) implements DomainAction {
        public Relocate {
            roots = List.copyOf(roots);
        }

        @Override
        public CompletableFuture<Result<Integer, List<Failure>>> run(Services services, Actor actor) {
            return services.relocation().relocate(actor, roots, server, world);
        }
    }

    // ———————————————————————— 交易与维护费 ————————————————————————

    record PayUpkeep(DomainId domain) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.upkeep().pay(actor, domain);
        }
    }

    record Sell(DomainId domain, Money price, @Nullable UUID buyer, boolean keepMembers, Duration lifetime) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.sales().list(actor, domain, price, buyer, keepMembers, lifetime);
        }
    }

    record WithdrawSale(DomainId domain, @Nullable UUID listing) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.sales().withdraw(actor, domain, listing);
        }
    }

    record Buy(DomainId domain, SaleListing expected, LimitProfile limits, Map<DomainId, Long> revisions) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.sales().buy(actor, domain, expected, limits, revisions);
        }
    }

    record RentOut(DomainId domain, Rental terms) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().list(actor, terms);
        }
    }

    record DeclineRental(DomainId domain, UUID listing) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().decline(actor, domain, listing);
        }
    }

    record WithdrawRental(DomainId domain, @Nullable UUID listing) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().withdraw(actor, domain, listing);
        }
    }

    record Rent(DomainId domain, Rental expected, int periods, boolean autoRenew, long version, RuleSet rules) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().rent(actor, expected, periods, autoRenew, version, rules);
        }
    }

    record Renew(DomainId domain, int periods, @Nullable LeaseRef expected) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().renew(actor, domain, periods, expected);
        }
    }

    record SetAutoRenew(DomainId domain, boolean enabled, @Nullable RenewalLimit limit, @Nullable LeaseRef expected) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().setAutoRenew(actor, domain, enabled, limit, expected);
        }
    }

    record AddGuest(DomainId domain, UUID player, LimitProfile landlordLimits, @Nullable LeaseRef expected) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().addGuest(actor, domain, player, landlordLimits, expected);
        }
    }

    record RemoveGuest(DomainId domain, UUID player, @Nullable LeaseRef expected) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().removeGuest(actor, domain, player, expected);
        }
    }

    record Quit(DomainId domain, @Nullable LeaseRef expected) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().quit(actor, domain, expected);
        }
    }

    record Reclaim(DomainId domain, @Nullable LeaseRef expected) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.rentals().reclaim(actor, domain, expected);
        }
    }

    // ———————————————————————— 申请 ————————————————————————

    record Invite(DomainId domain, UUID target, LimitProfile limits) implements DomainAction {
        @Override
        public CompletableFuture<Result<DomainRequest, List<Failure>>> run(Services services, Actor actor) {
            return services.mail().invite(actor, domain, target, limits);
        }
    }

    record Join(DomainId domain, String message) implements DomainAction {
        @Override
        public CompletableFuture<Result<DomainRequest, List<Failure>>> run(Services services, Actor actor) {
            return services.mail().join(actor, domain, message);
        }
    }

    record AskPermission(DomainId domain, FlagKey flag) implements DomainAction {
        @Override
        public CompletableFuture<Result<DomainRequest, List<Failure>>> run(Services services, Actor actor) {
            return services.mail().permission(actor, domain, flag);
        }
    }

    record Approve(DomainId domain, UUID request, @Nullable RoleId role, boolean everyone, LimitProfile limits)
            implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.mail().approve(actor, request, role, everyone, limits);
        }
    }

    record Deny(DomainId domain, UUID request) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.mail().deny(actor, request);
        }
    }

    record WithdrawRequest(DomainId domain, UUID request) implements DomainAction {
        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> run(Services services, Actor actor) {
            return services.mail().withdraw(actor, request);
        }
    }
}
