package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import org.jspecify.annotations.Nullable;

public interface DomainEconomy {
    record Quote(BigDecimal original, BigDecimal total, String promotion) {
        public BigDecimal saved() { return original.subtract(total); }
    }

    /// 当前配置的费率快照。单价已应用世界覆盖，倍率尚未乘入单价。tradeFeeRate 是卖家最终费率。
    /// sources 为选项名到 economy.yml 内具体路径的映射；离线使用最近记录的档案。
    /// 是否实际收费还取决于经济服务、功能开关、绕过权限等，请勿用本快照代替真实报价。
    record Rates(String profile, boolean economyAvailable, BigDecimal claimUnitPrice, BigDecimal claimMultiplier,
                 boolean upkeepEnabled, BigDecimal upkeepUnitPrice, BigDecimal upkeepMultiplier, BigDecimal tradeFeeMultiplier,
                 BigDecimal tradeFeeRate, BigDecimal teleportCost, boolean promotionActive, BigDecimal promotionMultiplier,
                 boolean stack, BigDecimal effectiveClaimMultiplier, Map<String, String> sources) {
        public Rates { sources = Map.copyOf(sources); }
    }

    /// 新建顶层领地的试算：base 已分档，quote.original 已计入领地数量加价，quote.total 含优惠及附属调价。
    record PriceBreakdown(long units, BigDecimal base, Quote quote) { }

    record Sale(DomainId domain, BigDecimal price, Optional<UUID> buyer, boolean keepMembers,
                Instant listedAt, Optional<Instant> expiresAt, UUID listingId, Map<DomainId, Long> revisions) {
        public Sale {
            revisions = Map.copyOf(revisions);
        }
    }

    record LeaseOptions(int minimumPeriods, int contractPeriods, Optional<Instant> stopAt, boolean renewable,
                        Optional<UUID> target, Optional<Duration> listingLifetime, BigDecimal deposit,
                        BigDecimal compensation, boolean reclaimAllowed) {
        public static final LeaseOptions DEFAULT = new LeaseOptions(1, 0, Optional.empty(), true, Optional.empty(), Optional.empty(),
                BigDecimal.ZERO, BigDecimal.ZERO, true);
    }

    record Offer(UUID listingId, Instant listedAt, Optional<Instant> deadline, long revision,
                 Map<FlagKey, TriState> permissions, Duration grace, Duration moveOut, boolean refundOnQuit) {
        public Offer {
            permissions = Map.copyOf(permissions);
        }
    }

    record Terms(DomainId domain, BigDecimal price, Duration period, int maxPeriods, boolean allowAutoRenew,
                 Optional<UUID> preset, int memberCap, boolean autoRelist, LeaseOptions options, Optional<Offer> offer) {
        public Terms(DomainId domain, BigDecimal price, Duration period, int maxPeriods, boolean allowAutoRenew,
                     Optional<UUID> preset, int memberCap, boolean autoRelist) {
            this(domain, price, period, maxPeriods, allowAutoRenew, preset, memberCap, autoRelist, LeaseOptions.DEFAULT, Optional.empty());
        }
    }

    enum Phase { ACTIVE, GRACE, MOVING_OUT }

    record Contract(UUID id, Instant startedAt, Optional<Instant> endsBy, Phase phase, Optional<Instant> graceUntil,
                    Optional<Instant> moveOutUntil, int invoiceNumber, Optional<BigDecimal> remainingBudget, BigDecimal reserve) {}

    record Rental(Terms terms, Optional<UUID> tenant, Optional<Instant> expiresAt, boolean autoRenew, Optional<Contract> contract) {}

    record RentQuote(Instant from, Instant until, BigDecimal total, int periods) {}

    record Upkeep(BigDecimal cost, BigDecimal arrears, Optional<Instant> nextChargeAt, boolean exempt) {}

    interface Pricing {
        Rates rates(UUID owner, UUID world);
        /// units 为正数，按世界模式传入面积或体积。只读，不验证位置、限额或余额，不预留价格。
        PriceBreakdown quoteUnits(UUID owner, UUID world, long units);
        Quote quoteCreate(UUID owner, UUID world, Cuboid bounds);
        Quote quoteCreate(UUID owner, UUID world, DomainShape shape);
        Optional<Quote> quoteResize(UUID actor, DomainId domain, Cuboid bounds);
        Optional<Quote> quoteResize(UUID actor, DomainId domain, DomainShape shape);
        Optional<BigDecimal> deleteRefund(UUID actor, DomainId domain);
    }

    interface Market {
        Optional<Sale> sale(DomainId domain);
        CompletionStage<Result<DomainView, List<Failure>>> sell(UUID actor, DomainId domain, BigDecimal price,
                                                               @Nullable UUID buyer, boolean keepMembers);
        CompletionStage<Result<DomainView, List<Failure>>> sell(UUID actor, DomainId domain, BigDecimal price,
                                                               @Nullable UUID buyer, boolean keepMembers, Duration lifetime);
        CompletionStage<Result<DomainView, List<Failure>>> withdrawSale(UUID actor, DomainId domain);
        CompletionStage<Result<DomainView, List<Failure>>> buy(UUID actor, Sale expected);
        default CompletionStage<Result<DomainView, List<Failure>>> reprice(UUID actor, Sale expected, BigDecimal price) {
            return java.util.concurrent.CompletableFuture.failedStage(new UnsupportedOperationException());
        }
    }

    record Invoice(UUID contract, int number, String domainName, UUID payee, UUID tenant, Instant from, Instant until,
                   BigDecimal amount, Optional<String> paymentStatus, Optional<String> endedBy) {}

    interface Rentals {
        List<DomainView> rentedBy(UUID tenant);
        List<DomainView> letBy(UUID owner);
        CompletionStage<List<Invoice>> invoices(UUID player, int offset, int limit);
        Optional<Rental> rental(DomainId domain);
        Optional<RentQuote> quote(DomainId domain, int periods);
        CompletionStage<Result<DomainView, List<Failure>>> autoRenew(UUID actor, DomainId domain, boolean enabled,
                                                                    @Nullable BigDecimal budget, BigDecimal reserve);
        CompletionStage<Result<DomainView, List<Failure>>> list(UUID actor, Terms terms);
        CompletionStage<Result<DomainView, List<Failure>>> withdrawRental(UUID actor, DomainId domain);
        CompletionStage<Result<DomainView, List<Failure>>> rent(UUID actor, Terms expected, int periods, boolean autoRenew);
        CompletionStage<Result<DomainView, List<Failure>>> renew(UUID actor, DomainId domain, int periods);
        CompletionStage<Result<DomainView, List<Failure>>> autoRenew(UUID actor, DomainId domain, boolean enabled);
        CompletionStage<Result<DomainView, List<Failure>>> addGuest(UUID actor, DomainId domain, UUID player);
        CompletionStage<Result<DomainView, List<Failure>>> removeGuest(UUID actor, DomainId domain, UUID player);
        CompletionStage<Result<DomainView, List<Failure>>> quit(UUID actor, DomainId domain);
        CompletionStage<Result<DomainView, List<Failure>>> reclaim(UUID actor, DomainId domain);
    }

    interface Maintenance {
        Optional<Upkeep> status(DomainId domain);
        CompletionStage<Result<DomainView, List<Failure>>> pay(UUID actor, DomainId domain);
    }
}
