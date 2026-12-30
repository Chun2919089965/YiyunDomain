package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainEconomy;
import static cn.chlchun.yiyundomain.paper.extension.Modifications.view;

import cn.chlchun.yiyundomain.api.DomainEconomy.*;
import cn.chlchun.yiyundomain.api.DomainLimits;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import cn.chlchun.yiyundomain.core.model.MarketListing;
import cn.chlchun.yiyundomain.core.model.LeasePlan;
import cn.chlchun.yiyundomain.core.model.RenewalLimit;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.service.LeaseQuote;
import cn.chlchun.yiyundomain.core.service.LeaseRef;
import cn.chlchun.yiyundomain.core.service.SaleService;
import java.util.List;
import java.util.HashMap;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.jspecify.annotations.Nullable;

record Commerce(YiyunDomainPlatform platform) implements Pricing, Market, Rentals, Maintenance, DomainLimits {
    private Actor actor(UUID player) { return Actor.player(player, platform.names().name(player)); }
    private static Limit cap(int value) { return new Limit(value == Integer.MAX_VALUE ? -1 : value); }
    private static Range range(LimitProfile.Range value) { return new Range(value.min(), cap(value.max())); }

    @Override
    public Profile resolve(UUID player, UUID world) {
        var tier = platform.tier(player);
        var limits = platform.limits(player, world, tier);
        var profile = platform.settings().economy().resolver().profile(tier);
        return new Profile(tier.name(), tier.sources(), range(limits.sizeX()), range(limits.sizeY()), range(limits.sizeZ()),
                limits.minY(), limits.maxY(), cap(limits.maxDepth()), cap(limits.maxSubdomainsPerDomain()), cap(limits.maxDomains()),
                cap(limits.maxDomainsInWorld()), new Limit(limits.areaBudget() == Long.MAX_VALUE ? -1 : limits.areaBudget()),
                cap(limits.maxMembersPerDomain()), cap(limits.maxRoles()), limits.countScope().name(), limits.countSubdomains(),
                limits.minTopLevelDistance(), profile.claimMultiplier(), profile.tradeFeeMultiplier(), profile.upkeepMultiplier(),
                profile.teleportCost().amount());
    }

    @Override
    public Usage usage(UUID player, UUID world) {
        var usage = DomainRules.usage(platform.snapshot(), player, world, platform.limits(player, world));
        return new Usage(usage.count(), usage.here(), usage.area(), usage.active());
    }

    private static Quote quote(DomainService.Quote price) { return new Quote(price.original(), price.total(), price.promotion()); }

    @Override
    public Rates rates(UUID owner, UUID world) {
        var settings = platform.settings();
        var tier = settings.tier(platform.sessions().tier(owner));
        var profile = settings.economy().resolver().profile(tier);
        var policies = platform.service().policies();
        var claim = policies.price();
        var upkeep = policies.upkeep();
        Instant now = platform.writer().now();
        var promotion = platform.service().promotion(platform.snapshot(), owner, world, now);
        boolean flat = claim.modes().of(world) == cn.chlchun.yiyundomain.core.model.ClaimMode.FLAT;
        var sources = new HashMap<>(profile.sources());
        String prefix = "worlds." + platform.network().worldName(world) + ".";
        sources.put("claim-price-per-block", claim.worldPrices().containsKey(world) ? prefix + "claim-price-per-block" : flat && !claim.flatPrice().equals(claim.unitPrice()) ? "claim.flat-price-per-block" : "claim.price-per-block");
        sources.put("upkeep-price-per-block", upkeep.worldPrices().containsKey(world) ? prefix + "upkeep-price-per-block" : flat && !upkeep.flatPrice().equals(upkeep.unitPrice()) ? "upkeep.flat-price-per-block" : "upkeep.price-per-block");
        return new Rates(tier.name(), platform.economyAvailable(), claim.unit(world, flat),
                profile.claimMultiplier(), upkeep.enabled(), upkeep.unit(world, flat),
                profile.upkeepMultiplier(), profile.tradeFeeMultiplier(), policies.feeRate(owner),
                profile.teleportCost().amount(), promotion.active(now), promotion.rate(), promotion.stack(),
                promotion.apply(profile.claimMultiplier(), now), sources);
    }

    @Override
    public PriceBreakdown quoteUnits(UUID owner, UUID world, long units) {
        var result = platform.service().quoteUnits(platform.snapshot(), owner, world, units);
        return new PriceBreakdown(units, result.base().amount(), quote(result.quote()));
    }

    @Override
    public Quote quoteCreate(UUID owner, UUID world, Cuboid bounds) {
        return quote(platform.service().createQuote(platform.snapshot(), owner, world, bounds));
    }

    @Override
    public Quote quoteCreate(UUID owner, UUID world, DomainShape shape) {
        return quote(platform.service().createQuote(platform.snapshot(), owner, world, shape));
    }

    @Override
    public Optional<Quote> quoteResize(UUID actor, DomainId domain, Cuboid bounds) {
        var snapshot = platform.snapshot();
        return snapshot.find(domain).filter(found -> found.shape().regions().size() == 1)
                .map(found -> quote(platform.service().resizeQuote(snapshot, actor(actor), found, bounds)));
    }

    @Override
    public Optional<Quote> quoteResize(UUID actor, DomainId domain, DomainShape shape) {
        var snapshot = platform.snapshot();
        return snapshot.find(domain).map(found -> quote(platform.service().resizeQuote(snapshot, actor(actor), found, shape)));
    }

    @Override
    public Optional<BigDecimal> deleteRefund(UUID actor, DomainId domain) {
        var snapshot = platform.snapshot();
        return snapshot.find(domain).map(found -> platform.service().deleteRefund(snapshot, actor(actor), found).amount());
    }

    @Override
    public Optional<Sale> sale(DomainId domain) {
        var snapshot = platform.snapshot();
        var record = snapshot.record(domain);
        if (record == null || record.sale() == null || record.sale().listing().expired(Instant.now())) { return Optional.empty(); }
        var sale = record.sale();
        return Optional.of(new Sale(domain, sale.price().amount(), Optional.ofNullable(sale.designatedBuyer()), sale.keepMembers(),
                sale.listedAt(), Optional.ofNullable(sale.expiresAt()), sale.listing().id(), SaleService.revisions(snapshot, domain)));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> sell(UUID actor, DomainId domain, BigDecimal price,
                                                                  @Nullable UUID buyer, boolean keepMembers) {
        return view(platform.services().sales().list(actor(actor), domain, new Money(price), buyer, keepMembers));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> sell(UUID actor, DomainId domain, BigDecimal price,
                                                                  @Nullable UUID buyer, boolean keepMembers, Duration lifetime) {
        return view(platform.services().sales().list(actor(actor), domain, new Money(price), buyer, keepMembers, lifetime));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> withdrawSale(UUID actor, DomainId domain) {
        return view(platform.services().sales().withdraw(actor(actor), domain));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> buy(UUID actor, Sale expected) {
        var domain = platform.snapshot().domain(expected.domain());
        if (domain == null) {
            return CompletableFuture.completedStage(Result.err(List.of(new Failure.NotFound(expected.domain()))));
        }
        var offer = listing(expected);
        return view(platform.services().sales().buy(actor(actor), domain.id(), offer, platform.limits(actor, domain.world()), expected.revisions()));
    }

    private static SaleListing listing(Sale expected) {
        return new SaleListing(expected.domain(), new Money(expected.price()), expected.keepMembers(),
                new MarketListing(expected.listingId(), expected.listedAt(), expected.expiresAt().orElse(null), expected.buyer().orElse(null)));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> reprice(UUID actor, Sale expected, BigDecimal price) {
        return view(platform.services().sales().reprice(actor(actor), listing(expected), expected.revisions(), new Money(price)));
    }

    @Override
    public List<DomainView> rentedBy(UUID tenant) {
        return platform.snapshot().rentedBy(tenant).stream().<DomainView>map(record -> record.domain()).toList();
    }

    @Override
    public List<DomainView> letBy(UUID owner) {
        return platform.snapshot().activeOwnedRecords(owner).stream().filter(record -> record.rental() != null)
                .<DomainView>map(record -> record.domain()).toList();
    }

    @Override
    public CompletionStage<List<DomainEconomy.Invoice>> invoices(UUID player, int offset, int limit) {
        return platform.schedulers().query(() -> platform.history().invoices(player, offset, limit).stream()
                .map(row -> new DomainEconomy.Invoice(row.contract(), row.number(), row.name(),
                        row.payee(), row.tenant(), row.from(), row.until(), Money.fromMinor(row.amountMinor()).amount(),
                        Optional.ofNullable(row.status()), Optional.ofNullable(row.endedBy()))).toList());
    }

    @Override
    public Optional<Rental> rental(DomainId domain) {
        var record = platform.snapshot().record(domain);
        if (record == null || record.rental() == null) { return Optional.empty(); }
        var rental = record.rental();
        var listing = rental.listing();
        var lease = rental.lease();
        var plan = rental.plan();
        if (lease == null && rental.expired(Instant.now())) {
            return Optional.empty();
        }
        var options = new LeaseOptions(plan.minimum(), plan.maxContractPeriods(), Optional.ofNullable(plan.stopAt()),
                plan.renewable(), Optional.ofNullable(listing.target()), Optional.of(listing.lifetime()), plan.deposit().amount(),
                plan.compensation().amount(), plan.reclaimAllowed());
        var rules = lease == null ? platform.services().rentals().tenantRules(rental) : lease.rules();
        var offer = new Offer(listing.id(), listing.listedAt(), Optional.ofNullable(listing.deadline()), record.domain().version(),
                rules.values(), plan.grace(), plan.moveOut(), plan.refundOnQuit());
        Terms terms = new Terms(domain, rental.price().amount(), rental.period(), rental.maxPeriods(), rental.autoRenewAllowed(),
                Optional.ofNullable(rental.tenantPreset()).map(TemplateId::value), rental.tenantMemberCap(), rental.autoRelist(), options, Optional.of(offer));
        Contract contract = lease == null ? null : new Contract(lease.contractId(), lease.startedAt(),
                Optional.ofNullable(plan.endsAt(lease.startedAt(), rental.period())), Phase.valueOf(lease.phase().name()),
                Optional.ofNullable(lease.graceUntil()), Optional.ofNullable(lease.moveOutUntil()), lease.invoiceNumber(),
                Optional.ofNullable(lease.limit().remaining()).map(Money::amount), lease.limit().reserve().amount());
        return Optional.of(new Rental(terms, Optional.ofNullable(rental.tenant()), Optional.ofNullable(rental.expiresAt()),
                lease != null && lease.autoRenew(), Optional.ofNullable(contract)));
    }

    @Override
    public Optional<RentQuote> quote(DomainId domain, int periods) {
        var record = platform.snapshot().record(domain);
        if (record == null || record.rental() == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(LeaseQuote.calculate(record.rental(), Instant.now(), periods))
                .map(price -> new RentQuote(price.from(), price.until(), price.amount().amount(), periods));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> autoRenew(UUID actor, DomainId domain, boolean enabled,
                                                                       @Nullable BigDecimal budget, BigDecimal reserve) {
        var limit = new RenewalLimit(budget == null ? null : new Money(budget), new Money(reserve));
        return view(platform.services().rentals().setAutoRenew(actor(actor), domain, enabled, limit, LeaseRef.of(platform.snapshot().record(domain))));
    }

    private static cn.chlchun.yiyundomain.core.model.Rental terms(Terms terms) {
        LeaseOptions options = terms.options();
        Offer offer = terms.offer().orElse(null);
        MarketListing listing = offer == null ? MarketListing.open(options.listingLifetime().isPresent() ? Instant.now() : Instant.EPOCH,
                options.listingLifetime().orElse(Duration.ZERO), options.target().orElse(null))
                : new MarketListing(offer.listingId(), offer.listedAt(), offer.deadline().orElse(null), options.target().orElse(null));
        LeasePlan plan = new LeasePlan(options.minimumPeriods(), options.contractPeriods(), options.stopAt().orElse(null), options.renewable(),
                offer == null ? Duration.ZERO : offer.grace(), offer == null ? Duration.ZERO : offer.moveOut(), offer != null && offer.refundOnQuit(),
                new Money(options.deposit()), new Money(options.compensation()), options.reclaimAllowed());
        return cn.chlchun.yiyundomain.core.model.Rental.terms(terms.domain(), new Money(terms.price()), terms.period(), terms.maxPeriods(),
                terms.allowAutoRenew(), terms.preset().map(TemplateId::new).orElse(null), terms.memberCap(), terms.autoRelist()).offered(listing, plan);
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> list(UUID actor, Terms terms) {
        return view(platform.services().rentals().list(actor(actor), terms(terms)));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> withdrawRental(UUID actor, DomainId domain) {
        return view(platform.services().rentals().withdraw(actor(actor), domain));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> rent(UUID actor, Terms expected, int periods, boolean autoRenew) {
        if (expected.offer().isEmpty()) {
            return CompletableFuture.completedStage(Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.offer_changed"))));
        }
        Offer offer = expected.offer().get();
        return view(platform.services().rentals().rent(actor(actor), terms(expected), periods, autoRenew, offer.revision(), RuleSet.of(offer.permissions())));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> renew(UUID actor, DomainId domain, int periods) {
        return view(platform.services().rentals().renew(actor(actor), domain, periods));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> autoRenew(UUID actor, DomainId domain, boolean enabled) {
        return view(platform.services().rentals().setAutoRenew(actor(actor), domain, enabled));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> addGuest(UUID actor, DomainId domain, UUID player) {
        var found = platform.snapshot().domain(domain);
        if (found == null) {
            return CompletableFuture.completedStage(Result.err(List.of(new Failure.NotFound(domain))));
        }
        return view(platform.services().rentals().addGuest(actor(actor), domain, player, platform.limits(found)));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> removeGuest(UUID actor, DomainId domain, UUID player) {
        return view(platform.services().rentals().removeGuest(actor(actor), domain, player));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> quit(UUID actor, DomainId domain) {
        return view(platform.services().rentals().quit(actor(actor), domain));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> reclaim(UUID actor, DomainId domain) {
        return view(platform.services().rentals().reclaim(actor(actor), domain));
    }

    @Override
    public Optional<Upkeep> status(DomainId domain) {
        var snapshot = platform.snapshot();
        var record = snapshot.record(domain);
        if (record == null) { return Optional.empty(); }
        var upkeep = record.upkeep();
        return Optional.of(new Upkeep(platform.services().upkeep().cost(snapshot, record.domain()).amount(),
                upkeep == null ? BigDecimal.ZERO : upkeep.arrears().amount(),
                Optional.ofNullable(upkeep == null ? null : upkeep.nextChargeAt()), upkeep != null && upkeep.exempt()));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> pay(UUID actor, DomainId domain) {
        return view(platform.services().upkeep().pay(actor(actor), domain));
    }
}
