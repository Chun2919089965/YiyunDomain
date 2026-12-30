/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.LeasePlan;
import cn.chlchun.yiyundomain.core.model.MarketListing;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.RenewalLimit;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import org.jspecify.annotations.Nullable;

/// 子领地出租。
public final class RentalService {

    private static final List<Duration> REMINDERS = List.of(Duration.ofHours(24), Duration.ofHours(1), Duration.ofMinutes(10));
    private final TradeDeadlines deadlines;
    private final DomainService service;
    private final DomainWriter writer;

    public RentalService(DomainService service) {
        this.service = service;
        this.writer = service.writer();
        this.deadlines = new TradeDeadlines(writer, RentalService::nextDeadline);
    }

    /// 挂牌或修改出租条件。子领地会自动变成独立子领地：租户和父领地的成员互不影响。
    ///
    /// @param terms 出租条件，不包含租约
    public CompletableFuture<Result<Domain, List<Failure>>> list(Actor actor, Rental terms) {
        DomainId id = terms.domain();
        return service.at(id, actor, new DomainAction.RentOut(id, terms), Domain.class, () -> modify(actor, id, "rent.list", (snapshot, record) -> {
            List<Failure> failures = new ArrayList<>(service.rules().checkEditable(snapshot, id));
            TradePolicy policy = service.policies().trade();
            if (Delivery.blocked(record.domain())) { failures.add(Delivery.BLOCKED); }
            failures.addAll(checkTrade(terms, policy));
            if (presetRules(terms, record.domain().owner()) == null) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.no_template"));
            }
            if (record.sale() != null) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.trade_conflict"));
            }
            if (record.domain().owner().equals(terms.listing().target())) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.own_domain"));
            }
            if (terms.period().toSeconds() % 60 != 0 || terms.period().compareTo(policy.minimumPeriod()) < 0 || terms.listing().lifetime().getNano() != 0
                    || terms.listing().lifetime().compareTo(Duration.ofDays(3650)) > 0
                    || terms.plan().stopAt() != null && writer.now().plus(terms.period().multipliedBy(terms.plan().minimum())).isAfter(terms.plan().stopAt())) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.trade_duration"));
            }
            if (record.domain().isTopLevel()) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.not_subdomain"));
            }
            if (terms.isLeased()) {
                failures.add(new Failure.Leased(id));
            }
            return failures;
        }, (record, now) -> DomainService.touch(record.withDomain(record.domain()
                .amend(editor -> editor.settings(DomainSettings.INDEPENDENT))).withRental(publish(terms, now)), now)));
    }

    private static boolean validAmount(Money amount) {
        try {
            amount.minorUnits();
            return true;
        } catch (ArithmeticException invalid) {
            return false;
        }
    }

    private List<Failure> checkTrade(Rental terms, TradePolicy policy) {
        if (terms.period().compareTo(policy.maximumPeriod()) > 0 || terms.period().compareTo(policy.minimumPeriod()) < 0) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.trade_duration"));
        }
        if (!validAmount(terms.price()) || terms.price().compareTo(policy.maximumRent()) > 0
                || !terms.price().isZero() && terms.price().compareTo(policy.minimumRent()) < 0
                || terms.plan().deposit().compareTo(policy.maximumDeposit()) > 0 || terms.plan().compensation().compareTo(policy.maximumRent()) > 0
                || !validAmount(terms.price().times(terms.maxPeriods()).plus(terms.plan().deposit()).plus(terms.plan().compensation()))) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.price_range"));
        }
        if (!terms.plan().deposit().isZero() && !policy.depositsEnabled() || terms.price().isZero() && !policy.freeRental()) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.trade_disabled"));
        }
        return terms.price().isZero() && terms.plan().deposit().isZero() && policy.rentEnabled() ? List.of() : service.checkTrade(policy.rentEnabled());
    }

    private Rental publish(Rental terms, Instant now) {
        TradePolicy policy = service.policies().trade();
        LeasePlan plan = terms.plan();
        MarketListing listing = terms.listing();
        Duration lifetime = listing.listedAt().equals(Instant.EPOCH) ? policy.listingLifetime() : listing.lifetime();
        return terms.offered(MarketListing.open(now, lifetime, listing.target()), new LeasePlan(plan.minimum(), plan.maxContractPeriods(),
                plan.stopAt(), plan.renewable(), policy.leaseGrace(), policy.moveOut(), policy.refundOnQuit(), plan.deposit(),
                plan.compensation(), plan.reclaimAllowed()));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> decline(Actor actor, DomainId id, UUID listing) {
        UUID tenant = Objects.requireNonNull(actor.player());
        return service.at(id, actor, new DomainAction.DeclineRental(id, listing), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null || record.rental() == null || !listing.equals(record.rental().listing().id())
                    || !record.invited(tenant, now)) {
                return changed();
            }
            SideEffects effects = SideEffects.builder().send(InboxEntry.of(record.domain().owner(),
                    Notice.of("yiyundomain.notice.rental_declined").domain(record.domain()).player("tenant", tenant), now)).build();
            return DomainService.plan(ChangeSet.upsert(DomainService.touch(record.withRental(null), now)), actor,
                    id, "rent.decline", now).map(plan -> plan.with(effects));
        }));
    }

    /// 撤牌。已经租出的要先收回。
    public CompletableFuture<Result<Domain, List<Failure>>> withdraw(Actor actor, DomainId id) {
        DomainRecord record = writer.snapshot().record(id);
        return withdraw(actor, id, record == null || record.rental() == null ? null : record.rental().listing().id());
    }

    public CompletableFuture<Result<Domain, List<Failure>>> withdraw(Actor actor, DomainId id, @Nullable UUID expected) {
        return service.at(id, actor, new DomainAction.WithdrawRental(id, expected), Domain.class, () -> modify(actor, id, "rent.withdraw", (_, record) -> {
            if (record.rental() == null) {
                return List.of(new Failure.InvalidRequest("yiyundomain.failure.not_listed"));
            }
            if (!record.rental().listing().id().equals(expected)) {
                return List.of(new Failure.InvalidRequest("yiyundomain.failure.offer_changed"));
            }
            return record.isLeased() ? List.of(new Failure.Leased(id)) : List.of();
        }, (record, now) -> DomainService.touch(record.withRental(null), now)));
    }

    private CompletableFuture<Result<Domain, List<Failure>>> modify(Actor actor, DomainId id, String action,
            BiFunction<DomainSnapshot, DomainRecord, List<Failure>> check,
            BiFunction<DomainRecord, Instant, DomainRecord> change) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            List<Failure> failures = DomainService.authorize(snapshot, actor, record.domain(), Role.OWNER);
            if (failures.isEmpty()) {
                failures = check.apply(snapshot, record);
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            DomainRecord updated = change.apply(record, now);
            SideEffects.Builder effects = SideEffects.builder();
            if (updated.rental() != null && updated.rental().listing().target() != null) {
                Rental rental = updated.rental();
                effects.send(InboxEntry.of(rental.listing().target(), Notice.of("yiyundomain.notice.rental_offer").domain(record.domain())
                        .player("seller", record.domain().owner()).money("price", rental.price()), now).forOffer(id));
            }
            return DomainService.plan(ChangeSet.upsert(updated), actor, id, action, now).map(plan -> plan.with(effects.build()));
        });
    }

    /// 租用前的预检。
    public List<Failure> checkRent(DomainRecord record, UUID tenant, int periods) {
        return checkRent(record, tenant, periods, writer.now());
    }

    private List<Failure> checkRent(DomainRecord record, UUID tenant, int periods, Instant now) {
        Rental rental = record.rental();
        List<Failure> failures = new ArrayList<>();
        if (Delivery.blocked(record.domain())) { return List.of(Delivery.BLOCKED); }
        if (rental == null || record.domain().state() != DomainState.ACTIVE) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.not_listed"));
            return failures;
        }
        if (rental.isLeased()) {
            failures.add(new Failure.Leased(record.domain().id()));
            return failures;
        }
        if (record.domain().owner().equals(tenant)) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.own_domain"));
        }
        if (!rental.listing().visibleTo(tenant)) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.not_for_you"));
        } else if (rental.expired(now)) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.offer_expired"));
        } else if (presetRules(rental, record.domain().owner()) == null) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.no_template"));
        } else if (LeaseQuote.calculate(rental, now, periods) == null) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.rental_max_periods"));
        } else {
            failures.addAll(checkTrade(rental, service.policies().trade()));
            failures.addAll(service.checkFunds(tenant, rental.price().times(periods).plus(rental.plan().deposit())));
        }
        return failures;
    }

    /// 租用。租约期间只有租户和他的朋友能进出这块子领地，权限按出租人选的模板；出租人的成员名单不动，租约结束后照旧。
    ///
    /// @param expected 租户在确认页看到的条件；期间被修改过就不成交
    /// @param periods  预付几个周期
    public CompletableFuture<Result<Domain, List<Failure>>> rent(Actor actor, Rental expected, int periods,
                                                                 boolean autoRenew) {
        DomainRecord record = writer.snapshot().record(expected.domain());
        return rent(actor, expected, periods, autoRenew, record == null ? -1 : record.domain().version(), tenantRules(expected));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> rent(Actor actor, Rental expected, int periods,
                                                                 boolean autoRenew, long version, RuleSet rules) {
        UUID tenant = Objects.requireNonNull(actor.player(), "租户必须是玩家");
        DomainId id = expected.domain();
        return service.at(id, actor, new DomainAction.Rent(id, expected, periods, autoRenew, version, rules), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            List<Failure> failures = checkRent(record, tenant, periods, now);
            if (failures.isEmpty() && (!expected.equals(record.rental()) || record.domain().version() != version
                    || !rules.equals(tenantRules(expected)))) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.offer_changed"));
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            Domain domain = record.domain();
            LeaseQuote quote = Objects.requireNonNull(LeaseQuote.calculate(expected, now, periods));
            Money price = quote.amount().minus(expected.plan().deposit());
            Instant expiresAt = quote.until();
            DomainRecord leased = record.withRental(expected.with(Lease.starting(tenant, rules, now, expiresAt,
                    autoRenew && expected.autoRenewAllowed())));
            SideEffects effects = SideEffects.builder()
                    .send(InboxEntry.of(domain.owner(), Notice.of("yiyundomain.notice.rented_out").domain(domain)
                            .player("tenant", tenant).money("price", price).time("until", expiresAt), now))
                    .send(InboxEntry.of(tenant, Notice.of("yiyundomain.notice.rented").domain(domain)
                            .money("price", price).time("until", expiresAt), now).asRead())
                    .build();
            List<Payment> charges = new ArrayList<>(rentPayments(tenant, domain.owner(), price));
            if (!expected.plan().deposit().isZero()) {
                charges.add(Payment.charge("rent.deposit", tenant, expected.plan().deposit()));
            }
            return DomainService.plan(ChangeSet.upsert(DomainService.touch(leased, now)), actor, id, "rent", now)
                    .map(plan -> plan.with(effects).with(charges));
        }));
    }

    private static List<Payment> rentPayments(UUID tenant, UUID owner, Money amount) {
        return amount.isZero() ? List.of() : List.of(Payment.transfer("rent", tenant, owner, amount, Money.ZERO));
    }

    private volatile RuleSet defaultTenant = Presets.TENANT.rules();
    public void defaultTenant(RuleSet rules) { defaultTenant = rules; }

    private @Nullable RuleSet presetRules(Rental rental, UUID owner) {
        if (rental.tenantPreset() == null) {
            return defaultTenant;
        }
        Template template = writer.mailbox().template(rental.tenantPreset());
        return template != null && template.owner().equals(owner) ? template.rules() : null;
    }

    public RuleSet tenantRules(Rental rental) {
        if (rental.lease() != null) {
            return rental.lease().rules();
        }
        Domain domain = writer.snapshot().domain(rental.domain());
        return domain == null ? RuleSet.EMPTY : Objects.requireNonNullElse(presetRules(rental, domain.owner()), RuleSet.EMPTY);
    }

    /// 手动续租。续租后的剩余时间不能超过最长租期。
    public CompletableFuture<Result<Domain, List<Failure>>> renew(Actor actor, DomainId id, int periods) {
        return renew(actor, id, periods, LeaseRef.of(writer.snapshot().record(id)));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> renew(Actor actor, DomainId id, int periods, @Nullable LeaseRef expected) {
        return service.at(id, actor, new DomainAction.Renew(id, periods, expected), Domain.class, () -> lease(actor, id, "rent.renew", (record, rental, lease, now) -> {
            if (!Objects.equals(expected, LeaseRef.of(record))) {
                return changed();
            }
            LeaseQuote quote = LeaseQuote.calculate(rental, now, periods);
            if (quote == null) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.rental_max_periods")));
            }
            return Result.ok(new Outcome(record.withRental(rental.with(lease.renewed(quote.until(), Money.ZERO))), SideEffects.NONE,
                    rentPayments(lease.tenant(), record.domain().owner(), quote.amount())));
        }));
    }

    private static <T> Result<T, List<Failure>> changed() {
        return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.offer_changed")));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> setAutoRenew(Actor actor, DomainId id, boolean enabled) {
        return setAutoRenew(actor, id, enabled, null, LeaseRef.of(writer.snapshot().record(id)));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> setAutoRenew(Actor actor, DomainId id, boolean enabled,
                                                                         @Nullable RenewalLimit limit, @Nullable LeaseRef expected) {
        return service.at(id, actor, new DomainAction.SetAutoRenew(id, enabled, limit, expected), Domain.class, () ->
                lease(actor, id, "rent.auto_renew", (record, rental, lease, now) -> {
                    if (!Objects.equals(expected, LeaseRef.of(record)) || lease.moveOutUntil() != null
                            || enabled && !now.isBefore(lease.expiresAt()) && lease.graceUntil() == null) {
                        return changed();
                    }
                    if (enabled && !rental.autoRenewAllowed()) {
                        return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.auto_renew_not_allowed")));
                    }
                    Lease updated = lease.withAutoRenew(enabled).withLimit(limit == null ? lease.limit() : limit);
                    return Result.ok(new Outcome(record.withRental(rental.with(updated)), SideEffects.NONE, List.of()));
                }));
    }

    /// 租户添加朋友，和租户权限相同。
    public CompletableFuture<Result<Domain, List<Failure>>> addGuest(Actor actor, DomainId id, UUID player,
                                                                     LimitProfile landlordLimits) {
        return addGuest(actor, id, player, landlordLimits, LeaseRef.of(writer.snapshot().record(id)));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> addGuest(Actor actor, DomainId id, UUID player,
                                                                    LimitProfile landlordLimits, @Nullable LeaseRef expected) {
        return service.at(id, actor, new DomainAction.AddGuest(id, player, landlordLimits, expected), Domain.class, () -> lease(actor, id, "rent.member.add", (record, rental, lease, now) -> {
            if (!Objects.equals(expected, LeaseRef.of(record)) || lease.moveOutUntil() != null || !now.isBefore(lease.expiresAt())) {
                return changed();
            }
            if (lease.houses(player)) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.already_member")));
            }
            if (record.domain().owner().equals(player)) {
                // 租约期间出租人始终按访客处理，加进来也没有作用。
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.owner_as_member")));
            }
            if (lease.guests().size() >= Math.min(rental.tenantMemberCap(), landlordLimits.maxMembersPerDomain() - 1)) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.tenant_member_cap")));
            }
            return Result.ok(new Outcome(record.withRental(rental.with(lease.withGuest(player))), SideEffects.NONE, List.of()));
        }));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> removeGuest(Actor actor, DomainId id, UUID player) {
        return removeGuest(actor, id, player, LeaseRef.of(writer.snapshot().record(id)));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> removeGuest(Actor actor, DomainId id, UUID player, @Nullable LeaseRef expected) {
        return service.at(id, actor, new DomainAction.RemoveGuest(id, player, expected), Domain.class, () -> lease(actor, id, "rent.member.remove", (record, rental, lease, _) ->
                !Objects.equals(expected, LeaseRef.of(record)) ? changed() : !lease.guests().contains(player)
                        ? Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.not_member")))
                        : Result.ok(new Outcome(record.withRental(rental.with(lease.withoutGuest(player))), SideEffects.NONE, List.of()))));
    }

    /// 租户退租。是否退还剩余租金由服主配置。
    public CompletableFuture<Result<Domain, List<Failure>>> quit(Actor actor, DomainId id) {
        return quit(actor, id, LeaseRef.of(writer.snapshot().record(id)));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> quit(Actor actor, DomainId id, @Nullable LeaseRef expected) {
        return service.at(id, actor, new DomainAction.Quit(id, expected), Domain.class, () -> lease(actor, id, "rent.quit", (record, rental, lease, now) -> {
            UUID tenant = lease.tenant();
            if (!Objects.equals(expected, LeaseRef.of(record))) {
                return changed();
            }
            Money refund = rental.plan().refundOnQuit() ? refund(rental, now) : Money.ZERO;
            SideEffects effects = SideEffects.builder().send(InboxEntry.of(record.domain().owner(),
                    Notice.of("yiyundomain.notice.tenant_left").domain(record.domain()).player("tenant", tenant), now))
                    .build();
            return Result.ok(new Outcome(ended(record, now), effects, refund.isZero() ? List.of()
                    : List.of(Payment.transfer("rent.refund", record.domain().owner(), tenant, refund, Money.ZERO))));
        }));
    }

    /// 租户对自己的租约做的修改。
    private CompletableFuture<Result<Domain, List<Failure>>> lease(Actor actor, DomainId id, String action,
                                                                   LeaseChange change) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Rental rental = record.rental();
            Lease lease = rental == null ? null : rental.lease();
            if (lease == null || !lease.tenant().equals(actor.player())) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.not_tenant")));
            }
            return change.apply(record, rental, lease, now).flatMap(outcome -> DomainService.plan(
                    ChangeSet.upsert(DomainService.touch(outcome.record(), now)), actor, id, action, now)
                    .map(plan -> plan.with(outcome.effects()).with(outcome.payments())));
        });
    }

    private record Outcome(DomainRecord record, SideEffects effects, List<Payment> payments) {
    }

    @FunctionalInterface
    private interface LeaseChange {
        Result<Outcome, List<Failure>> apply(DomainRecord record, Rental rental, Lease lease, Instant now);
    }

    /// 出租人强制收回，按剩余时间退还租金。出租人余额不足以退款时不能收回。
    public CompletableFuture<Result<Domain, List<Failure>>> reclaim(Actor actor, DomainId id) {
        return reclaim(actor, id, LeaseRef.of(writer.snapshot().record(id)));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> reclaim(Actor actor, DomainId id, @Nullable LeaseRef expected) {
        return service.at(id, actor, new DomainAction.Reclaim(id, expected), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            List<Failure> denied = DomainService.authorize(snapshot, actor, record.domain(), Role.OWNER);
            if (!denied.isEmpty()) {
                return Result.err(denied);
            }
            Rental rental = record.rental();
            if (rental == null || rental.tenant() == null) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.not_leased")));
            }
            if (!Objects.equals(expected, LeaseRef.of(record)) || Objects.requireNonNull(rental.lease()).moveOutUntil() != null && !actor.bypassChecks()) {
                return changed();
            }
            if (!rental.plan().reclaimAllowed() && !actor.bypassChecks()) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.reclaim_locked")));
            }
            Money refund = reclaimAmount(rental, now);
            List<Payment> payments = refund.isZero() ? List.of() : List.of(new Payment("rent.refund",
                    record.domain().owner(), rental.tenant(), refund, Money.ZERO, actor.bypassChecks()));
            SideEffects effects = SideEffects.builder().send(InboxEntry.of(rental.tenant(),
                    Notice.of("yiyundomain.notice.reclaimed").domain(record.domain()).money("refund", refund), now))
                    .build();
            // 收回的单位由出租人自己决定是否再挂牌。
            return DomainService.plan(ChangeSet.upsert(DomainService.touch(
                    record.withRental(null), now)), actor, id, "rent.reclaim", now)
                    .map(plan -> plan.with(effects).with(payments));
        }));
    }

    public static Money reclaimAmount(Rental rental, Instant now) {
        Money refund = refund(rental, now);
        return rental.expiresAt() != null && now.isBefore(rental.expiresAt()) ? refund.plus(rental.plan().compensation()) : refund;
    }

    /// 剩余时间对应的租金。
    public static Money refund(Rental rental, Instant now) {
        Instant expiresAt = rental.expiresAt();
        if (expiresAt == null || !expiresAt.isAfter(now)) {
            return Money.ZERO;
        }
        BigDecimal remaining = BigDecimal.valueOf(Duration.between(now, expiresAt).toMillis());
        return new Money(rental.price().amount().multiply(remaining)
                .divide(BigDecimal.valueOf(rental.period().toMillis()), Money.SCALE, RoundingMode.DOWN));
    }

    /// 租约结束后的记录：按设置重新挂牌。出租人的成员重新生效。
    private DomainRecord ended(DomainRecord record, Instant now) {
        if (Delivery.blocked(record.domain())) { return record.withRental(null); }
        Rental next = Objects.requireNonNull(record.rental()).relisted(now);
        return record.withRental(next != null && presetRules(next, record.domain().owner()) != null ? next : null);
    }

    // ———————————————————————— 定时处理 ————————————————————————

    private static @Nullable Instant nextDeadline(DomainRecord record, Instant now) {
        Rental rental = record.rental();
        if (rental == null) {
            return null;
        }
        Lease lease = rental.lease();
        if (lease == null) {
            Instant deadline = rental.listing().deadline();
            if (rental.plan().stopAt() != null) {
                Instant latest = rental.plan().stopAt().minus(rental.period().multipliedBy(rental.plan().minimum())).plusMillis(1);
                return deadline == null || latest.isBefore(deadline) ? latest : deadline;
            }
            return deadline;
        }
        if (lease.moveOutUntil() != null) {
            return lease.moveOutUntil();
        }
        if (lease.graceUntil() != null) {
            return lease.autoRenew() ? now : lease.graceUntil();
        }
        return REMINDERS.stream().filter(lead -> lead.compareTo(rental.period()) < 0).findFirst()
                .map(lease.expiresAt()::minus).orElse(lease.expiresAt());
    }

    public CompletableFuture<?> sweep(Instant now) {
        List<CompletableFuture<?>> pending = new ArrayList<>();
        for (DomainRecord record : deadlines.due(now)) {
            Rental rental = record.rental();
            if (rental == null) {
                continue;
            }
            Lease lease = rental.lease();
            DomainId id = record.domain().id();
            if (lease == null) {
                if (rental.expired(now)) {
                    pending.add(delist(id, rental));
                }
            } else if (!lease.expiresAt().isAfter(now)) {
                if (lease.graceUntil() != null && now.isBefore(lease.graceUntil())) {
                    Instant retry = now.plus(Duration.ofMinutes(5));
                    deadlines.defer(record, retry.isBefore(lease.graceUntil()) ? retry : lease.graceUntil());
                }
                pending.add(settle(id, lease));
            } else {
                Duration remaining = Duration.between(now, lease.expiresAt());
                Duration stage = null;
                Instant next = lease.expiresAt();
                for (Duration lead : REMINDERS) {
                    if (lead.compareTo(rental.period()) >= 0) {
                        continue;
                    }
                    if (remaining.compareTo(lead) <= 0) {
                        stage = lead;
                    } else {
                        next = lease.expiresAt().minus(lead);
                        break;
                    }
                }
                if (stage != null) {
                    Notice notice = Notice.of(lease.autoRenew() ? "yiyundomain.notice.autorenew_due" : "yiyundomain.notice.rent_expiring")
                            .domain(record.domain()).time("until", lease.expiresAt()).money("price", rental.price())
                            .text("contract", lease.contractId().toString()).text("stage", stage.toString());
                    pending.add(service.remind(Set.of(lease.tenant()), notice, id));
                    deadlines.defer(record, next);
                }
            }
        }
        return CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new));
    }

    private CompletableFuture<?> delist(DomainId id, Rental expected) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null || !expected.equals(record.rental()) || !expected.expired(now)) {
                return changed();
            }
            SideEffects effects = SideEffects.builder().send(InboxEntry.of(record.domain().owner(),
                    Notice.of("yiyundomain.notice.rental_expired").domain(record.domain()), now)).build();
            return DomainService.plan(ChangeSet.upsert(DomainService.touch(record.withRental(null), now)), Actor.system(),
                    id, "rent.delist", now).map(plan -> plan.with(effects));
        });
    }

    private CompletableFuture<?> settle(DomainId id, Lease expected) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = due(snapshot, id, now, expected);
            if (record == null) {
                return RentalService.<DomainWriter.Plan<Domain>>changed();
            }
            Rental rental = Objects.requireNonNull(record.rental());
            if (expected.moveOutUntil() != null) {
                return now.isBefore(expected.moveOutUntil()) ? changed() : planExpiry(record, now);
            }
            if (expected.graceUntil() != null && !now.isBefore(expected.graceUntil())) {
                return moveOrEnd(record, rental, expected, now);
            }
            LeaseQuote quote = LeaseQuote.automatic(rental, now);
            if (quote == null) {
                return moveOrEnd(record, rental, expected, now);
            }
            RenewalLimit limit = expected.limit();
            if (!limit.covers(quote.amount())) {
                return grace(record, rental, expected, now);
            }
            Lease renewed = expected.renewed(quote.until(), quote.amount());
            return DomainService.plan(ChangeSet.upsert(DomainService.touch(record.withRental(rental.with(renewed)), now)),
                    Actor.system(), id, "rent.renew", now).map(plan -> plan.with(rentPayments(expected.tenant(), record.domain().owner(), quote.amount())));
        }).thenCompose(result -> result.isOk() || !DomainService.isUnpaid(result.error())
                ? CompletableFuture.completedFuture(null) : writer.submit((snapshot, now) -> {
                    DomainRecord record = due(snapshot, id, now, expected);
                    return record == null ? changed() : grace(record, Objects.requireNonNull(record.rental()), expected, now);
                }));
    }

    private Result<DomainWriter.Plan<Domain>, List<Failure>> grace(DomainRecord record, Rental rental, Lease lease, Instant now) {
        DomainId id = record.domain().id();
        if (lease.graceUntil() != null) {
            return now.isBefore(lease.graceUntil()) ? DomainService.plan(ChangeSet.builder().build(), Actor.system(), id, "rent.grace", now)
                    : moveOrEnd(record, rental, lease, now);
        }
        Instant until = now.plus(rental.plan().grace());
        Instant end = rental.plan().endsAt(lease.startedAt(), rental.period());
        if (end != null && end.isBefore(until)) {
            until = end;
        }
        if (!until.isAfter(now)) {
            return moveOrEnd(record, rental, lease, now);
        }
        SideEffects effects = SideEffects.builder().send(InboxEntry.of(lease.tenant(),
                Notice.of("yiyundomain.notice.rent_unpaid").domain(record.domain()).money("price", rental.price()).time("until", until), now)).build();
        return DomainService.plan(ChangeSet.upsert(DomainService.touch(record.withRental(rental.with(lease.inGrace(until))), now)),
                Actor.system(), id, "rent.grace", now).map(plan -> plan.with(effects));
    }

    private Result<DomainWriter.Plan<Domain>, List<Failure>> moveOrEnd(DomainRecord record, Rental rental, Lease lease, Instant now) {
        if (rental.plan().moveOut().isZero()) {
            return planExpiry(record, now);
        }
        Instant until = now.plus(rental.plan().moveOut());
        RuleSet restricted = lease.rules().with(BuiltinFlags.BUILD, TriState.DENY)
                .with(BuiltinFlags.BUILD_PLACE, TriState.DENY).with(BuiltinFlags.BUILD_BREAK, TriState.DENY);
        DomainRecord moving = record.withRental(rental.with(lease.movingOut(until, restricted)));
        Notice notice = Notice.of("yiyundomain.notice.move_out").domain(record.domain()).time("until", until);
        SideEffects effects = SideEffects.builder().send(InboxEntry.of(lease.tenant(), notice, now))
                .send(InboxEntry.of(record.domain().owner(), notice, now)).build();
        return DomainService.plan(ChangeSet.upsert(DomainService.touch(moving, now)), Actor.system(), record.domain().id(),
                "rent.move_out", now).map(plan -> plan.with(effects));
    }

    private Result<DomainWriter.Plan<Domain>, List<Failure>> planExpiry(DomainRecord record, Instant now) {
        Domain domain = record.domain();
        UUID tenant = Objects.requireNonNull(Objects.requireNonNull(record.rental()).tenant());
        SideEffects effects = SideEffects.builder()
                .send(InboxEntry.of(tenant, Notice.of("yiyundomain.notice.rent_ended").domain(domain), now))
                .send(InboxEntry.of(domain.owner(), Notice.of("yiyundomain.notice.lease_ended").domain(domain)
                        .player("tenant", tenant), now))
                .build();
        return DomainService.plan(ChangeSet.upsert(DomainService.touch(ended(record, now), now)), Actor.system(),
                domain.id(), "rent.expire", now).map(plan -> plan.with(effects));
    }

    /// 租约仍然存在并且已经到期。排队期间可能已经续租或退租。
    private static @Nullable DomainRecord due(DomainSnapshot snapshot, DomainId id, Instant now, Lease expected) {
        DomainRecord record = snapshot.record(id);
        Instant expiresAt = record == null || record.rental() == null ? null : record.rental().expiresAt();
        return expiresAt != null && !expiresAt.isAfter(now) && expected.equals(record.rental().lease()) ? record : null;
    }
}
