/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.lifecycle.Holds;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.MarketListing;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/// 出售与定向转让。
public final class SaleService {

    private final DomainService service;
    private final DomainWriter writer;
    private final TradeDeadlines deadlines;

    public SaleService(DomainService service) {
        this.service = service;
        this.writer = service.writer();
        this.deadlines = new TradeDeadlines(writer, (record, now) -> record.sale() == null ? null : record.sale().expiresAt());
    }

    /// 挂牌。
    ///
    /// @param buyer 为空是公开出售；否则只有这名玩家可以购买，价格为 0 就是赠送
    public CompletableFuture<Result<Domain, List<Failure>>> list(Actor actor, DomainId id, Money price,
                                                                 @Nullable UUID buyer, boolean keepMembers) {
        TradePolicy policy = service.policies().trade();
        return list(actor, id, price, buyer, keepMembers, buyer == null ? policy.listingLifetime() : policy.offerLifetime());
    }

    public CompletableFuture<Result<Domain, List<Failure>>> list(Actor actor, DomainId id, Money price,
                                                                 @Nullable UUID buyer, boolean keepMembers, Duration lifetime) {
        java.util.function.Supplier<CompletableFuture<Result<Domain, List<Failure>>>> local = () -> writer.submit((snapshot, now) -> {
            TradePolicy policy = service.policies().trade();
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain domain = record.domain();
            List<Failure> failures = new ArrayList<>(DomainService.authorize(snapshot, actor, domain, Role.OWNER));
            if (failures.isEmpty()) {
                failures.addAll(service.rules().checkEditable(snapshot, id));
                if (Delivery.blockedSubtree(snapshot, domain)) { failures.add(Delivery.BLOCKED); }
                if (record.rental() != null) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.trade_conflict"));
                }
                if (lifetime.isNegative() || lifetime.getNano() != 0 || lifetime.compareTo(Duration.ofDays(3650)) > 0) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.trade_duration"));
                }
                boolean gift = buyer != null && price.isZero();
                if (!gift) {
                    failures.addAll(service.checkTrade(policy.saleEnabled()));
                    if (!validPrice(policy, price)) {
                        failures.add(new Failure.InvalidRequest("yiyundomain.failure.price_range"));
                    }
                }
                if (domain.owner().equals(buyer)) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.own_domain"));
                }
                // 自己圈的领地不受限制，只限制买来或受赠的。
                if (!actor.bypassChecks() && domain.ownerSince().isAfter(domain.createdAt())
                        && now.isBefore(domain.ownerSince().plus(policy.resaleCooldown()))) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.resale_cooldown"));
                }
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            SaleListing listing = new SaleListing(id, price, keepMembers, MarketListing.open(now, lifetime, buyer));
            SideEffects.Builder effects = SideEffects.builder();
            if (buyer != null) {
                effects.send(InboxEntry.of(buyer, Notice.of("yiyundomain.notice.offer").domain(domain)
                        .player("seller", domain.owner()).money("price", price), now).forOffer(id));
            }
            var listed = DomainService.touch(record.withSale(listing), now);
            return DomainService.plan(ChangeSet.upsert(listed), actor, id, "sale.list", now).map(plan -> plan.with(effects.build()));
        });
        return service.at(id, actor, new DomainAction.Sell(id, price, buyer, keepMembers, lifetime), Domain.class, local);
    }

    private static boolean validPrice(TradePolicy policy, Money price) {
        return !price.isZero() && price.amount().stripTrailingZeros().scale() <= Money.SCALE
                && price.compareTo(policy.minPrice()) >= 0 && price.compareTo(policy.maxPrice()) <= 0;
    }

    public CompletableFuture<Result<Domain, List<Failure>>> reprice(Actor actor, SaleListing expected,
                                                                    Map<DomainId, Long> versions, Money price) {
        DomainId id = expected.domain();
        var quoted = Map.copyOf(versions);
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null || !snapshot.isLocal(record.domain())) { return Result.err(List.of(new Failure.NotFound(id))); }
            if (!record.domain().owner().equals(actor.player())) { return Result.err(List.of(new Failure.NoPermission(id, true))); }
            if (expected.isDirected() || !expected.equals(record.sale()) || !quoted.equals(revisions(snapshot, id))) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.offer_changed")));
            }
            if (expected.listing().expired(now)) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.offer_expired")));
            }
            TradePolicy policy = service.policies().trade();
            List<Failure> failures = new ArrayList<>(service.rules().checkEditable(snapshot, id));
            failures.addAll(service.checkTrade(policy.saleEnabled()));
            if (Delivery.blockedSubtree(snapshot, record.domain())) { failures.add(Delivery.BLOCKED); }
            if (!validPrice(policy, price)) { failures.add(new Failure.InvalidRequest("yiyundomain.failure.price_range")); }
            if (!failures.isEmpty()) { return Result.err(failures); }
            var listing = MarketListing.open(expected.listedAt(), expected.listing().lifetime(), null);
            var changed = new SaleListing(id, price, expected.keepMembers(), listing);
            return DomainService.plan(ChangeSet.upsert(DomainService.touch(record.withSale(changed), now)), actor, id, "sale.reprice", now);
        });
    }

    /// 撤销挂牌。被指定的买家也可以拒绝定向转让。
    public CompletableFuture<Result<Domain, List<Failure>>> withdraw(Actor actor, DomainId id) {
        DomainRecord record = writer.snapshot().record(id);
        return withdraw(actor, id, record == null || record.sale() == null ? null : record.sale().listing().id());
    }

    public CompletableFuture<Result<Domain, List<Failure>>> withdraw(Actor actor, DomainId id, @Nullable UUID expected) {
        return service.at(id, actor, new DomainAction.WithdrawSale(id, expected), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            SaleListing listing = record.sale();
            boolean declined = listing != null && listing.isDirected()
                    && Objects.equals(listing.designatedBuyer(), actor.player());
            List<Failure> failures = declined ? List.of()
                    : DomainService.authorize(snapshot, actor, record.domain(), Role.OWNER);
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            if (listing == null) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.not_listed")));
            }
            if (!listing.listing().id().equals(expected) || declined && listing.listing().expired(now)) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.offer_changed")));
            }
            SideEffects.Builder effects = SideEffects.builder();
            if (declined) {
                effects.send(InboxEntry.of(record.domain().owner(), Notice.of("yiyundomain.notice.offer_declined")
                        .domain(record.domain()).player("buyer", Objects.requireNonNull(actor.player())), now));
            }
            return DomainService.plan(ChangeSet.upsert(DomainService.touch(record.withSale(null), now)), actor, id,
                    declined ? "sale.decline" : "sale.withdraw", now).map(plan -> plan.with(effects.build()));
        }));
    }

    /// 购买，或接受定向转让。
    ///
    /// @param expected 买家在确认页看到的挂牌；期间被修改过就不成交
    /// @param limits   买家的限额档案
    public CompletableFuture<Result<Domain, List<Failure>>> buy(Actor actor, DomainId id, SaleListing expected,
                                                                LimitProfile limits) {
        return buy(actor, id, expected, limits, revisions(writer.snapshot(), id));
    }

    public static Map<DomainId, Long> revisions(DomainSnapshot snapshot, DomainId id) {
        Domain domain = snapshot.domain(id);
        Map<DomainId, Long> versions = new HashMap<>();
        if (domain != null) {
            snapshot.sameOwnerSubtree(domain, _ -> true).forEach(child -> versions.put(child.id(), child.version()));
        }
        return Map.copyOf(versions);
    }

    public CompletableFuture<Result<Domain, List<Failure>>> buy(Actor actor, DomainId id, SaleListing expected,
                                                                 LimitProfile limits, Map<DomainId, Long> revisions) {
        UUID buyer = Objects.requireNonNull(actor.player(), "购买者必须是玩家");
        return service.at(id, actor, new DomainAction.Buy(id, expected, limits, revisions), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain domain = record.domain();
            List<Failure> failures = checkPurchase(snapshot, buyer, record, limits, now);
            if (!revisions.equals(revisions(snapshot, id)) || record.sale() != null && !record.sale().equals(expected)) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.offer_changed"));
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            SaleListing listing = Objects.requireNonNull(record.sale());
            SideEffects.Builder effects = SideEffects.builder();
            boolean gift = listing.price().isZero();
            Money fee = new Money(listing.price().amount().multiply(service.policies().feeRate(domain.owner()))
                    .setScale(Money.SCALE, java.math.RoundingMode.DOWN));
            Notice bought = Notice.of(gift ? "yiyundomain.notice.gift_received" : "yiyundomain.notice.bought")
                    .domain(domain).player("seller", domain.owner());
            Notice sold = Notice.of(gift ? "yiyundomain.notice.gift_accepted" : "yiyundomain.notice.sold")
                    .domain(domain).player("buyer", buyer);
            effects.send(InboxEntry.of(buyer, gift ? bought : bought.money("price", listing.price()), now).asRead());
            effects.send(InboxEntry.of(domain.owner(), gift ? sold
                    : sold.money("price", new Money(listing.price().amount().subtract(fee.amount()))), now));
            List<Payment> payments = gift ? List.of()
                    : List.of(Payment.transfer("sale", buyer, domain.owner(), listing.price(), fee));
            return DomainService.plan(transfer(snapshot, record, buyer, listing.keepMembers(), now), actor, id,
                    gift ? "gift" : "sale", now).map(plan -> plan.with(effects.build()).with(payments).guardQuota(buyer, limits));
        }));
    }

    /// 购买前的预检：挂牌是否有效、买家的限额和余额。可以在任何线程上调用。
    public List<Failure> checkPurchase(DomainSnapshot snapshot, UUID buyer, DomainRecord record, LimitProfile limits) {
        return checkPurchase(snapshot, buyer, record, limits, writer.now());
    }

    private List<Failure> checkPurchase(DomainSnapshot snapshot, UUID buyer, DomainRecord record, LimitProfile limits, Instant now) {
        DomainId id = record.domain().id();
        SaleListing listing = record.sale();
        if (listing != null && listing.listing().expired(now)) {
            return new ArrayList<>(List.of(new Failure.InvalidRequest("yiyundomain.failure.offer_expired")));
        }
        List<Failure> failures = new ArrayList<>();
        if (listing == null) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.not_listed"));
            return failures;
        }
        if (record.domain().owner().equals(buyer)) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.own_domain"));
            return failures;
        }
        if (listing.isDirected() && !buyer.equals(listing.designatedBuyer())) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.not_for_you"));
        }
        TradePolicy policy = service.policies().trade();
        if (!listing.price().isZero()) {
            failures.addAll(service.checkTrade(policy.saleEnabled()));
        }
        if (Delivery.blockedSubtree(snapshot, record.domain())) { failures.add(Delivery.BLOCKED); }
        failures.addAll(service.rules().checkTransfer(snapshot, id, buyer, limits));
        if (policy.checkSize()) {
            failures.addAll(DomainRules.checkSize(record.domain().bounds(), limits));
        }
        failures.addAll(service.checkFunds(buyer, listing.price()));
        return failures;
    }

    /// 管理员直接转让，不需要对方确认。
    public CompletableFuture<Result<Domain, List<Failure>>> assign(Actor actor, DomainId id, UUID owner,
                                                                   boolean keepMembers) {
        return service.at(id, actor, new DomainAction.Assign(id, owner, keepMembers), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            List<Failure> failures = DomainService.requireAdmin(actor, id);
            if (Delivery.blockedSubtree(snapshot, record.domain())) { failures.add(Delivery.BLOCKED); }
            if (record.domain().owner().equals(owner)) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.own_domain"));
            }
            if (record.isLeased()) {
                failures.add(new Failure.Leased(id));
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            SideEffects.Builder effects = SideEffects.builder();
            effects.send(InboxEntry.of(owner, Notice.of("yiyundomain.notice.assigned").domain(record.domain()), now));
            effects.send(InboxEntry.of(record.domain().owner(), Notice.of("yiyundomain.notice.taken")
                    .domain(record.domain()).player("buyer", owner), now));
            return DomainService.plan(transfer(snapshot, record, owner, keepMembers, now), actor, id, "transfer", now)
                    .map(plan -> plan.with(effects.build()));
        }));
    }

    /// 转移所有权：同主人的下级领地一起转移；已经属于别人的子领地不动；
    /// 出租中的子领地租约继续，出租人自然变成新主人；租户自己买下时租约结束。欠费和不活跃是前主人的，不带过去。
    private static ChangeSet transfer(DomainSnapshot snapshot, DomainRecord root, UUID buyer, boolean keepMembers,
                                      Instant now) {
        ChangeSet.Builder changes = ChangeSet.builder();
        RoleBook[] book = {snapshot.roles(buyer)};
        Map<RoleId, MemberRole> copied = new HashMap<>();
        for (Domain domain : snapshot.sameOwnerSubtree(root.domain(), _ -> true)) {
            DomainRecord record = Objects.requireNonNull(snapshot.record(domain.id())).withSale(null).withUpkeep(null);
            boolean isRoot = domain.id().equals(root.domain().id());
            Domain moved = domain.withOwner(buyer, now).amend(editor -> editor.attachments(Holds.awake(domain.attachments())));
            if (isRoot && !domain.isTopLevel()) {
                // 单独卖出的子领地不再受父领地的成员和规则影响。
                moved = moved.amend(editor -> editor.settings(DomainSettings.INDEPENDENT));
            }
            record = record.withDomain(moved);
            record = keepMembers ? record.withoutMember(buyer) : record.withoutMembers();
            Rental rental = record.rental();
            if (rental != null) {
                record = record.withRental(rental.transferredTo(buyer));
            }
            for (Member member : record.members().values()) {
                MemberRole role = snapshot.role(member);
                // 身份归主人所有，换了主人就要带过去，成员的权限才不会变。
                MemberRole same = role == null ? null : copied.computeIfAbsent(role.id(), _ -> adopt(book[0], role));
                if (same != null && book[0].find(same.id()) == null) {
                    book[0] = book[0].with(same);
                }
                record = record.withMember(member.withManager(false).withRole(same == null ? null : same.id()));
            }
            changes.upsert(record);
        }
        if (!book[0].sameContent(snapshot.roles(buyer))) {
            changes.roles(book[0]);
        }
        return changes.build();
    }

    /// 新主人的哪个身份等于 `role`；没有一样的时，返回要加进去的副本。
    private static MemberRole adopt(RoleBook book, MemberRole role) {
        for (MemberRole own : book.roles()) {
            if (own.name().equals(role.name()) && own.rules().equals(role.rules()) && !book.authority().powers().containsKey(own.id().value())) {
                return own;
            }
        }
        return new MemberRole(RoleId.random(), book.unusedName(role.name()), role.icon(), role.rules());
    }

    public CompletableFuture<?> sweep(Instant now) {
        List<CompletableFuture<?>> pending = new ArrayList<>();
        for (DomainRecord record : deadlines.due(now)) {
            if (isExpired(record, now)) {
                pending.add(expire(record.domain().id()));
            }
        }
        return CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new));
    }

    private static boolean isExpired(DomainRecord record, Instant now) {
        return record.sale() != null && record.sale().expiresAt() != null && !record.sale().expiresAt().isAfter(now);
    }

    private CompletableFuture<Result<Domain, List<Failure>>> expire(DomainId id) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null || !isExpired(record, now)) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            SideEffects.Builder effects = SideEffects.builder();
            effects.send(InboxEntry.of(record.domain().owner(), Notice.of("yiyundomain.notice.offer_expired")
                    .domain(record.domain()), now));
            return DomainService.plan(ChangeSet.upsert(DomainService.touch(record.withSale(null), now)), Actor.system(),
                    id, "sale.expire", now).map(plan -> plan.with(effects.build()));
        });
    }
}
