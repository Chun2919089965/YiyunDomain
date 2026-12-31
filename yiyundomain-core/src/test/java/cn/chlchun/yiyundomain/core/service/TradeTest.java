/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.CAROL;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.DAVE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.InactivityPolicy;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.economy.Policies;
import cn.chlchun.yiyundomain.core.economy.PricePolicy;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.economy.UpkeepPolicy;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.MailPolicy;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.model.ClaimModes;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.LeasePlan;
import cn.chlchun.yiyundomain.core.model.MarketListing;
import cn.chlchun.yiyundomain.core.model.RenewalLimit;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.core.testing.TestTreasury;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// 验证出售、出租、维护费、长期离线处理与收件箱之间的业务流程。
class TradeTest {

    private static final class MovingClock extends Clock {
        volatile Instant now = NOW;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static final class RecordingStore implements DomainStore {
        final List<Commit> commits = new CopyOnWriteArrayList<>();
        volatile boolean failing;

        @Override
        public List<DomainRecord> loadAll() {
            return List.of();
        }

        @Override
        public void commit(DomainSnapshot before, Commit commit) throws StoreException {
            if (failing) {
                throw new StoreException("disk full", new java.io.IOException());
            }
            commits.add(commit);
        }
    }

    private static final UpkeepPolicy UPKEEP = new UpkeepPolicy(true, ClaimModes.FLAT, BigDecimal.ONE, Map.of(),
            ZoneId.of("UTC"), LocalTime.of(4, 0), null, Duration.ofDays(3), Duration.ofHours(1), false);
    private static final TradePolicy TRADE = new TradePolicy(true, true, Money.of("10"), Money.of("100000"),
            new BigDecimal("0.1"), Duration.ofDays(2), Duration.ofDays(7), false, Duration.ofDays(1), false);

    private final MovingClock clock = new MovingClock();
    private final RecordingStore store = new RecordingStore();
    private final TestTreasury bank = new TestTreasury();
    private final Mailbox mailbox = new Mailbox();
    private DomainWriter writer;
    private DomainService service;
    private SaleService sales;
    private RentalService rentals;
    private UpkeepService upkeep;
    private InactivityService inactivity;
    private MailService mail;

    @BeforeEach
    void start() {
        writer = new DomainWriter(store, Fixtures.empty(), clock, 64, bank, mailbox);
        service = new DomainService(writer, SERVER, DomainRules.defaults());
        service.policies(policies(UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED));
        sales = new SaleService(service);
        rentals = new RentalService(service);
        upkeep = new UpkeepService(service, NOW);
        inactivity = new InactivityService(service);
        mail = new MailService(service);
        writer.start();
        for (UUID player : List.of(ALICE, BOB, CAROL)) {
            bank.set(player, "1000");
        }
    }

    @AfterEach
    void stop() throws InterruptedException {
        assertTrue(writer.stop(Duration.ofSeconds(10)));
    }

    private static Policies policies(UpkeepPolicy upkeep, InactivityPolicy inactivity) {
        return new Policies(PricePolicy.FREE, TRADE, upkeep, inactivity, MailPolicy.DEFAULT, _ -> BigDecimal.ONE);
    }

    private static Actor actor(UUID player) {
        return Actor.player(player, player.toString());
    }

    private static <T> T ok(CompletableFuture<Result<T, List<Failure>>> future) {
        Result<T, List<Failure>> result = future.join();
        assertTrue(result.isOk(), result::toString);
        return result.value();
    }

    private static void fails(String reason, CompletableFuture<? extends Result<?, List<Failure>>> future) {
        assertTrue(future.join().error().contains(new Failure.InvalidRequest("yiyundomain.failure." + reason)),
                () -> future.join().toString());
    }

    private Domain create(UUID owner, String name, Cuboid bounds) {
        return ok(service.create(actor(owner), name, owner, WORLD, bounds, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
    }

    private Domain now(Domain domain) {
        return writer.snapshot().find(domain.id()).orElseThrow();
    }

    private DomainRecord record(Domain domain) {
        return writer.snapshot().record(domain.id());
    }

    private boolean allowed(Domain domain, UUID player, FlagKey flag) {
        return writer.snapshot().explainPrivilege(now(domain), player, flag).allowed();
    }

    private void after(Duration duration) {
        clock.now = clock.now.plus(duration);
    }

    private List<String> letters(UUID player) {
        return mailbox.inbox(player).stream().map(entry -> entry.notice().key().replace("yiyundomain.notice.", "")).toList();
    }

    private void balances(String alice, String bob) {
        assertEquals(0, new BigDecimal(alice).compareTo(bank.balance(ALICE)), "Alice " + bank.balance(ALICE));
        assertEquals(0, new BigDecimal(bob).compareTo(bank.balance(BOB)), "Bob " + bank.balance(BOB));
    }

    // ———————————————————————— 价格 ————————————————————————

    @Test
    void floorsSettleOnceAndRefundOnlyTheirOwnShare() {
        price("1", "1", "1");
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        var floors = new DomainService.Floors(Draft.Parent.of(town), 0, 5, 2, 1, "unit_{n}", DomainSettings.DEFAULT);
        var quote = service.previewFloors(writer.snapshot(), actor(ALICE), floors, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD, NOW).value();
        assertEquals(Money.of("200"), quote.total());
        fails("price_changed", service.createFloors(actor(ALICE), floors, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD, Money.of("100")));
        store.failing = true;
        assertFalse(service.createFloors(actor(ALICE), floors, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD, quote.total()).join().isOk());
        store.failing = false;
        balances("900", "1000");
        assertTrue(writer.snapshot().children(town.id()).isEmpty());
        ok(service.createFloors(actor(ALICE), floors, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD, quote.total()));
        balances("700", "1000");
        assertEquals(Money.of("100"), record(town).spent());
        for (String name : List.of("unit_1", "unit_2")) {
            Domain floor = writer.snapshot().byName(name).orElseThrow();
            assertEquals(Money.of("100"), record(floor).spent());
            ok(service.delete(actor(ALICE), floor.id()));
            balances(name.equals("unit_1") ? "800" : "900", "1000");
        }
        writer.addGate((_, commit) -> Result.ok(commit.with(List.<Payment>of())));
        fails("price_changed", service.createFloors(actor(ALICE), floors, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD, quote.total()));
        balances("900", "1000");
        assertTrue(writer.snapshot().children(town.id()).isEmpty());
    }

    @Test
    void eachCommitQuotesOnceAndRechecksThePreviewPrice() {
        price("1", "1", "1");
        AtomicInteger quotes = new AtomicInteger();
        service.policies(new Policies(service.prices(), TRADE, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED,
                MailPolicy.DEFAULT, _ -> BigDecimal.ONE, _ -> {
                    quotes.incrementAndGet();
                    return BigDecimal.ONE;
                }, _ -> BigDecimal.ONE, Policies.Promotion.NONE));
        Cuboid bounds = column(0, 0, 9, 9);
        fails("price_changed", service.create(actor(ALICE), "town", ALICE, WORLD, bounds, RuleSet.EMPTY,
                LimitProfile.UNLIMITED, WorldBounds.OVERWORLD, true, BigDecimal.TEN));
        assertEquals(1, quotes.get());
        balances("1000", "1000");
        Domain town = create(ALICE, "town", bounds);
        assertEquals(2, quotes.get());
        resize(actor(ALICE), town, column(0, 0, 19, 9));
        assertEquals(3, quotes.get());
        balances("800", "1000");
    }

    @Test
    void addonPricesAffectPreviewSettlementAndRefundUntilUnregistered() {
        price("1", "1", "1");
        var bounds = column(0, 0, 9, 9);
        var expanded = column(0, 0, 19, 9);
        var discount = service.priceModifier((player, world, resize, amount) ->
                amount.multiply(resize ? new BigDecimal("0.25") : new BigDecimal("0.50")));
        assertEquals(0, service.createQuote(writer.snapshot(), ALICE, WORLD, bounds).total().compareTo(new BigDecimal("50")));
        Domain town = create(ALICE, "town", bounds);
        balances("950", "1000");
        assertEquals(0, service.resizePrice(writer.snapshot(), actor(ALICE), town, expanded).compareTo(new BigDecimal("25")));
        resize(actor(ALICE), town, expanded);
        balances("925", "1000");
        discount.close();
        ok(service.delete(actor(ALICE), town.id()));
        balances("1000", "1000");
        assertEquals(0, service.createQuote(writer.snapshot(), ALICE, WORLD, bounds).total().compareTo(new BigDecimal("100")));
    }

    @Test
    void unitEstimateIncludesWorldTiersSurchargeAndDiscountWithoutBilling() {
        create(ALICE, "first", column(0, 0, 9, 9));
        var price = new PricePolicy(ClaimModes.FLAT, BigDecimal.ONE, Map.of(WORLD, new BigDecimal("2")),
                List.of(new PricePolicy.Tier(50, BigDecimal.ONE), new PricePolicy.Tier(80, new BigDecimal("1.5"))),
                new BigDecimal("0.1"), BigDecimal.ZERO, PricePolicy.Refunds.NONE);
        service.policies(new Policies(price, TRADE, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED,
                MailPolicy.DEFAULT, _ -> BigDecimal.ONE, _ -> new BigDecimal("0.8"), _ -> BigDecimal.ONE, Policies.Promotion.NONE));
        var estimate = service.quoteUnits(writer.snapshot(), ALICE, WORLD, 100);
        assertEquals(Money.of("250"), estimate.base());
        assertEquals(0, new BigDecimal("275").compareTo(estimate.quote().original()));
        assertEquals(0, new BigDecimal("220").compareTo(estimate.quote().total()));
        var bounds = column(20, 20, 29, 29);
        assertEquals(estimate.quote(), service.createQuote(writer.snapshot(), ALICE, WORLD, bounds));
        balances("1000", "1000");
        create(ALICE, "second", bounds);
        balances("780", "1000");
    }

    @Test
    void profilesAndPromotionsChargeThePreviewAndRefundOnlyWhatWasPaid() {
        price("1", "1", "1");
        var sale = new Policies.Promotion(true, "sale", new BigDecimal("0.5"), true, NOW, NOW.plusSeconds(60));
        service.policies(new Policies(service.prices(), TRADE, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED,
                MailPolicy.DEFAULT, _ -> BigDecimal.ONE, _ -> new BigDecimal("0.8"), _ -> BigDecimal.ONE, sale));
        var bounds = column(0, 0, 9, 9);
        var preview = service.createQuote(writer.snapshot(), ALICE, WORLD, bounds);
        var estimate = service.quoteUnits(writer.snapshot(), ALICE, WORLD, 100);
        assertEquals(Money.of("100"), estimate.base());
        assertEquals(preview, estimate.quote());
        assertEquals("sale", preview.promotion());
        assertEquals(0, preview.total().compareTo(new BigDecimal("40")));
        Domain town = create(ALICE, "town", bounds);
        balances("960", "1000");
        var expanded = column(0, 0, 19, 9);
        var expected = service.resizePrice(writer.snapshot(), actor(ALICE), town, expanded);
        after(Duration.ofSeconds(60));
        fails("price_changed", service.resize(actor(ALICE), town.id(), expanded, null, LimitProfile.UNLIMITED,
                WorldBounds.OVERWORLD, expected));
        balances("960", "1000");
        resize(actor(ALICE), town, expanded);
        balances("880", "1000");
        assertEquals(0, record(town).spent().compareTo(Money.of("120")));
        price("20", "1", "1");
        ok(service.delete(actor(ALICE), town.id()));
        balances("1000", "1000");
    }

    @Test
    void bestPromotionDoesNotStackAndFeeBelongsToSeller() {
        var sale = new Policies.Promotion(true, "sale", new BigDecimal("0.7"), false, NOW, NOW.plusSeconds(60));
        assertEquals(new BigDecimal("0.7"), sale.apply(new BigDecimal("0.8"), NOW));
        assertEquals(new BigDecimal("0.6"), sale.apply(new BigDecimal("0.6"), NOW));
        assertEquals(BigDecimal.ONE, sale.apply(BigDecimal.ONE, NOW.minusSeconds(1)));
        assertEquals(BigDecimal.ONE, sale.apply(BigDecimal.ONE, NOW.plusSeconds(60)));
        service.policies(new Policies(PricePolicy.FREE, TRADE, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED,
                MailPolicy.DEFAULT, _ -> BigDecimal.ONE, _ -> BigDecimal.ONE,
                player -> player.equals(ALICE) ? new BigDecimal("0.5") : BigDecimal.ONE, sale));
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(sales.list(actor(ALICE), town.id(), Money.of("100"), null, false));
        ok(sales.buy(actor(BOB), town.id(), record(town).sale(), LimitProfile.UNLIMITED));
        balances("1095", "900");
    }

    @Test
    void creationResizeAndDeletionAreChargedOnceAndRefundedWhenTheDatabaseFails() {
        price("1", "0.5", "0.5");
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        balances("900", "1000");
        ok(service.resize(actor(ALICE), town.id(), column(0, 0, 19, 9), null, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
        balances("800", "1000");
        ok(service.resize(actor(ALICE), town.id(), column(0, 0, 9, 9), null, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
        balances("850", "1000");

        // 买不起：什么都不发生。
        List<Failure> poor = service.create(actor(ALICE), "big", ALICE, WORLD, column(100, 0, 199, 99),
                LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).join().error();
        assertEquals(List.of(new Failure.InsufficientFunds(new BigDecimal("10000.00"), new BigDecimal("850.00"))), poor);
        store.failing = true;
        assertFalse(service.create(actor(ALICE), "small", ALICE, WORLD, column(100, 0, 109, 9),
                LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).join().isOk());
        balances("850", "1000");
        store.failing = false;

        ok(service.delete(actor(ALICE), town.id()));
        balances("900", "1000");
        // 没有经济插件时一律免费。
        bank.available(false);
        create(ALICE, "free", column(0, 0, 499, 499));
        balances("900", "1000");
    }

    private void price(String perBlock, String delete, String shrink) {
        service.policies(new Policies(new PricePolicy(ClaimModes.FLAT, new BigDecimal(perBlock), Map.of(), List.of(), BigDecimal.ZERO,
                BigDecimal.ONE, new PricePolicy.Refunds(new BigDecimal(delete), new BigDecimal(shrink))), TRADE, UpkeepPolicy.DISABLED,
                InactivityPolicy.DISABLED, MailPolicy.DEFAULT, _ -> BigDecimal.ONE));
    }

    @Test
    void renamingAFlatRegionKeepsThePaidCostAndDoesNotPayOrRefund() {
        price("1", "1", "1");
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        balances("900", "1000");
        price("5", "1", "1");
        var named = town.shape().rename(1, "Garden");
        var changed = ok(service.reshape(actor(ALICE), town.id(), named, town.version(), LimitProfile.UNLIMITED,
                WorldBounds.OVERWORLD, BigDecimal.ZERO));
        assertEquals(named, changed.shape());
        assertEquals(Money.of("100"), record(changed).spent());
        balances("900", "1000");
        var expanded = named.rename(1, "Shop").resize(1, column(0, 0, 9, 10));
        assertFalse(service.reshape(actor(ALICE), town.id(), expanded, changed.version(), LimitProfile.UNLIMITED,
                WorldBounds.OVERWORLD, BigDecimal.ZERO).join().isOk());
        assertEquals(named, now(town).shape());
    }

    private void resize(Actor actor, Domain domain, Cuboid bounds) {
        ok(service.resize(actor, domain.id(), bounds, null, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
    }

    /// 退的是实际花的钱：免费时圈的地以后有了价格也不能换钱，涨价之后删掉赚不到，降价、免费之后也不少退。
    @Test
    void refundsFollowWhatWasPaidNotTodaysPrice() {
        price("0", "1", "1");
        Domain free = create(ALICE, "free", column(0, 0, 9, 9));
        price("1", "1", "1");
        Domain cheap = create(ALICE, "cheap", column(20, 0, 29, 9));
        balances("900", "1000");
        price("5", "1", "1");
        assertTrue(service.deleteRefund(writer.snapshot(), actor(ALICE), now(free)).isZero());
        ok(service.delete(actor(ALICE), free.id()));
        balances("900", "1000");
        // 只有后来扩大的部分按新价格付过钱。
        resize(actor(ALICE), cheap, column(20, 0, 29, 10));
        balances("850", "1000");
        assertEquals(Money.of("150.00"), record(cheap).spent());
        price("0", "0.8", "0.5");
        assertEquals(Money.of("120.00"), service.deleteRefund(writer.snapshot(), actor(ALICE), now(cheap)));
        resize(actor(ALICE), cheap, column(20, 0, 24, 10));
        assertEquals(Money.of("75.00"), record(cheap).spent());
        balances("887.50", "1000");
        ok(service.delete(actor(ALICE), cheap.id()));
        balances("947.50", "1000");
    }

    /// 比例是 0 时不退，但去掉的那部分花费也要划掉，不能先缩小再删除多拿。
    @Test
    void shrinkingWithoutARefundStillUsesUpTheMoney() {
        price("1", "1", "0");
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        resize(actor(ALICE), town, column(0, 0, 4, 9));
        balances("900", "1000");
        ok(service.delete(actor(ALICE), town.id()));
        balances("950", "1000");
    }

    /// 附属插件改了价格：按实际收的记。
    @Test
    void thePriceChangedByAnAddonIsWhatIsRefunded() {
        price("1", "1", "1");
        writer.addGate((_, commit) -> Result.ok(commit.history().action().equals("create")
                ? commit.with(commit.payments().stream().map(payment -> Payment.charge(payment.kind(), payment.from(), Money.of("30"))).toList()) : commit));
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        balances("970", "1000");
        assertEquals(Money.of("30"), record(town).spent());
        ok(service.delete(actor(ALICE), town.id()));
        balances("1000", "1000");
    }

    /// 买来的领地按当初圈地花的钱退，不按成交价，两个人倒手刷不出钱。
    @Test
    void aBoughtDomainRefundsTheClaimNotThePurchase() {
        price("1", "0.5", "0.5");
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(sales.list(actor(ALICE), town.id(), Money.of("800"), null, false));
        ok(sales.buy(actor(BOB), town.id(), record(town).sale(), LimitProfile.UNLIMITED));
        BigDecimal before = bank.balance(BOB);
        assertEquals(Money.of("50.00"), service.deleteRefund(writer.snapshot(), actor(BOB), now(town)));
        ok(service.delete(actor(BOB), town.id()));
        assertEquals(0, bank.balance(BOB).compareTo(before.add(new BigDecimal("50"))));
    }

    /// 管理员绕过模式、上级领地的主人都拿不到别人花的钱；没有退的留在账上，主人自己删除时照样能退。
    @Test
    void onlyTheOwnerIsRefunded() {
        price("1", "1", "1");
        Domain city = create(ALICE, "city", column(0, 0, 19, 19));
        Domain shop = create(ALICE, "shop", column(0, 0, 9, 9));
        ok(sales.assign(actor(DAVE).withBypass(), shop.id(), BOB, false));
        balances("500", "1000");
        // 沿用上级的成员之后，上级的主人也能调整它。
        ok(service.setSettings(actor(BOB), shop.id(), DomainSettings.DEFAULT));
        resize(actor(ALICE), shop, column(0, 0, 4, 9));
        resize(actor(BOB).withBypass(), shop, column(0, 0, 3, 9));
        balances("500", "1000");
        assertEquals(Money.of("100.00"), record(shop).spent());
        ok(service.delete(actor(BOB), shop.id()));
        balances("500", "1100");
        ok(service.delete(actor(ALICE), city.id()));
        balances("900", "1100");
    }

    // ———————————————————————— 维护费 ————————————————————————

    /// 扣费 → 余额不足冻结 → 补缴解冻。
    @Test
    void upkeepIsChargedFreezesOnArrearsAndThawsWhenPaid() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        Domain annex = create(ALICE, "annex", column(0, 0, 4, 4));
        service.policies(policies(UPKEEP, InactivityPolicy.DISABLED));
        upkeep.sweep(clock.now).join();
        assertEquals(Instant.parse("2026-12-21T04:00:00Z"), record(town).upkeep().nextChargeAt());
        after(Duration.ofHours(5));
        upkeep.sweep(clock.now).join();
        balances("900", "1000");
        // 同一个周期不会重复扣。
        upkeep.sweep(clock.now).join();
        balances("900", "1000");

        bank.set(ALICE, "30");
        after(Duration.ofDays(1));
        upkeep.sweep(clock.now).join();
        balances("30", "1000");
        assertEquals(Set.of(FreezeReason.UPKEEP), now(town).freezeReasons());
        assertEquals(DomainState.FROZEN, now(annex).state());
        assertEquals(Money.of("100.00"), record(town).upkeep().arrears());
        assertEquals("upkeep_unpaid", letters(ALICE).getFirst());

        // 欠费期间不再累计；钱不够补缴时仍然冻结。
        after(Duration.ofDays(1));
        upkeep.sweep(clock.now).join();
        assertEquals(Money.of("100.00"), record(town).upkeep().arrears());
        assertFalse(upkeep.pay(actor(ALICE), town.id()).join().isOk());
        assertEquals(DomainState.FROZEN, now(town).state());
        // 路人不能代缴，管理者可以。
        assertFalse(upkeep.pay(actor(BOB), town.id()).join().isOk());
        bank.set(ALICE, "150");
        ok(upkeep.pay(actor(ALICE), town.id()));
        balances("50", "1000");
        assertEquals(DomainState.ACTIVE, now(town).state());
        assertEquals(DomainState.ACTIVE, now(annex).state());
        assertFalse(record(town).upkeep().inArrears());
    }

    /// 冻结原因叠加时逐个解除。
    @Test
    void stackedFreezeReasonsAreRemovedOneByOne() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        service.policies(policies(UPKEEP, new InactivityPolicy(true, Duration.ofDays(1), Duration.ofDays(30))));
        upkeep.sweep(clock.now).join();
        bank.set(ALICE, "0");
        after(Duration.ofDays(1));
        upkeep.sweep(clock.now).join();
        inactivity.sweep(clock.now, _ -> NOW).join();
        Actor admin = actor(DAVE).withBypass();
        ok(service.freeze(admin, town.id()));
        assertEquals(EnumSet.allOf(FreezeReason.class), now(town).freezeReasons());

        bank.set(ALICE, "500");
        ok(upkeep.pay(actor(ALICE), town.id()));
        assertEquals(Set.of(FreezeReason.INACTIVE, FreezeReason.ADMIN), now(town).freezeReasons());
        assertEquals(DomainState.FROZEN, now(town).state());
        inactivity.returned(ALICE).join();
        assertEquals(Set.of(FreezeReason.ADMIN), now(town).freezeReasons());
        ok(service.unfreeze(admin, town.id()));
        assertEquals(DomainState.ACTIVE, now(town).state());
    }

    /// 管理员解冻不管是什么原因都能解开，下一次检查也不会马上又冻结。
    @Test
    void administratorsCanLiftEveryKindOfFreeze() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        Domain annex = create(ALICE, "annex", column(0, 0, 4, 4));
        InactivityPolicy away = new InactivityPolicy(true, Duration.ofDays(30), Duration.ofDays(5));
        service.policies(policies(UPKEEP, away));
        upkeep.sweep(clock.now).join();
        bank.set(ALICE, "0");
        after(Duration.ofDays(31));
        upkeep.sweep(clock.now).join();
        inactivity.sweep(clock.now, _ -> NOW).join();
        Actor admin = actor(DAVE).withBypass();
        ok(service.freeze(admin, town.id()));
        assertEquals(EnumSet.allOf(FreezeReason.class), now(town).freezeReasons());
        fails("frozen_by_parent", service.unfreeze(admin, annex.id()));
        assertFalse(service.unfreeze(actor(ALICE), town.id()).join().isOk());

        ok(service.unfreeze(admin, town.id()));
        assertEquals(DomainState.ACTIVE, now(town).state());
        assertEquals(DomainState.ACTIVE, now(annex).state());
        assertFalse(record(town).upkeep().inArrears());
        inactivity.sweep(clock.now, _ -> NOW).join();
        assertEquals(DomainState.ACTIVE, now(town).state(), "不活跃重新计时");
        after(Duration.ofDays(30));
        inactivity.sweep(clock.now, _ -> NOW).join();
        assertEquals(Set.of(FreezeReason.INACTIVE), now(town).freezeReasons());
        // 豁免之后立刻解冻。
        ok(inactivity.setExempt(admin, town.id(), true));
        assertEquals(DomainState.ACTIVE, now(town).state());
    }

    /// 换主人之后，前主人的欠费和不活跃不再冻结这块领地。
    @Test
    void transferringAFrozenDomainLeavesTheOldOwnersDebtsBehind() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        Domain annex = create(ALICE, "annex", column(0, 0, 4, 4));
        service.policies(policies(UPKEEP, new InactivityPolicy(true, Duration.ofDays(1), Duration.ofDays(30))));
        upkeep.sweep(clock.now).join();
        bank.set(ALICE, "0");
        after(Duration.ofDays(1));
        upkeep.sweep(clock.now).join();
        inactivity.sweep(clock.now, _ -> NOW).join();
        assertEquals(Set.of(FreezeReason.UPKEEP, FreezeReason.INACTIVE), now(annex).freezeReasons());
        ok(sales.assign(actor(DAVE).withBypass(), town.id(), BOB, false));
        assertEquals(DomainState.ACTIVE, now(town).state());
        assertEquals(DomainState.ACTIVE, now(annex).state());
    }

    /// 欠着维护费删除领地：退款先抵欠费。
    @Test
    void deletingInArrearsSettlesTheDebtFirst() {
        PricePolicy prices = new PricePolicy(ClaimModes.FLAT, BigDecimal.ONE, Map.of(), List.of(),
                BigDecimal.ZERO, BigDecimal.ONE, new PricePolicy.Refunds(new BigDecimal("0.5"), new BigDecimal("0.5")));
        service.policies(new Policies(prices, TRADE, UPKEEP, InactivityPolicy.DISABLED, MailPolicy.DEFAULT, _ -> BigDecimal.ONE));
        Domain big = create(ALICE, "big", column(0, 0, 9, 29));
        ok(service.resize(actor(ALICE), big.id(), column(0, 0, 9, 9), null, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
        upkeep.sweep(clock.now).join();
        bank.set(ALICE, "0");
        after(Duration.ofDays(1));
        upkeep.sweep(clock.now).join();
        // 面积 100：删除退 50，欠费 100。欠得更多时不退，也不倒扣。
        assertEquals(Money.of("100.00"), DomainService.arrears(writer.snapshot(), now(big)));
        assertEquals(Money.ZERO, service.deleteRefund(writer.snapshot(), actor(ALICE), now(big)));
        ok(service.delete(actor(ALICE), big.id()));
        balances("0", "1000");
    }

    /// 宽限期过后归档：其他人的子领地挂到最近的未归档祖先下，租约终止并退款。
    @Test
    void longArrearsArchiveTheDomainAndKeepOtherPeoplesChildren() {
        Domain city = create(CAROL, "city", column(0, 0, 99, 99));
        Domain town = create(CAROL, "town", column(0, 0, 49, 49));
        Domain shop = create(CAROL, "shop", column(0, 0, 9, 9));
        Domain flat = create(CAROL, "flat", column(20, 20, 29, 29));
        ok(sales.list(actor(CAROL), town.id(), Money.of("100"), null, false));
        ok(sales.buy(actor(ALICE), town.id(), record(town).sale(), LimitProfile.UNLIMITED));
        assertEquals(ALICE, now(shop).owner());
        after(Duration.ofDays(3));
        ok(sales.list(actor(ALICE), shop.id(), Money.of("10"), null, false));
        ok(sales.buy(actor(BOB), shop.id(), record(shop).sale(), LimitProfile.UNLIMITED));
        ok(rentals.list(actor(ALICE), Rental.terms(flat.id(), Money.of("70"), Duration.ofDays(7), 4, true, null, 0, true)));
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, false));

        service.policies(policies(UPKEEP, InactivityPolicy.DISABLED));
        ok(upkeep.setExempt(actor(DAVE).withBypass(), city.id(), true));
        upkeep.sweep(clock.now).join();
        bank.set(ALICE, "0");
        after(Duration.ofDays(1));
        upkeep.sweep(clock.now).join();
        assertEquals(DomainState.FROZEN, now(town).state());
        // 冻结期间租约照常。
        assertTrue(record(flat).isLeased());
        BigDecimal before = bank.balance(BOB);
        after(Duration.ofDays(3));
        upkeep.sweep(clock.now).join();
        assertEquals(DomainState.ARCHIVED, now(town).state());
        assertEquals(DomainState.ARCHIVED, now(flat).state());
        assertEquals(city.id(), now(shop).parentId());
        assertEquals(1, now(shop).depth());
        assertEquals(DomainState.ACTIVE, now(shop).state());
        // 出租人没钱退，由服务器垫付，租户不吃亏：7 天里还剩约 3 天。期间 Bob 自己的商铺也交了维护费。
        assertFalse(record(flat).isLeased());
        assertTrue(letters(BOB).contains("lease_cancelled"));
        Payment refund = store.commits.stream().flatMap(commit -> commit.payments().stream())
                .filter(payment -> payment.kind().equals("rent.refund")).findFirst().orElseThrow();
        assertEquals(Money.of("30.00"), refund.amount());
        assertEquals(1, bank.balance(BOB).compareTo(before.subtract(new BigDecimal("400"))));

        // 恢复之后不会因为旧账立刻又被归档。
        ok(service.restore(actor(DAVE).withBypass(), town.id(), WorldBounds.OVERWORLD));
        upkeep.sweep(clock.now).join();
        assertEquals(DomainState.ACTIVE, now(town).state());
        assertEquals(town.id(), now(shop).parentId());
    }

    @Test
    void missedPeriodsAreSkippedUnlessConfiguredAndForeignSubdomainsPayForThemselves() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        Domain shop = create(ALICE, "shop", column(0, 0, 4, 9));
        ok(sales.list(actor(ALICE), shop.id(), Money.of("10"), null, false));
        ok(sales.buy(actor(BOB), shop.id(), record(shop).sale(), LimitProfile.UNLIMITED));
        bank.set(ALICE, "1000");
        bank.set(BOB, "1000");
        service.policies(policies(UPKEEP, InactivityPolicy.DISABLED));
        assertEquals(Money.of("50.00"), upkeep.cost(writer.snapshot(), now(town)));
        assertEquals(Money.of("50.00"), upkeep.cost(writer.snapshot(), now(shop)));
        upkeep.sweep(clock.now).join();
        // 停服三天后重新启动。
        after(Duration.ofDays(3));
        new UpkeepService(service, clock.now).sweep(clock.now).join();
        balances("1000", "1000");
        UpkeepPolicy missed = new UpkeepPolicy(true, UPKEEP.modes(), UPKEEP.unitPrice(), Map.of(), UPKEEP.zone(),
                UPKEEP.time(), null, UPKEEP.grace(), UPKEEP.reminder(), true);
        service.policies(policies(missed, InactivityPolicy.DISABLED));
        after(Duration.ofDays(3));
        new UpkeepService(service, clock.now).sweep(clock.now).join();
        balances("850", "850");
        ok(upkeep.setExempt(actor(DAVE).withBypass(), town.id(), true));
        assertEquals(Money.ZERO, upkeep.cost(writer.snapshot(), now(town)));
    }

    @Test
    void inactiveOwnersLoseTheDomainOnlyAfterTheGracePeriod() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        Domain kept = create(ALICE, "kept", column(100, 0, 109, 9));
        Domain active = create(BOB, "active", column(200, 0, 209, 9));
        ok(inactivity.setExempt(actor(DAVE).withBypass(), kept.id(), true));
        service.policies(policies(UpkeepPolicy.DISABLED, new InactivityPolicy(true, Duration.ofDays(60), Duration.ofDays(30))));
        // 功能刚开启时离线已经很久的玩家也有完整的宽限期。
        after(Duration.ofDays(400));
        java.util.function.Function<UUID, Instant> seen = player -> player.equals(ALICE) ? NOW : clock.now;
        inactivity.sweep(clock.now, seen).join();
        assertEquals(Set.of(FreezeReason.INACTIVE), now(town).freezeReasons());
        after(Duration.ofDays(29));
        inactivity.sweep(clock.now, seen).join();
        assertEquals(DomainState.FROZEN, now(town).state());
        after(Duration.ofDays(1));
        inactivity.sweep(clock.now, seen).join();
        assertEquals(DomainState.ARCHIVED, now(town).state());
        assertEquals(DomainState.ACTIVE, now(kept).state());
        assertEquals(DomainState.ACTIVE, now(active).state());
    }

    // ———————————————————————— 出租 ————————————————————————

    @Test
    void deliveryHoldsAreBoundToTheContractAndSurviveTermination() {
        Domain flat = flat(true);
        Rental offer = record(flat).rental();
        ok(rentals.rent(actor(BOB), offer, 1, false));
        assertEquals(List.of(record(flat)), service.snapshot().rentedBy(BOB));
        UUID contract = record(flat).rental().lease().contractId();
        Actor provider = Actor.plugin("restore");
        var hold = new DomainAction.DeliveryHold(flat.id(), contract, "waiting");
        var release = new DomainAction.DeliveryHold(flat.id(), contract, null);
        fails("delivery_pending", service.delivery(provider, new DomainAction.DeliveryHold(flat.id(), UUID.randomUUID(), "waiting")));
        ok(service.delivery(provider, hold));
        long version = now(flat).version();
        ok(service.delivery(provider, hold));
        assertEquals(version, now(flat).version());
        fails("delivery_pending", service.delivery(provider, release));
        ok(rentals.quit(actor(BOB), flat.id()));
        assertNull(record(flat).rental());
        assertTrue(service.snapshot().rentedBy(BOB).isEmpty());
        assertEquals(contract, Delivery.pending(now(flat)).orElseThrow().contract());
        fails("delivery_pending", service.delivery(Actor.plugin("other"), release));
        fails("delivery_pending", rentals.list(actor(ALICE), offer));
        fails("delivery_pending", service.delete(actor(ALICE), flat.id()));
        fails("delivery_pending", service.delete(actor(ALICE), flat.parentId()));
        fails("delivery_pending", sales.assign(Actor.console("console"), flat.parentId(), CAROL, false));
        ok(service.delivery(provider, release));
        assertFalse(Delivery.blocked(now(flat)));
        ok(rentals.list(actor(ALICE), offer));
    }

    private Domain flat(boolean relist) {
        create(ALICE, "tower", column(0, 0, 99, 99));
        Domain flat = create(ALICE, "flat", column(0, 0, 9, 9));
        ok(service.addMember(actor(ALICE), flat.id(), CAROL, null, LimitProfile.UNLIMITED));
        ok(rentals.list(actor(ALICE), Rental.terms(flat.id(), Money.of("70"), Duration.ofDays(7), 3, true, null, 1, relist)));
        return flat;
    }

    /// 出租期间出租人按访客处理，租户按预设使用。
    @Test
    void landlordIsAGuestWhileLeasedAndTheTenantGetsThePreset() {
        Domain flat = flat(false);
        assertFalse(now(flat).settings().inheritMembers());
        assertTrue(allowed(flat, ALICE, BuiltinFlags.CONTAINER));
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, false));
        balances("1070", "930");
        assertEquals(BOB, record(flat).rental().tenant());
        assertTrue(allowed(flat, BOB, BuiltinFlags.CONTAINER));
        assertTrue(allowed(flat, BOB, BuiltinFlags.BUILD));
        assertFalse(allowed(flat, ALICE, BuiltinFlags.CONTAINER));
        assertFalse(allowed(flat, ALICE, BuiltinFlags.BUILD));
        assertTrue(writer.snapshot().explainPrivilege(now(flat), ALICE, BuiltinFlags.BUILD).landlordRestricted());

        // 出租人不能改规则、卖掉、删除上级领地。
        assertFalse(service.setRule(actor(ALICE), flat.id(), new RuleSubject.Guest(), BuiltinFlags.BUILD, TriState.ALLOW)
                .join().isOk());
        assertFalse(sales.list(actor(ALICE), flat.id(), Money.of("100"), null, false).join().isOk());
        assertFalse(service.delete(actor(ALICE), writer.snapshot().byName("tower").orElseThrow().id()).join().isOk());

        // 租户带一个朋友，不能超过上限；路人不能动租约。
        ok(rentals.addGuest(actor(BOB), flat.id(), CAROL, LimitProfile.UNLIMITED));
        assertTrue(allowed(flat, CAROL, BuiltinFlags.BUILD));
        fails("tenant_member_cap", rentals.addGuest(actor(BOB), flat.id(), DAVE, LimitProfile.UNLIMITED));
        fails("not_tenant", rentals.quit(actor(CAROL), flat.id()));
        fails("not_member", rentals.removeGuest(actor(BOB), flat.id(), BOB));
        fails("owner_as_member", rentals.addGuest(actor(BOB), flat.id(), ALICE, LimitProfile.UNLIMITED));
        // 租户不能靠"退出领地"离开、把租约留在那里；朋友可以自己退出。
        fails("tenant_leaves", service.removeMember(actor(BOB), flat.id(), BOB));
        assertTrue(record(flat).isLeased());

        // 收回：7 天用了 2 天，退 5 天的钱。
        after(Duration.ofDays(2));
        ok(rentals.reclaim(actor(ALICE), flat.id()));
        balances("1020", "980");
        assertNull(record(flat).rental());
        assertTrue(allowed(flat, ALICE, BuiltinFlags.CONTAINER));
        assertFalse(allowed(flat, BOB, BuiltinFlags.CONTAINER));
        assertEquals("reclaimed", letters(BOB).getFirst());
    }

    /// 出租人的成员在租约期间不生效，也不会丢：到期、退租、收回之后照旧。
    @Test
    void theLandlordsMembersSleepDuringTheLeaseAndComeBack() {
        Domain flat = flat(true);
        ok(service.setMemberRole(actor(ALICE), flat.id(), CAROL, new RoleId("builder")));
        ok(service.addMember(actor(ALICE), flat.id(), DAVE, NOW.plus(Duration.ofDays(3)), LimitProfile.UNLIMITED));
        assertTrue(allowed(flat, CAROL, BuiltinFlags.BUILD));
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, false));
        assertFalse(allowed(flat, CAROL, BuiltinFlags.BUILD));
        assertEquals(Set.of(CAROL, DAVE), record(flat).members().keySet());
        assertEquals(List.of(BOB), record(flat).residents().stream().map(Member::player).toList());

        // 朋友自己退出；临时成员在租约期间照常到期。
        ok(rentals.addGuest(actor(BOB), flat.id(), CAROL, LimitProfile.UNLIMITED));
        assertTrue(allowed(flat, CAROL, BuiltinFlags.BUILD));
        after(Duration.ofDays(4));
        ok(service.expireMembers());
        assertEquals(Set.of(CAROL), record(flat).members().keySet());

        ok(rentals.quit(actor(BOB), flat.id()));
        assertFalse(record(flat).isLeased());
        assertFalse(allowed(flat, BOB, BuiltinFlags.BUILD));
        assertTrue(allowed(flat, CAROL, BuiltinFlags.BUILD));
        assertEquals(new RoleId("builder"), record(flat).members().get(CAROL).role());

        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, false));
        ok(rentals.addGuest(actor(BOB), flat.id(), DAVE, LimitProfile.UNLIMITED));
        ok(service.removeMember(actor(DAVE), flat.id(), DAVE));
        assertTrue(record(flat).rental().lease().guests().isEmpty());
        assertTrue(record(flat).isLeased());
    }

    /// 租户买下整块领地：自己租自己没有意义，租约结束。
    @Test
    void aTenantWhoBuysTheWholeDomainOwnsTheFlatToo() {
        Domain flat = flat(true);
        Domain tower = writer.snapshot().byName("tower").orElseThrow();
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, false));
        ok(sales.assign(actor(DAVE).withBypass(), tower.id(), BOB, false));
        assertEquals(BOB, now(flat).owner());
        assertNull(record(flat).rental());
        assertTrue(allowed(flat, BOB, BuiltinFlags.BUILD));
    }

    @Test
    void leasesRenewExpireAndAreRelisted() {
        Domain flat = flat(true);
        Rental offer = record(flat).rental();
        fails("rental_max_periods", rentals.rent(actor(BOB), offer, 4, false));
        fails("own_domain", rentals.rent(actor(ALICE), offer, 1, false));
        ok(rentals.rent(actor(BOB), offer, 1, false));
        assertFalse(rentals.rent(actor(CAROL), offer, 1, false).join().isOk());
        ok(rentals.renew(actor(BOB), flat.id(), 2));
        balances("1210", "790");
        assertEquals(NOW.plus(Duration.ofDays(21)), record(flat).rental().expiresAt());
        fails("rental_max_periods", rentals.renew(actor(BOB), flat.id(), 1));

        // 到期前一天提醒一次，不重复。
        after(Duration.ofDays(20).plusHours(1));
        rentals.sweep(clock.now).join();
        rentals.sweep(clock.now).join();
        assertEquals(1, letters(BOB).stream().filter("rent_expiring"::equals).count());
        assertTrue(record(flat).isLeased());
        after(Duration.ofDays(1));
        rentals.sweep(clock.now).join();
        assertFalse(record(flat).isLeased());
        assertEquals(offer.price(), record(flat).rental().price());
        assertEquals(offer.plan(), record(flat).rental().plan());
        assertFalse(offer.listing().id().equals(record(flat).rental().listing().id()));
        assertEquals(clock.now, record(flat).rental().listing().listedAt());
        assertEquals("rent_ended", letters(BOB).getFirst());
        assertEquals("lease_ended", letters(ALICE).getFirst());
        assertFalse(allowed(flat, BOB, BuiltinFlags.BUILD));
    }

    @Test
    void autoRenewalFallsBackToAGracePeriod() {
        Domain flat = flat(false);
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, true));
        after(Duration.ofDays(7));
        rentals.sweep(clock.now).join();
        balances("1140", "860");
        assertEquals(NOW.plus(Duration.ofDays(14)), record(flat).rental().expiresAt());

        bank.set(BOB, "10");
        after(Duration.ofDays(7));
        rentals.sweep(clock.now).join();
        assertEquals(clock.now.plus(Duration.ofDays(1)), record(flat).rental().lease().graceUntil());
        assertEquals("rent_unpaid", letters(BOB).getFirst());
        // 宽限期内补上钱就继续。
        bank.set(BOB, "100");
        after(Duration.ofHours(2));
        rentals.sweep(clock.now).join();
        assertNull(record(flat).rental().lease().graceUntil());
        assertEquals(NOW.plus(Duration.ofDays(21)), record(flat).rental().expiresAt());

        after(Duration.ofDays(7));
        rentals.sweep(clock.now).join();
        after(Duration.ofDays(1).plusMinutes(1));
        rentals.sweep(clock.now).join();
        assertNull(record(flat).rental());
    }

    @Test
    void repricingChecksTheWholeQuoteAndNeverSettlesUntilPurchase() {
        Domain home = create(ALICE, "home", column(0, 0, 9, 9));
        ok(sales.list(actor(ALICE), home.id(), Money.of("100"), null, true, Duration.ofMinutes(5)));
        var opening = record(home).sale();
        var versions = SaleService.revisions(writer.snapshot(), home.id());
        var price = Money.of("20");
        assertTrue(sales.reprice(actor(BOB), opening, versions, price).join().error().contains(new Failure.NoPermission(home.id(), true)));
        fails("price_range", sales.reprice(actor(ALICE), opening, versions, Money.ZERO));
        fails("offer_changed", sales.reprice(actor(ALICE), opening, java.util.Map.of(), price));
        after(Duration.ofMinutes(2));
        ok(sales.reprice(actor(ALICE), opening, versions, price));
        var changed = record(home).sale();
        assertEquals(price, changed.price());
        assertTrue(changed.keepMembers());
        assertFalse(opening.listing().id().equals(changed.listing().id()));
        assertEquals(opening.listedAt(), changed.listedAt());
        assertEquals(opening.expiresAt(), changed.expiresAt());
        fails("offer_changed", sales.withdraw(actor(ALICE), home.id(), opening.listing().id()));
        fails("offer_changed", sales.reprice(actor(ALICE), opening, versions, price));
        fails("offer_changed", sales.buy(actor(BOB), home.id(), opening, LimitProfile.UNLIMITED));
        balances("1000", "1000");
        ok(sales.buy(actor(BOB), home.id(), changed, LimitProfile.UNLIMITED));
        assertEquals(BOB, record(home).domain().owner());
        assertNull(record(home).sale());
        balances("1018", "980");
    }

    @Test
    void repricingCannotResurrectWithdrawnExpiredOrDirectedOffers() {
        Domain home = create(ALICE, "home", column(0, 0, 9, 9));
        var price = Money.of("20");
        ok(sales.list(actor(ALICE), home.id(), price, BOB, false));
        var directed = record(home).sale();
        var versions = SaleService.revisions(writer.snapshot(), home.id());
        fails("offer_changed", sales.reprice(actor(ALICE), directed, versions, price));
        ok(sales.list(actor(ALICE), home.id(), price, null, false, Duration.ofMinutes(5)));
        var listing = record(home).sale();
        versions = SaleService.revisions(writer.snapshot(), home.id());
        after(Duration.ofMinutes(5));
        fails("offer_expired", sales.reprice(actor(ALICE), listing, versions, price));
        ok(sales.withdraw(actor(ALICE), home.id()));
        fails("offer_changed", sales.reprice(actor(ALICE), listing, versions, price));
        assertNull(record(home).sale());
    }

    @Test
    void exactDeadlineBlocksSalesBeforeCleanupAndOldSubtreeQuotesFail() {
        Domain flat = flat(true);
        Domain tower = writer.snapshot().byName("tower").orElseThrow();
        fails("trade_conflict", sales.list(actor(ALICE), flat.id(), Money.of("100"), null, false));
        ok(sales.list(actor(ALICE), tower.id(), Money.of("100"), null, false, Duration.ofHours(2)));
        SaleListing listing = record(tower).sale();
        var versions = SaleService.revisions(writer.snapshot(), tower.id());
        ok(rentals.rent(actor(CAROL), record(flat).rental(), 1, false));
        fails("offer_changed", sales.buy(actor(BOB), tower.id(), listing, LimitProfile.UNLIMITED, versions));
        after(Duration.ofHours(2));
        fails("offer_expired", sales.buy(actor(BOB), tower.id(), listing, LimitProfile.UNLIMITED));
        assertFalse(record(tower).offeredTo(BOB, clock.now));
        sales.sweep(clock.now).join();
        assertNull(record(tower).sale());
        balances("1070", "1000");
    }

    @Test
    void privateRentalsAreBoundToTheOfferAndExpireWithoutAWindow() {
        Domain flat = flat(true);
        Rental draft = record(flat).rental().offered(MarketListing.open(NOW, Duration.ofHours(1), BOB), LeasePlan.DEFAULT);
        ok(rentals.list(actor(ALICE), draft));
        Rental first = record(flat).rental();
        assertFalse(record(flat).offeredTo(CAROL, NOW));
        assertTrue(record(flat).offeredTo(BOB, NOW));
        assertEquals(flat.id(), mailbox.attention(BOB).getFirst().offer());
        fails("not_for_you", rentals.rent(actor(CAROL), first, 1, false));
        ok(rentals.list(actor(ALICE), draft));
        fails("offer_changed", rentals.rent(actor(BOB), first, 1, false));
        after(Duration.ofHours(1));
        fails("offer_expired", rentals.rent(actor(BOB), record(flat).rental(), 1, false));
        rentals.sweep(clock.now).join();
        assertNull(record(flat).rental());
        assertTrue(mailbox.attention(BOB).isEmpty());
        balances("1000", "1000");
    }

    @Test
    void rentalInvitesSurviveInboxCleanupAndOnlyTheCurrentRecipientCanDecline() {
        Domain flat = flat(true);
        Rental draft = record(flat).rental().offered(MarketListing.open(NOW, Duration.ofHours(1), BOB), LeasePlan.DEFAULT);
        ok(rentals.list(actor(ALICE), draft));
        UUID old = record(flat).rental().listing().id();
        mail.markRead(BOB).join();
        mail.clear(BOB).join();
        assertEquals(flat.id(), mailbox.inbox(BOB).getFirst().offer());
        ok(rentals.list(actor(ALICE), draft));
        UUID current = record(flat).rental().listing().id();
        fails("offer_changed", rentals.withdraw(actor(ALICE), flat.id(), old));
        fails("offer_changed", rentals.decline(actor(BOB), flat.id(), old));
        fails("offer_changed", rentals.decline(actor(CAROL), flat.id(), current));
        ok(rentals.decline(actor(BOB), flat.id(), current));
        assertNull(record(flat).rental());
        assertTrue(mailbox.inbox(BOB).isEmpty());
        assertEquals("rental_declined", letters(ALICE).getFirst());
        balances("1000", "1000");
    }

    @Test
    void fractionalMinorUnitsAreRejectedEvenIfTheFullPrepaymentWouldRoundExactly() {
        Domain flat = flat(false);
        fails("price_range", rentals.list(actor(ALICE), Rental.terms(flat.id(), Money.of("0.005"),
                Duration.ofDays(7), 2, true, null, 0, false)));
        assertEquals(Money.of("70"), record(flat).rental().price());
    }

    @Test
    void rollingPrepaymentNeverExtendsPastTheSignedLimit() {
        Domain flat = flat(true);
        LeasePlan plan = new LeasePlan(2, 3, NOW.plus(Duration.ofDays(30)), true, Duration.ZERO, Duration.ZERO, false);
        Rental draft = record(flat).rental().offered(MarketListing.open(NOW, Duration.ofSeconds(60), null), plan);
        ok(rentals.list(actor(ALICE), draft));
        Rental offer = record(flat).rental();
        fails("rental_max_periods", rentals.rent(actor(BOB), offer, 1, true));
        ok(rentals.rent(actor(BOB), offer, 2, true));
        LeaseRef first = LeaseRef.of(record(flat));
        after(Duration.ofDays(8));
        ok(rentals.renew(actor(BOB), flat.id(), 1, first));
        fails("offer_changed", rentals.renew(actor(BOB), flat.id(), 1, first));
        fails("offer_changed", rentals.reclaim(actor(ALICE), flat.id(), first));
        fails("rental_max_periods", rentals.renew(actor(BOB), flat.id(), 1));
        after(Duration.ofDays(13));
        rentals.sweep(clock.now).join();
        assertNull(record(flat).rental());
        balances("1210", "790");
    }

    @Test
    void manualPaymentInLongGraceNeverBuysAnAlreadyExpiredPeriod() {
        Domain flat = flat(false);
        ok(rentals.list(actor(ALICE), Rental.terms(flat.id(), Money.of("10"), Duration.ofHours(1), 3, true, null, 0, false)));
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, true));
        ok(rentals.setAutoRenew(actor(BOB), flat.id(), true, new RenewalLimit(Money.ZERO, Money.ZERO), LeaseRef.of(record(flat))));
        after(Duration.ofHours(1));
        assertNull(LeaseQuote.calculate(record(flat).rental(), clock.now, 1));
        assertEquals(Money.of("10"), LeaseQuote.automatic(record(flat).rental(), clock.now).amount());
        rentals.sweep(clock.now).join();
        assertEquals(clock.now.plus(Duration.ofDays(1)), record(flat).rental().lease().graceUntil());
        after(Duration.ofHours(2));
        ok(rentals.renew(actor(BOB), flat.id(), 1));
        assertEquals(clock.now.plus(Duration.ofHours(1)), record(flat).rental().expiresAt());
        assertNull(record(flat).rental().lease().graceUntil());
        assertEquals(2, record(flat).rental().lease().invoiceNumber());
        balances("1020", "980");
    }

    @Test
    void automaticPaymentLeavesTheConfiguredBalanceUntouched() {
        Domain flat = flat(false);
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, true));
        ok(rentals.setAutoRenew(actor(BOB), flat.id(), true, new RenewalLimit(null, Money.of("900")), LeaseRef.of(record(flat))));
        after(Duration.ofDays(7));
        rentals.sweep(clock.now).join();
        assertEquals(clock.now.plus(Duration.ofDays(1)), record(flat).rental().lease().graceUntil());
        balances("1070", "930");
        bank.set(BOB, "970");
        after(Duration.ofMinutes(6));
        rentals.sweep(clock.now).join();
        balances("1140", "900");
        assertNull(record(flat).rental().lease().graceUntil());
    }

    @Test
    void autoRenewalDeductsBudgetOnceAndNeverChargesAfterGrace() {
        Domain flat = flat(false);
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, true));
        ok(rentals.setAutoRenew(actor(BOB), flat.id(), true, new RenewalLimit(Money.of("100"), Money.of("800")), LeaseRef.of(record(flat))));
        after(Duration.ofDays(7));
        CompletableFuture.allOf(rentals.sweep(clock.now), rentals.sweep(clock.now)).join();
        assertEquals(Money.of("30"), record(flat).rental().lease().limit().remaining());
        after(Duration.ofDays(7));
        rentals.sweep(clock.now).join();
        var expired = record(flat).rental().lease();
        assertEquals(clock.now.plus(Duration.ofDays(1)), expired.graceUntil());
        ok(rentals.setAutoRenew(actor(BOB), flat.id(), true, RenewalLimit.UNLIMITED, LeaseRef.of(record(flat))));
        after(Duration.ofDays(1));
        rentals.sweep(clock.now).join();
        assertNull(record(flat).rental());
        balances("1140", "860");
    }

    @Test
    void freeFixedTermMovesOutBeforeRelistingEvenAfterPolicyReload() {
        Domain flat = flat(true);
        TradePolicy free = new TradePolicy(true, true, Money.ZERO, TRADE.maxPrice(), BigDecimal.ZERO, Duration.ZERO,
                Duration.ofDays(1), false, Duration.ZERO, true, Duration.ofDays(7), Duration.ofHours(1), Duration.ofMinutes(30), true);
        service.policies(new Policies(PricePolicy.FREE, free, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED, MailPolicy.DEFAULT, _ -> BigDecimal.ONE));
        bank.available(false);
        Rental draft = Rental.terms(flat.id(), Money.ZERO, Duration.ofMinutes(30), 1, true, null, 1, true)
                .offered(MarketListing.open(NOW, Duration.ZERO, null), new LeasePlan(1, 0, null, false, Duration.ZERO, Duration.ZERO, false));
        ok(rentals.list(actor(ALICE), draft));
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, true));
        assertFalse(record(flat).rental().lease().autoRenew());
        ok(rentals.addGuest(actor(BOB), flat.id(), DAVE, LimitProfile.UNLIMITED));
        service.policies(policies(UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED));
        after(Duration.ofMinutes(30));
        rentals.sweep(clock.now).join();
        assertEquals(clock.now.plus(Duration.ofHours(1)), record(flat).rental().lease().moveOutUntil());
        assertFalse(allowed(flat, BOB, BuiltinFlags.BUILD_PLACE));
        assertFalse(allowed(flat, DAVE, BuiltinFlags.CONTAINER_CHEST));
        assertFalse(record(flat).offeredTo(CAROL, clock.now));
        fails("rental_max_periods", rentals.renew(actor(BOB), flat.id(), 1));
        after(Duration.ofHours(1));
        rentals.sweep(clock.now).join();
        assertFalse(record(flat).isLeased());
    }

    private Rental secured(Domain flat, boolean reclaim) {
        TradePolicy policy = new TradePolicy(true, true, Money.ZERO, TRADE.maxPrice(), BigDecimal.ZERO, Duration.ZERO,
                Duration.ofDays(1), false, Duration.ZERO, false, Duration.ofDays(7), Duration.ZERO, Duration.ofMinutes(1), false, true);
        service.policies(new Policies(PricePolicy.FREE, policy, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED, MailPolicy.DEFAULT, _ -> BigDecimal.ONE));
        LeasePlan plan = new LeasePlan(1, 0, null, true, Duration.ZERO, Duration.ZERO, false, Money.of("150"), Money.of("20"), reclaim);
        ok(rentals.list(actor(ALICE), record(flat).rental().offered(MarketListing.open(NOW, Duration.ZERO, null), plan)));
        return record(flat).rental();
    }

    @Test
    void escrowIsNotLandlordIncomeAndBothDebitsRollBackTogether() {
        Domain flat = flat(true);
        Rental offer = secured(flat, true);
        assertEquals(Money.of("220"), LeaseQuote.calculate(offer, clock.now, 1).amount());
        store.failing = true;
        assertFalse(rentals.rent(actor(BOB), offer, 1, false).join().isOk());
        balances("1000", "1000");
        store.failing = false;
        ok(rentals.rent(actor(BOB), offer, 1, false));
        balances("1070", "780");
        after(Duration.ofDays(2));
        ok(rentals.reclaim(actor(ALICE), flat.id()));
        balances("1000", "1000");
        assertFalse(rentals.reclaim(actor(ALICE), flat.id()).join().isOk());
        balances("1000", "1000");
    }

    @Test
    void depositsFollowContractsNotOwnersAndAreNotChargedOnRenewal() {
        Domain flat = flat(true);
        Rental offer = secured(flat, false);
        ok(rentals.rent(actor(BOB), offer, 1, false));
        fails("reclaim_locked", rentals.reclaim(actor(ALICE), flat.id()));
        Domain tower = writer.snapshot().byName("tower").orElseThrow();
        ok(sales.assign(actor(DAVE).withBypass(), tower.id(), CAROL, false));
        assertTrue(letters(BOB).contains("landlord_changed"));
        balances("1070", "780");
        ok(rentals.renew(actor(BOB), flat.id(), 1));
        balances("1070", "710");
        after(Duration.ofDays(14));
        rentals.sweep(clock.now).join();
        rentals.sweep(clock.now).join();
        balances("1070", "860");
        assertEquals(1, letters(BOB).stream().filter("deposit_return"::equals).count());
    }

    @Test
    void rentIsRefundedWhenTheDatabaseFails() {
        Domain flat = flat(false);
        store.failing = true;
        assertFalse(rentals.rent(actor(BOB), record(flat).rental(), 1, false).join().isOk());
        balances("1000", "1000");
        assertFalse(record(flat).isLeased());
    }

    // ———————————————————————— 出售 ————————————————————————

    @Test
    void sellingAWholeDomainTakesTheSellersSubdomainsAndKeepsLeasesAndForeignOnes() {
        Domain town = create(ALICE, "town", column(0, 0, 99, 99));
        Domain annex = create(ALICE, "annex", column(0, 0, 9, 9));
        Domain sold = create(ALICE, "sold", column(20, 0, 29, 9));
        Domain flat = create(ALICE, "flat", column(40, 0, 49, 9));
        ok(service.addMember(actor(ALICE), town.id(), DAVE, null, LimitProfile.UNLIMITED));
        ok(sales.list(actor(ALICE), sold.id(), Money.of("10"), null, false));
        after(Duration.ofSeconds(1));
        ok(sales.buy(actor(CAROL), sold.id(), record(sold).sale(), LimitProfile.UNLIMITED));
        assertFalse(now(sold).settings().inheritMembers());
        fails("resale_cooldown", sales.list(actor(CAROL), sold.id(), Money.of("10"), null, false));
        ok(rentals.list(actor(ALICE), Rental.terms(flat.id(), Money.of("70"), Duration.ofDays(7), 3, true, null, 1, true)));
        ok(rentals.rent(actor(CAROL), record(flat).rental(), 1, false));
        ok(rentals.addGuest(actor(CAROL), flat.id(), BOB, LimitProfile.UNLIMITED));
        bank.set(ALICE, "0");
        BigDecimal total = bank.total();

        fails("price_range", sales.list(actor(ALICE), town.id(), Money.of("1"), null, false));
        ok(sales.list(actor(ALICE), town.id(), Money.of("500"), null, false));
        SaleListing listing = record(town).sale();
        ok(sales.buy(actor(BOB), town.id(), listing, LimitProfile.UNLIMITED));
        balances("450", "500");
        // 手续费由服务器收走。
        assertEquals(0, total.subtract(new BigDecimal("50")).compareTo(bank.total()));
        assertEquals(BOB, now(town).owner());
        assertEquals(BOB, now(annex).owner());
        assertEquals(CAROL, now(sold).owner());
        assertEquals(BOB, now(flat).owner());
        assertEquals(CAROL, record(flat).rental().tenant());
        assertFalse(record(flat).rental().autoRelist());
        assertFalse(record(flat).rental().lease().houses(BOB));
        assertTrue(record(town).members().isEmpty());
        assertEquals("sold", letters(ALICE).getFirst());

        // 之后的租金归新主人。
        ok(rentals.renew(actor(CAROL), flat.id(), 1));
        balances("450", "570");
        ok(rentals.quit(actor(CAROL), flat.id()));
        assertNull(record(flat).rental());
    }

    @Test
    void oneListingCanOnlySettleOnceAcrossConcurrentBuyersAndRetries() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(sales.list(actor(ALICE), town.id(), Money.of("100"), null, true));
        SaleListing quote = record(town).sale();
        var attempts = java.util.stream.IntStream.range(0, 16).mapToObj(index ->
                sales.buy(actor(index % 2 == 0 ? BOB : CAROL), town.id(), quote, LimitProfile.UNLIMITED)).toList();
        assertEquals(1, attempts.stream().filter(attempt -> attempt.join().isOk()).count());
        assertNull(record(town).sale());
        UUID winner = now(town).owner();
        assertTrue(winner.equals(BOB) || winner.equals(CAROL));
        assertEquals(0, bank.balance(winner).compareTo(new BigDecimal("900")));
        assertEquals(0, bank.balance(winner.equals(BOB) ? CAROL : BOB).compareTo(new BigDecimal("1000")));
        assertEquals(0, bank.balance(ALICE).compareTo(new BigDecimal("1090")));
    }

    @Test
    void purchasesCheckLimitsPriceAndStorage() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(sales.list(actor(ALICE), town.id(), Money.of("100"), null, true));
        SaleListing seen = record(town).sale();
        after(Duration.ofSeconds(1));
        ok(sales.list(actor(ALICE), town.id(), Money.of("900"), null, true));
        // 买家看到的是旧价格：不成交。
        fails("offer_changed", sales.withdraw(actor(ALICE), town.id(), seen.listing().id()));
        fails("offer_changed", sales.buy(actor(BOB), town.id(), seen, LimitProfile.UNLIMITED));
        SaleListing current = record(town).sale();
        LimitProfile none = new LimitProfile(LimitProfile.Range.ANY, LimitProfile.Range.ANY, LimitProfile.Range.ANY,
                -64, 319, 3, 8, 0, Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false, 1 << 20, 0, 2, 1);
        assertInstanceOf(Failure.LimitExceeded.class,
                sales.buy(actor(BOB), town.id(), current, none).join().error().getFirst());
        store.failing = true;
        assertEquals(List.of(new Failure.StorageError()),
                sales.buy(actor(BOB), town.id(), current, LimitProfile.UNLIMITED).join().error());
        store.failing = false;
        balances("1000", "1000");
        assertEquals(ALICE, now(town).owner());
        bank.set(BOB, "899");
        assertInstanceOf(Failure.InsufficientFunds.class,
                sales.buy(actor(BOB), town.id(), current, LimitProfile.UNLIMITED).join().error().getFirst());

        // 冻结会撤掉挂牌，冻结中也不能再挂。
        ok(service.freeze(actor(DAVE).withBypass(), town.id()));
        assertNull(record(town).sale());
        assertFalse(sales.list(actor(ALICE), town.id(), Money.of("100"), null, false).join().isOk());
        assertEquals("admin_change", letters(ALICE).getFirst());
    }

    @Test
    void directedOffersReachTheInboxAndCanBeDeclinedOrExpire() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(service.addMember(actor(ALICE), town.id(), BOB, null, LimitProfile.UNLIMITED));
        ok(service.addMember(actor(ALICE), town.id(), DAVE, null, LimitProfile.UNLIMITED));
        ok(sales.list(actor(ALICE), town.id(), Money.ZERO, BOB, true));
        assertEquals(town.id(), mailbox.attention(BOB).getFirst().offer());
        fails("not_for_you", sales.buy(actor(CAROL), town.id(), record(town).sale(), LimitProfile.UNLIMITED));
        assertFalse(sales.withdraw(actor(CAROL), town.id()).join().isOk());
        ok(sales.withdraw(actor(BOB), town.id()));
        assertEquals("offer_declined", letters(ALICE).getFirst());
        assertTrue(mailbox.inbox(BOB).isEmpty());

        ok(sales.list(actor(ALICE), town.id(), Money.ZERO, BOB, true));
        after(Duration.ofDays(8));
        sales.sweep(clock.now).join();
        assertNull(record(town).sale());
        ok(sales.list(actor(ALICE), town.id(), Money.ZERO, BOB, true));
        // 没有经济插件也能赠送。
        bank.available(false);
        ok(sales.buy(actor(BOB), town.id(), record(town).sale(), LimitProfile.UNLIMITED));
        assertEquals(BOB, now(town).owner());
        assertEquals(Set.of(DAVE), record(town).members().keySet());
    }

    // ———————————————————————— 申请与模板 ————————————————————————

    @Test
    void managersCannotApproveTheirOwnPermissionOrBypassMemberLimitsWithJoinOptions() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(service.addMember(actor(ALICE), town.id(), CAROL, null, LimitProfile.UNLIMITED));
        ok(service.setMemberManager(actor(ALICE), town.id(), CAROL, true));
        DomainRequest own = ok(mail.permission(actor(CAROL), town.id(), BuiltinFlags.CONTAINER));
        assertFalse(mail.approve(actor(CAROL), own.id(), null, false, LimitProfile.UNLIMITED).join().isOk());
        ok(mail.approve(actor(ALICE), own.id(), null, false, LimitProfile.UNLIMITED));
        DomainRequest join = ok(mail.join(actor(BOB), town.id(), ""));
        assertFalse(mail.approve(actor(CAROL), join.id(), null, true, LimitProfile.UNLIMITED).join().isOk());
        assertFalse(record(town).members().containsKey(BOB));
    }

    @Test
    void requestsAreHandledOnceByAnyManager() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        ok(service.addMember(actor(ALICE), town.id(), CAROL, null, LimitProfile.UNLIMITED));
        ok(service.setMemberManager(actor(ALICE), town.id(), CAROL, true));
        DomainRequest join = ok(mail.join(actor(BOB), town.id(), "想加入"));
        fails("duplicate_request", mail.join(actor(BOB), town.id(), ""));
        assertEquals(1, mailbox.attention(ALICE).size());
        assertEquals(1, mailbox.attention(CAROL).size());
        assertFalse(mail.approve(actor(BOB), join.id(), null, false, LimitProfile.UNLIMITED).join().isOk());
        ok(mail.approve(actor(CAROL), join.id(), null, false, LimitProfile.UNLIMITED));
        assertTrue(record(town).members().containsKey(BOB));
        // 其他人的条目同步变为已处理。
        assertTrue(mailbox.attention(ALICE).isEmpty());
        assertEquals(CAROL, mailbox.request(join.id()).resolvedBy());
        fails("request_closed", mail.deny(actor(ALICE), join.id()));
        assertEquals("join_approved", letters(BOB).getFirst());

        DomainRequest one = ok(mail.permission(actor(BOB), town.id(), BuiltinFlags.CONTAINER));
        ok(mail.approve(actor(ALICE), one.id(), null, false, LimitProfile.UNLIMITED));
        assertTrue(allowed(town, BOB, BuiltinFlags.CONTAINER));
        assertFalse(allowed(town, DAVE, BuiltinFlags.CONTAINER));
        DomainRequest all = ok(mail.permission(actor(DAVE), town.id(), BuiltinFlags.CONTAINER));
        ok(mail.approve(actor(ALICE), all.id(), null, true, LimitProfile.UNLIMITED));
        assertTrue(allowed(town, DAVE, BuiltinFlags.CONTAINER));
        assertFalse(record(town).members().containsKey(DAVE));

        DomainRequest denied = ok(mail.permission(actor(DAVE), town.id(), BuiltinFlags.BUILD));
        ok(mail.deny(actor(ALICE), denied.id()));
        fails("request_cooldown", mail.permission(actor(DAVE), town.id(), BuiltinFlags.BUILD));
        after(Duration.ofHours(13));
        DomainRequest again = ok(mail.permission(actor(DAVE), town.id(), BuiltinFlags.BUILD));
        after(Duration.ofDays(8));
        mail.sweep(clock.now).join();
        assertEquals(DomainRequest.Status.EXPIRED, mailbox.request(again.id()).status());
        assertEquals("request_expired", letters(DAVE).getFirst());
    }

    @Test
    void expiringUnreadNoticesKeepsPendingInvitations() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        var invite = ok(mail.invite(actor(ALICE), town.id(), BOB, LimitProfile.UNLIMITED));
        mail.send(List.of(BOB), cn.chlchun.yiyundomain.core.mail.Notice.of("yiyundomain.notice.request_expired")).join();
        after(Duration.ofDays(2));
        mail.sweep(clock.now).join();
        assertEquals(2, mailbox.inbox(BOB).size());
        var retention = new MailPolicy(Duration.ofDays(7), Duration.ofHours(12), Duration.ofDays(30), Duration.ofDays(1), RoleId.VISITOR);
        service.policies(new Policies(PricePolicy.FREE, TRADE, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED, retention, _ -> BigDecimal.ONE));
        mail.sweep(clock.now).join();
        assertEquals(1, mailbox.inbox(BOB).size());
        assertEquals(invite.id(), mailbox.inbox(BOB).getFirst().request());
    }

    @Test
    void invitationsNeedTheInviteesConsentAndDeletionCleansUp() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        assertFalse(mail.invite(actor(BOB), town.id(), CAROL, LimitProfile.UNLIMITED).join().isOk());
        DomainRequest invite = ok(mail.invite(actor(ALICE), town.id(), BOB, LimitProfile.UNLIMITED));
        assertFalse(record(town).members().containsKey(BOB));
        assertFalse(mail.approve(actor(ALICE), invite.id(), null, false, LimitProfile.UNLIMITED).join().isOk());
        service.policies(new Policies(PricePolicy.FREE, TRADE, UpkeepPolicy.DISABLED, InactivityPolicy.DISABLED, new MailPolicy(
                Duration.ofDays(7), Duration.ofHours(12), Duration.ofDays(30), new RoleId("builder")), _ -> BigDecimal.ONE));
        ok(mail.approve(actor(BOB), invite.id(), null, false, LimitProfile.UNLIMITED));
        assertEquals(new RoleId("builder"), record(town).members().get(BOB).role(), "按默认身份加入");

        ok(mail.join(actor(CAROL), town.id(), ""));
        ok(service.delete(actor(ALICE), town.id()));
        // 申请随领地一起消失，只剩下"对方接受了邀请"的通知。
        assertEquals(List.of("invite_approved"), mailbox.attention(ALICE).stream()
                .map(entry -> entry.notice().key().replace("yiyundomain.notice.", "")).toList());
        mail.clear(ALICE).join();
        assertTrue(mailbox.inbox(ALICE).isEmpty());
        // 已读条目过了保留期自动清理。
        assertFalse(mailbox.inbox(BOB).isEmpty());
        mail.markRead(BOB).join();
        after(Duration.ofDays(31));
        mail.sweep(clock.now).join();
        assertTrue(mailbox.inbox(BOB).isEmpty());
    }

    @Test
    void tenantTemplatesMustBelongToTheOwnerAndCannotSilentlyFallBack() {
        Domain flat = flat(true);
        TemplateService templates = new TemplateService(service);
        RuleSet rules = RuleSet.builder().deny(BuiltinFlags.BUILD_BREAK).build();
        Template foreign = ok(templates.save(CAROL, "Private", rules));
        fails("no_template", rentals.list(actor(ALICE), Rental.terms(flat.id(), Money.of("70"), Duration.ofDays(7),
                3, true, foreign.id(), 1, true)));
        Template own = ok(templates.save(ALICE, "Tenant", rules));
        ok(rentals.list(actor(ALICE), Rental.terms(flat.id(), Money.of("70"), Duration.ofDays(7), 3, true, own.id(), 1, true)));
        Rental offer = record(flat).rental();
        long version = now(flat).version();
        ok(templates.save(ALICE, "Tenant", RuleSet.builder().allow(BuiltinFlags.BUILD_BREAK).build()));
        fails("offer_changed", rentals.rent(actor(BOB), offer, 1, false, version, rules));
        ok(templates.delete(ALICE, own.id()));
        assertTrue(rentals.tenantRules(offer).isEmpty());
        fails("no_template", rentals.rent(actor(BOB), offer, 1, false));
        balances("1000", "1000");
        Template replacement = ok(templates.save(ALICE, "Tenant", rules));
        ok(rentals.list(actor(ALICE), Rental.terms(flat.id(), Money.of("70"), Duration.ofDays(7), 3, true, replacement.id(), 1, true)));
        ok(rentals.rent(actor(BOB), record(flat).rental(), 1, false));
        ok(templates.delete(ALICE, replacement.id()));
        assertEquals(rules, rentals.tenantRules(record(flat).rental()));
        ok(rentals.renew(actor(BOB), flat.id(), 1));
        ok(rentals.quit(actor(BOB), flat.id()));
        assertNull(record(flat).rental());
    }

    @Test
    void templatesArePersonalAndOverwriteByName() {
        TemplateService templates = new TemplateService(service);
        RuleSet rules = RuleSet.builder().allow(BuiltinFlags.BUILD).build();
        Template first = ok(templates.save(ALICE, "Friends", rules));
        Template second = ok(templates.save(ALICE, "friends", RuleSet.builder().deny(BuiltinFlags.BUILD).build()));
        assertEquals(first.id(), second.id());
        assertEquals(List.of(second), templates.of(ALICE));
        assertTrue(templates.of(BOB).isEmpty());
        fails("no_template", templates.delete(BOB, first.id()));
        fails("template_empty", templates.save(ALICE, "nothing", RuleSet.EMPTY));
        ok(templates.delete(ALICE, first.id()));
        assertTrue(templates.of(ALICE).isEmpty());
    }

    /// 身份从低到高逐级放宽。
    @Test
    void rolesWidenStepByStep() {
        assertEquals(List.of("visitor", "neighbor", "friend", "builder"), Presets.ROLES.stream().map(Presets.Preset::id).toList());
        for (int i = 1; i < Presets.ROLES.size(); i++) {
            RuleSet lower = Fixtures.flags().expand(Presets.ROLES.get(i - 1).rules());
            RuleSet higher = Fixtures.flags().expand(Presets.ROLES.get(i).rules());
            assertTrue(higher.values().entrySet().containsAll(lower.values().entrySet()), Presets.ROLES.get(i).id());
        }
    }

    /// 几项一起设置只算一次修改；其中有不能改的就整个不改。
    @Test
    void severalRulesAreSetAtOnce() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        long version = now(town).version();
        RuleSubject guest = new RuleSubject.Guest();
        ok(service.setRules(actor(ALICE), town.id(), guest, List.of(FlagKey.builtin("interact.door"), FlagKey.builtin("redstone")), TriState.ALLOW));
        assertEquals(version + 1, now(town).version());
        assertEquals(TriState.ALLOW, now(town).guestRules().get(FlagKey.builtin("interact.door")));
        assertEquals(TriState.ALLOW, now(town).guestRules().get(FlagKey.builtin("redstone.lever")));
        assertFalse(service.setRules(actor(ALICE), town.id(), guest, List.of(FlagKey.builtin("build"), FlagKey.builtin("explosion")), TriState.ALLOW)
                .join().isOk(), "环境类不能设置给访客");
        assertEquals(TriState.INHERIT, now(town).guestRules().get(FlagKey.builtin("build.place")));
    }

    /// 内置预设里的 flag 都存在；套用时整组替换。
    @Test
    void templatesAndPendingRequestsCannotChangeLockedRules() {
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        var guest = new RuleSubject.Guest();
        ok(service.setRule(actor(ALICE), town.id(), guest, BuiltinFlags.BUILD_PLACE, TriState.DENY));
        var request = ok(mail.permission(actor(BOB), town.id(), BuiltinFlags.BUILD_PLACE));
        var locked = writer.snapshot().flags().withOverrides(Map.of(
                BuiltinFlags.BUILD_PLACE, new FlagOverride(true, null, null, false),
                BuiltinFlags.CONTAINER_CHEST, FlagOverride.disabled()));
        assertTrue(writer.reconfigure(snapshot -> snapshot.reconfigure(locked, WorldRules.NONE, Map.of())).join());
        fails("flag_locked", mail.approve(actor(ALICE), request.id(), null, true, LimitProfile.UNLIMITED));
        fails("flag_locked", mail.permission(actor(CAROL), town.id(), BuiltinFlags.BUILD_PLACE));
        fails("flag_locked", service.setRule(actor(ALICE), town.id(), guest, BuiltinFlags.CONTAINER_CHEST, TriState.ALLOW));
        ok(service.applyRules(actor(ALICE), town.id(), guest, RuleSet.builder().allow(BuiltinFlags.BUILD).build()));
        assertEquals(TriState.DENY, now(town).guestRules().get(BuiltinFlags.BUILD_PLACE));
        assertEquals(TriState.ALLOW, now(town).guestRules().get(BuiltinFlags.BUILD_BREAK));
    }

    @Test
    void presetsReplaceTheWholeRuleSet() {
        for (Presets.Preset preset : Presets.all()) {
            preset.rules().values().keySet().forEach(flag -> {
                int id = Fixtures.flags().requireId(flag);
                assertEquals(FlagKind.PRIVILEGE, Fixtures.flags().kind(id), preset.id() + " " + flag);
            });
        }
        Domain town = create(ALICE, "town", column(0, 0, 9, 9));
        RuleSubject guest = new RuleSubject.Guest();
        ok(service.setRule(actor(ALICE), town.id(), guest, BuiltinFlags.BUILD, TriState.ALLOW));
        ok(service.applyRules(actor(ALICE), town.id(), guest, Presets.find("public").rules()));
        assertEquals(Fixtures.flags().expand(Presets.find("public").rules()), now(town).guestRules());
        ok(service.setRule(actor(ALICE), town.id(), guest, BuiltinFlags.INTERACT, TriState.DENY));
        assertEquals(TriState.DENY, now(town).guestRules().get(FlagKey.builtin("interact.door")));
        assertEquals(TriState.INHERIT, now(town).guestRules().get(BuiltinFlags.INTERACT), "分类自己没有值");
    }
}
