/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.DomainEdit;
import cn.chlchun.yiyundomain.api.DomainFlight;
import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.core.permission.ManagementAccess;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.economy.Policies;
import cn.chlchun.yiyundomain.core.economy.PricePolicy;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.lifecycle.ArchivePlan;
import cn.chlchun.yiyundomain.core.lifecycle.DeletePlan;
import cn.chlchun.yiyundomain.core.lifecycle.Holds;
import cn.chlchun.yiyundomain.core.lifecycle.LifecyclePlanner;
import cn.chlchun.yiyundomain.core.lifecycle.RestorePlan;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Attachments;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.Quota;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.rules.CreateProposal;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/// 领地的全部修改操作。命令、按键和界面都走这里，行为一致。
///
/// 每个操作在写线程上基于最新快照校验操作者权限和领地约束，
/// 失败时返回全部原因，不发消息。发起者带 `bypassChecks` 时跳过权限、限额、保护区和冻结检查，
/// 但不会跳过重叠、父子包含这类结构约束。
public final class DomainService {
    public static final String REGION_RENAME = "region.rename";

    private final DomainWriter writer;
    private final ServerId server;
    private final OwnerNotice notices = new OwnerNotice();
    private volatile DomainRules rules;
    private volatile Policies policies = Policies.DEFAULT;
    private volatile RemoteGateway gateway = RemoteGateway.NONE;
    private volatile boolean allowMapHide;

    public void allowMapHide(boolean allowed) { allowMapHide = allowed; }

    public CompletableFuture<Result<Domain, List<Failure>>> mapAppearance(Actor actor, DomainAction.MapAppearance request) {
        DomainId id = request.domain();
        return at(id, actor, request, Domain.class, () -> edit(actor, id, "appearance", Role.OWNER, (snapshot, domain) -> {
            var failures = rules.checkEditable(snapshot, id);
            if (domain.version() != request.version()) { failures.add(new Failure.Stale(id, request.version(), domain.version())); }
            if (!allowMapHide && request.look().hidden() && !domain.appearance().map().hidden()) {
                failures.add(new Failure.NoPermission(id, true));
            }
            var publisher = request.look().publishedBy();
            if (publisher != null && (!domain.owner().equals(publisher) || request.look().hidden()
                    || !publisher.equals(domain.appearance().map().publishedBy()) && !publisher.equals(actor.player()))) {
                failures.add(new Failure.NoPermission(id, true));
            }
            return failures;
        }, (record, now) -> {
            var current = record.domain();
            if (current.appearance().map().equals(request.look())) { return record; }
            return record.withDomain(current.update(now, edit -> edit.appearance(current.appearance().withMap(request.look()))));
        }));
    }
    private volatile @Nullable Services services;
    private final List<PriceModifier> modifiers = new java.util.concurrent.CopyOnWriteArrayList<>();

    @FunctionalInterface
    public interface PriceModifier {
        BigDecimal apply(UUID player, UUID world, boolean resize, BigDecimal current);
    }

    public cn.chlchun.yiyundomain.api.Registration priceModifier(PriceModifier modifier) {
        modifiers.add(Objects.requireNonNull(modifier));
        return () -> modifiers.remove(modifier);
    }

    public DomainService(DomainWriter writer, ServerId server, DomainRules rules) {
        this.writer = Objects.requireNonNull(writer, "writer");
        this.server = Objects.requireNonNull(server, "server");
        this.rules = Objects.requireNonNull(rules, "rules");
        writer.addGate(notices);
    }

    /// 管理员修改领地时是否通知主人。
    public void notifyOwners(boolean enabled) {
        notices.enabled(enabled);
    }

    /// 配置热重载后更换校验规则。
    public void rules(DomainRules rules) {
        this.rules = Objects.requireNonNull(rules, "rules");
    }

    /// 新领地归属的服务器。
    public ServerId server() {
        return server;
    }

    public DomainRules rules() {
        return rules;
    }

    /// 配置热重载后更换价格、交易、维护费等规则。
    public void policies(Policies policies) {
        this.policies = Objects.requireNonNull(policies, "policies");
    }

    public Policies policies() {
        return policies;
    }

    public DomainWriter writer() {
        return writer;
    }

    /// 开启群组服后设置怎样转发对其他服领地的修改。
    public void gateway(RemoteGateway gateway) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
    }

    /// 在领地的归属服上执行一次修改。
    ///
    /// 本服的领地直接执行；其他服的转发过去；归属服离线时，只有网络管理员可以在本服代管。
    <T> CompletableFuture<Result<T, List<Failure>>> at(DomainId id, Actor actor, DomainAction action, Class<T> type,
                                                       Supplier<CompletableFuture<Result<T, List<Failure>>>> local) {
        Domain domain = snapshot().domain(id);
        if (domain == null || snapshot().isLocal(domain) || domain.server().equals(writer.perspective())) {
            return local.get();
        }
        ServerId home = domain.server();
        // 绕过模式只影响本服；能不能管理其他服的领地看管理范围。
        boolean admin = actor.scope().covers(home);
        if (gateway.isOnline(home)) {
            return gateway.forward(home, actor.via(server, Actor.Mode.REMOTE, admin), action)
                    .thenApply(result -> result.map(type::cast));
        }
        if (!admin || !actor.scope().network()) {
            return CompletableFuture.completedFuture(Result.err(List.of(new Failure.ServerOffline(home.value()))));
        }
        // 从头执行一遍，这次发起者标为代管，检查时用那台服的索引。
        return writer.stewardOf(home, () -> action.run(services(), actor.via(server, Actor.Mode.STEWARD, true)))
                .thenApply(result -> result.map(type::cast));
    }

    void services(Services services) {
        this.services = services;
    }

    private Services services() {
        return Objects.requireNonNull(services, "还没有用 Services.create 组装");
    }

    public DomainSnapshot snapshot() {
        return writer.snapshot();
    }

    // ———————————————————————— 价格 ————————————————————————

    /// 目前生效的价格。未接入经济时可拒绝原本需要付款的操作。
    public PricePolicy prices() {
        return writer.treasury().available() || policies.denyUnpaid() ? policies.price() : PricePolicy.FREE;
    }

    /// 这个世界的圈地方式。
    public ClaimMode mode(UUID world) {
        return policies.price().modes().of(world);
    }

    public DomainShape selection(DomainSnapshot snapshot, UUID world, Cuboid bounds) {
        return flatSelection(snapshot, world, bounds) ? DomainShape.flat(bounds) : DomainShape.of(bounds);
    }

    public boolean flatSelection(DomainSnapshot snapshot, UUID world, Cuboid bounds) {
        if (mode(world) != ClaimMode.FLAT) { return false; }
        Domain parent = enclosing(snapshot, world, bounds);
        return parent == null || parent.isFlat();
    }

    /// 新建领地的价格。
    public Money createPrice(DomainSnapshot snapshot, UUID owner, UUID world, Cuboid bounds) {
        return new Money(createQuote(snapshot, owner, world, bounds).total());
    }

    public record Quote(BigDecimal original, BigDecimal total, String promotion) {
        public BigDecimal saved() {
            return original.subtract(total);
        }
    }

    public Policies.Promotion promotion(DomainSnapshot snapshot, UUID player, UUID world, Instant now) {
        var current = policies;
        if (current.campaigns() == null) { return current.promotion(); }
        int owned = 0;
        for (DomainId id : snapshot.ownedIds(player)) {
            Domain domain = Objects.requireNonNull(snapshot.domain(id));
            if (domain.isTopLevel() && domain.state().isInWorld()) { owned++; }
        }
        return current.campaigns().select(player, world, owned, now);
    }

    private Quote quote(DomainSnapshot snapshot, UUID player, UUID world, boolean resize, BigDecimal original, BigDecimal previous) {
        if (original.signum() <= 0) {
            return new Quote(original, original, "");
        }
        Policies active = policies;
        Instant now = writer.now();
        var campaign = promotion(snapshot, player, world, now);
        BigDecimal rate = campaign.apply(active.claims().apply(player), now);
        BigDecimal total = Money.rounded(previous.add(original).multiply(rate)).amount()
                .subtract(Money.rounded(previous.multiply(rate)).amount());
        boolean promotion = campaign.active(now) && (campaign.stack()
                || campaign.rate().compareTo(rate) == 0);
        if (modifiers.isEmpty()) {
            return new Quote(original, total, promotion ? campaign.name() : "");
        }
        for (PriceModifier modifier : modifiers) {
            try {
                BigDecimal adjusted = modifier.apply(player, world, resize, total);
                if (adjusted.signum() < 0 || adjusted.scale() < -16 || adjusted.scale() > 32 || adjusted.precision() > 32) {
                    throw new IllegalArgumentException("附属返回的价格不合法");
                }
                total = Money.rounded(adjusted).amount();
            } catch (RuntimeException | LinkageError failure) {
                System.getLogger("YiyunDomain").log(System.Logger.Level.ERROR, "价格调整失败，保留原价", failure);
            }
        }
        return new Quote(original, total, promotion ? campaign.name() : "");
    }

    public Quote createQuote(DomainSnapshot snapshot, UUID owner, UUID world, Cuboid bounds) {
        if (!rules.safe(bounds, 0)) {
            return new Quote(BigDecimal.ZERO, BigDecimal.ZERO, "");
        }
        return createQuote(snapshot, owner, world, selection(snapshot, world, bounds));
    }

    public Quote createQuote(DomainSnapshot snapshot, UUID owner, UUID world, DomainShape shape) {
        if (!rules.safe(shape, 0)) { return new Quote(BigDecimal.ZERO, BigDecimal.ZERO, ""); }
        return createQuote(snapshot, owner, world, shape, snapshot.strictlyEnclosing(world, shape));
    }

    private Quote createQuote(DomainSnapshot snapshot, UUID owner, UUID world, DomainShape bounds, @Nullable Domain parent) {
        PricePolicy pricing = prices();
        return creationPrice(snapshot, owner, world, pricing, pricing.base(world, bounds, parent != null), parent != null);
    }

    public record PriceBreakdown(Money base, Quote quote) { }

    /// 试算一块新的顶层领地。格数不代表具体位置，不触发选区验证、扣款或写入。
    public PriceBreakdown quoteUnits(DomainSnapshot snapshot, UUID owner, UUID world, long units) {
        if (units <= 0) { throw new IllegalArgumentException("计价格数必须大于 0"); }
        PricePolicy pricing = prices();
        Money base = pricing.base(world, units, false);
        return new PriceBreakdown(base, creationPrice(snapshot, owner, world, pricing, base, false));
    }

    private Quote creationPrice(DomainSnapshot snapshot, UUID owner, UUID world, PricePolicy pricing, Money base, boolean subdomain) {
        int owned = 0;
        if (!subdomain && pricing.perDomain().signum() != 0) {
            for (DomainId id : snapshot.ownedIds(owner)) {
                Domain domain = Objects.requireNonNull(snapshot.domain(id));
                if (domain.isTopLevel() && domain.state().isInWorld()) {
                    owned++;
                }
            }
        }
        return quote(snapshot, owner, world, false, pricing.create(base, subdomain, owned).amount(), BigDecimal.ZERO);
    }

    /// 扩缩的差价：正数要补钱，负数是退款。绕过限制的管理员不收也不退。
    public BigDecimal resizePrice(DomainSnapshot snapshot, Actor actor, Domain domain, Cuboid bounds) {
        return resizeQuote(snapshot, actor, domain, bounds).total();
    }

    public Quote resizeQuote(DomainSnapshot snapshot, Actor actor, Domain domain, Cuboid bounds) {
        if (!rules.safe(bounds, 0) && !domain.shape().covers(bounds) || domain.shape().regions().size() != 1) {
            return new Quote(BigDecimal.ZERO, BigDecimal.ZERO, "");
        }
        return resizeQuote(snapshot, actor, domain, domain.shape().resize(domain.shape().regions().getFirst().id(), bounds));
    }

    public Quote resizeQuote(DomainSnapshot snapshot, Actor actor, Domain domain, DomainShape bounds) {
        if (!isCharged(actor) || !rules.safe(bounds, 0) && !domain.shape().covers(bounds)) {
            return new Quote(BigDecimal.ZERO, BigDecimal.ZERO, "");
        }
        BigDecimal price = prices().resize(domain.world(), domain.shape(), bounds, !domain.isTopLevel(), spent(snapshot, domain));
        BigDecimal previous = price.signum() <= 0 ? BigDecimal.ZERO
                : prices().base(domain.world(), domain.shape(), !domain.isTopLevel()).amount();
        return quote(snapshot, actor.player(), domain.world(), true, isRefunded(actor, domain) ? price : price.max(BigDecimal.ZERO), previous);
    }

    /// 删除一块领地（连同一起删除的子领地）时主人能拿回多少，已经扣除欠缴的维护费。欠得比退款多时为 0。
    public Money deleteRefund(DomainSnapshot snapshot, Actor actor, Domain domain) {
        if (!domain.state().isInWorld() || !isRefunded(actor, domain)) {
            return Money.ZERO;
        }
        Money total = Money.ZERO;
        for (Domain deleted : snapshot.sameOwnerSubtree(domain, d -> d.state().isInWorld())) {
            total = total.plus(prices().delete(spent(snapshot, deleted)));
        }
        return total.minus(arrears(snapshot, domain));
    }

    /// 只退给主人自己：上级领地的主人也能调整、删除里面别人的子领地，不能把别人花的钱退给自己。没有退的留在账上。
    private boolean isRefunded(Actor actor, Domain domain) {
        return isCharged(actor) && domain.owner().equals(actor.player()) && writer.treasury().available();
    }

    private static Money spent(DomainSnapshot snapshot, Domain domain) {
        DomainRecord record = snapshot.record(domain.id());
        return record == null ? Money.ZERO : record.spent();
    }

    /// 一块领地连同同主人的子领地欠缴的维护费。
    public static Money arrears(DomainSnapshot snapshot, Domain domain) {
        Money total = Money.ZERO;
        for (Domain part : snapshot.sameOwnerSubtree(domain, d -> d.state().isInWorld())) {
            Upkeep upkeep = Objects.requireNonNull(snapshot.record(part.id())).upkeep();
            total = upkeep == null ? total : total.plus(upkeep.arrears());
        }
        return total;
    }

    /// 余额是否足够。
    public List<Failure> checkFunds(UUID player, Money price) {
        if (price.isZero()) {
            return List.of();
        }
        if (!writer.treasury().available()) {
            return List.of(new Failure.EconomyUnavailable());
        }
        BigDecimal balance = writer.treasury().balance(player);
        return balance.compareTo(price.amount()) >= 0 ? List.of()
                : List.of(new Failure.InsufficientFunds(price.amount(), balance));
    }

    /// 单独收一笔费用，例如传送费。金额为 0 时直接成功。
    public CompletableFuture<Result<Boolean, List<Failure>>> charge(UUID player, String name, DomainId domain,
                                                                    String kind, Money amount) {
        return pay(player, name, domain, kind, amount, Payment.charge(kind, player, amount));
    }

    /// 退还 [#charge] 收的费用。
    public CompletableFuture<Result<Boolean, List<Failure>>> refund(UUID player, String name, DomainId domain,
                                                                    String kind, Money amount) {
        return pay(player, name, domain, kind, amount, Payment.refund(kind, player, amount));
    }

    private CompletableFuture<Result<Boolean, List<Failure>>> pay(UUID player, String name, DomainId domain,
                                                                  String kind, Money amount, Payment payment) {
        return amount.isZero() ? CompletableFuture.completedFuture(Result.ok(true))
                : writer.submit((_, now) -> Result.ok(new DomainWriter.Plan<>(ChangeSet.builder().build(),
                        new HistoryEntry(domain, Actor.player(player, name), kind, now), _ -> true).with(List.of(payment))));
    }

    List<Failure> checkTrade(boolean enabled) {
        if (!enabled) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.trade_disabled"));
        }
        return writer.treasury().available() ? List.of() : List.of(new Failure.EconomyUnavailable());
    }

    /// 失败的唯一原因是付不起。
    static boolean isUnpaid(List<Failure> failures) {
        return failures.size() == 1 && failures.getFirst() instanceof Failure.InsufficientFunds;
    }

    /// 管理员操作和没有玩家的操作不收费。
    private static boolean isCharged(Actor actor) {
        return actor.player() != null && !actor.skips("economy");
    }

    // ———————————————————————— 创建、范围、名称 ————————————————————————

    /// 创建领地。范围完全落在某块领地里时，自动成为其中最深一块的子领地。
    public CompletableFuture<Result<Domain, List<Failure>>> create(Actor actor, String name, UUID owner, UUID world,
                                                                   Cuboid bounds, LimitProfile limits,
                                                                   WorldBounds height) {
        return create(actor, name, owner, world, bounds, RuleSet.EMPTY, limits, height);
    }

    /// 创建领地，同时设好访客规则（例如"农田区"预设）。
    public CompletableFuture<Result<Domain, List<Failure>>> create(Actor actor, String name, UUID owner, UUID world,
                                                                   Cuboid bounds, RuleSet guestRules,
                                                                   LimitProfile limits, WorldBounds height) {
        return create(actor, name, owner, world, bounds, guestRules, limits, height, true);
    }

    /// @param charge 是否收费；服主信任的附属插件可以免费创建
    public CompletableFuture<Result<Domain, List<Failure>>> create(Actor actor, String name, UUID owner, UUID world,
                                                                   Cuboid bounds, RuleSet guestRules, LimitProfile limits,
                                                                   WorldBounds height, boolean charge) {
        return create(actor, name, owner, world, bounds, guestRules, limits, height, charge, null);
    }

    public CompletableFuture<Result<Domain, List<Failure>>> create(Actor actor, String name, UUID owner, UUID world,
            Cuboid bounds, RuleSet guestRules, LimitProfile limits, WorldBounds height, boolean charge, @Nullable BigDecimal expected) {
        if (!rules.safe(bounds, 0)) {
            return CompletableFuture.completedFuture(Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection"))));
        }
        return create(actor, name, owner, world, selection(snapshot(), world, bounds), guestRules, limits, height, charge, expected);
    }

    public CompletableFuture<Result<Domain, List<Failure>>> create(Actor actor, String name, UUID owner, UUID world,
            DomainShape bounds, RuleSet guestRules, LimitProfile limits, WorldBounds height, boolean charge, @Nullable BigDecimal expected) {
        return create(actor, name, owner, world, bounds, guestRules, limits, height, charge, expected, null);
    }

    public CompletableFuture<Result<Domain, List<Failure>>> create(Actor actor, String name, UUID owner, UUID world,
            DomainShape bounds, RuleSet guestRules, LimitProfile limits, WorldBounds height, boolean charge,
            @Nullable BigDecimal expected, Draft.@Nullable Parent binding) {
        return writer.submit((snapshot, now) -> {
            if (!rules.safe(bounds, 0)) { return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection"))); }
            Creation checked = assessCreate(snapshot, actor, name, owner, world, bounds, limits, height, charge);
            var invalid = checkParent(snapshot, world, checked.shape(), binding);
            if (invalid != null) { return Result.err(List.of(invalid)); }
            if (!checked.failures.isEmpty()) {
                return Result.err(checked.failures);
            }
            Domain created = Domain.create(new DomainId(UuidV7.next()), name, owner, server, world, checked.shape(), checked.parent, now);
            if (!guestRules.isEmpty()) {
                if (checked.parent() != null) {
                    var denied = authorize(snapshot, actor, checked.parent(), Management.RULE_GUEST);
                    if (!denied.isEmpty()) { return Result.err(denied); }
                }
                created = created.amend(editor -> editor.guestRules(replace(snapshot.flags(), RuleSet.EMPTY, guestRules)));
            }
            Money price = checked.price;
            if (expected != null && expected.compareTo(price.amount()) != 0) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.price_changed")));
            }
            return plan(ChangeSet.upsert(DomainRecord.of(created)), actor, created.id(), "create", now)
                    .map(plan -> actor.skips("limit") ? plan : plan.guardQuota(owner, limits))
                    .map(plan -> price.isZero() ? plan
                            : plan.with(List.of(Payment.charge("create", actor.player(), price))));
        });
    }

    public static @Nullable Failure checkParent(DomainSnapshot snapshot, UUID world, DomainShape shape, Draft.@Nullable Parent binding) {
        if (binding == null) { return null; }
        Domain enclosing = snapshot.strictlyEnclosing(world, shape);
        if (binding.id() == null) { return enclosing == null ? null : new Failure.Overlap(List.of(enclosing.id())); }
        Domain parent = snapshot.domain(binding.id());
        if (parent == null || !snapshot.isLocal(parent)) { return new Failure.NotFound(binding.id()); }
        if (parent.version() != binding.version()) { return new Failure.Stale(parent.id(), binding.version(), parent.version()); }
        if (!parent.world().equals(world) || !parent.shape().strictlyCovers(shape)) {
            return new Failure.OutsideParent(parent.id());
        }
        if (enclosing == null || !parent.id().equals(enclosing.id())) {
            return enclosing == null ? new Failure.OutsideParent(parent.id()) : new Failure.Overlap(List.of(enclosing.id()));
        }
        return null;
    }

    public record Floors(Draft.Parent parent, int bottom, int height, int count, int gap, String pattern, DomainSettings settings) {
        public Floors {
            if (parent.id() == null || height < 1 || count < 1 || count > 32 || gap < 0 || !pattern.contains("{n}")) {
                throw new IllegalArgumentException("Invalid floors");
            }
        }
    }

    public record FloorQuote(List<DomainRecord> floors, Money total) {
        public FloorQuote { floors = List.copyOf(floors); }
    }

    public Result<FloorQuote, List<Failure>> previewFloors(DomainSnapshot snapshot, Actor actor, Floors input,
                                                          LimitProfile limits, WorldBounds height, Instant now) {
        DomainId id = Objects.requireNonNull(input.parent().id());
        Domain parent = snapshot.domain(id);
        if (parent == null || !snapshot.isLocal(parent) || actor.player() == null) { return Result.err(List.of(new Failure.NotFound(id))); }
        if (parent.version() != input.parent().version()) { return Result.err(List.of(new Failure.Stale(id, input.parent().version(), parent.version()))); }
        if (!input.settings().equals(DomainSettings.DEFAULT)) {
            var denied = authorize(snapshot, actor, parent, Management.SETTINGS);
            if (!denied.isEmpty()) { return Result.err(denied); }
        }
        var records = new ArrayList<DomainRecord>();
        Money total = Money.ZERO;
        Cuboid bounds = parent.isFlat() ? parent.bounds().withHeight(height.minY(), height.maxY()) : parent.bounds();
        for (int index = 0; index < input.count(); index++) {
            long low = input.bottom() + index * ((long) input.height() + input.gap());
            long high = low + input.height() - 1;
            if (low < bounds.minY() || high > bounds.maxY()) { return Result.err(List.of(new Failure.OutsideParent(id))); }
            DomainShape shape;
            try {
                var slab = new Cuboid(bounds.minX(), (int) low, bounds.minZ(), bounds.maxX(), (int) high, bounds.maxZ());
                shape = RegionDraft.clip(DomainShape.of(slab), parent.shape());
            } catch (IllegalArgumentException | ArithmeticException invalid) { return Result.err(List.of(new Failure.OutsideParent(id))); }
            var invalid = checkParent(snapshot, parent.world(), shape, input.parent());
            if (invalid != null) { return Result.err(List.of(invalid)); }
            String name = input.pattern().replace("{n}", Integer.toString(index + 1));
            Creation check = assessCreate(snapshot, actor, name, parent.owner(), parent.world(), shape, limits, height, true);
            if (!check.failures().isEmpty()) { return Result.err(check.failures()); }
            Domain floor = Domain.create(new DomainId(UuidV7.next()), name, parent.owner(), server, parent.world(), shape, parent, now)
                    .amend(editor -> editor.settings(input.settings()));
            var record = DomainRecord.of(floor).withSpent(check.price());
            total = total.plus(check.price());
            records.add(record);
            snapshot = snapshot.apply(ChangeSet.upsert(record));
        }
        var insufficient = checkFunds(actor.player(), total);
        return insufficient.isEmpty() ? Result.ok(new FloorQuote(records, total)) : Result.err(insufficient);
    }

    public CompletableFuture<Result<Domain, List<Failure>>> createFloors(Actor actor, Floors input, LimitProfile limits,
                                                                          WorldBounds height, Money expected) {
        return writer.submit((snapshot, now) -> previewFloors(snapshot, actor, input, limits, height, now).flatMap(quote -> {
            if (quote.total().compareTo(expected) != 0) { return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.price_changed"))); }
            return plan(ChangeSet.upsertAll(quote.floors()), actor, Objects.requireNonNull(input.parent().id()), "create.floors", now)
                    .map(plan -> actor.skips("limit") ? plan : plan.guardQuota(quote.floors().getFirst().domain().owner(), limits))
                    .map(plan -> expected.isZero() ? plan : plan.with(List.of(Payment.charge("create.floors", actor.player(), expected))));
        }));
    }

    /// 创建前的预检，和 [#create] 使用同一套校验，可以在任何线程上调用。
    public List<Failure> checkCreate(DomainSnapshot snapshot, Actor actor, String name, UUID owner, UUID world,
                                     Cuboid bounds, LimitProfile limits, WorldBounds height) {
        if (!rules.safe(bounds, 0)) { return List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection")); }
        return assessCreate(snapshot, actor, name, owner, world, selection(snapshot, world, bounds), limits, height, true).failures;
    }

    public record Creation(DomainShape shape, @Nullable Domain parent, Money price, List<Failure> failures) {
        public Creation { failures = List.copyOf(failures); }

        static Creation denied(DomainShape shape, String reason) {
            return new Creation(shape, null, Money.ZERO, List.of(new Failure.InvalidRequest(reason)));
        }
    }

    public Creation assessCreate(DomainSnapshot snapshot, Actor actor, String name, UUID owner, UUID world,
                                      DomainShape bounds, LimitProfile limits, WorldBounds height, boolean charge) {
        if (!rules.safe(bounds, 0) || bounds.nextId() > DomainShape.MAX_REGIONS * 128) {
            return Creation.denied(bounds, "yiyundomain.failure.unsafe_selection");
        }
        if (!actor.bypassChecks() && !rules.canClaim(world)) {
            return Creation.denied(bounds, "yiyundomain.failure.claim_disabled");
        }
        Domain parent = snapshot.strictlyEnclosing(world, bounds);
        if (bounds.flat() && mode(world) != ClaimMode.FLAT && (parent == null || !parent.isFlat())) {
            return Creation.denied(bounds, "yiyundomain.failure.claim_dimension");
        }
        if (bounds.flat() || parent == null && mode(world) == ClaimMode.FLAT) {
            try {
                bounds = bounds.asFlat(height.minY(), height.maxY());
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                return Creation.denied(bounds, "yiyundomain.failure.claim_dimension");
            }
        }
        List<Failure> failures = new ArrayList<>();
        if (parent != null) {
            if (Delivery.blocked(parent)) { failures.add(Delivery.BLOCKED); }
            var denied = authorize(snapshot, actor, parent, Management.CHILD_CREATE);
            failures.addAll(denied);
            if (denied.isEmpty() && !actor.bypassChecks() && !parent.owner().equals(actor.player()) && !parent.owner().equals(owner)) {
                failures.add(new Failure.NoPermission(parent.id(), true));
            }
        }
        failures.addAll(rules.checkCreate(snapshot,
                new CreateProposal(name, owner, world, bounds, parent == null ? null : parent.id()),
                actor.skips("limit") ? LimitProfile.UNLIMITED : limits, height));
        Money price = Money.ZERO;
        if (charge && isCharged(actor)) {
            price = new Money(createQuote(snapshot, owner, world, bounds, parent).total());
            failures.addAll(checkFunds(actor.player(), price));
        }
        return new Creation(bounds, parent, price, relax(actor, failures));
    }

    /// 完全包含这个范围的最深一块领地；没有时返回 `null`。
    public static @Nullable Domain enclosing(DomainSnapshot snapshot, UUID world, Cuboid bounds) {
        return snapshot.strictlyEnclosing(world, bounds);
    }

    /// 设置管理员单独给一名玩家的额度，全网有效。
    public CompletableFuture<Result<Quota, List<Failure>>> setQuota(Actor actor, Quota quota) {
        return writer.submit((_, now) -> {
            DomainId none = new DomainId(new UUID(0, 0));
            List<Failure> failures = requireAdmin(actor, none);
            return failures.isEmpty() ? Result.ok(new DomainWriter.Plan<>(ChangeSet.builder().build(),
                    new HistoryEntry(none, actor, "quota", now), _ -> quota).with(SideEffects.builder().quota(quota).build()))
                    : Result.err(failures);
        });
    }

    /// 扩缩。
    ///
    /// @param expectedVersion 编辑草稿所基于的版本号；为空时不检查
    public CompletableFuture<Result<Domain, List<Failure>>> resize(Actor actor, DomainId id, Cuboid bounds,
                                                                   @Nullable Long expectedVersion,
                                                                   LimitProfile limits, WorldBounds height) {
        return resize(actor, id, bounds, expectedVersion, limits, height, null);
    }

    public CompletableFuture<Result<Domain, List<Failure>>> resize(Actor actor, DomainId id, Cuboid bounds,
            @Nullable Long expectedVersion, LimitProfile limits, WorldBounds height, @Nullable BigDecimal expected) {
        Domain current = snapshot().domain(id);
        if (current == null) { return CompletableFuture.completedFuture(Result.err(List.of(new Failure.NotFound(id)))); }
        if (current.shape().regions().size() != 1 || !rules.safe(bounds, current.depth()) && !current.shape().covers(bounds)) {
            return CompletableFuture.completedFuture(Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection"))));
        }
        return reshape(actor, id, current.shape().resize(current.shape().regions().getFirst().id(), bounds),
                expectedVersion == null ? current.version() : expectedVersion, limits, height, expected);
    }

    public CompletableFuture<Result<Domain, List<Failure>>> delivery(Actor actor, DomainAction.DeliveryHold request) {
        return at(request.domain(), actor, request, Domain.class, () -> writer.submit((snapshot, now) ->
                Delivery.change(snapshot, actor, request.domain(), request.contract(), request.reason(), now)));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> merge(Actor actor, DomainAction.MergeDomains request) {
        return at(request.domain(), actor, request, Domain.class, () -> writer.submit((snapshot, now) ->
                Structure.merge(rules, snapshot, actor, request, now)));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> separate(Actor actor, DomainAction.SeparateDomain request) {
        return at(request.domain(), actor, request, Domain.class, () -> writer.submit((snapshot, now) ->
                Structure.separate(rules, prices(), snapshot, actor, request, now)));
    }

    private static boolean regionNamesOnly(DomainShape before, DomainShape after) {
        if (before.flat() != after.flat() || before.nextId() != after.nextId()
                || before.regions().size() != after.regions().size()) { return false; }
        boolean renamed = false;
        for (int index = 0; index < before.regions().size(); index++) {
            var original = before.regions().get(index);
            var proposed = after.regions().get(index);
            if (original.id() != proposed.id() || !original.bounds().equals(proposed.bounds())) { return false; }
            renamed |= !original.name().equals(proposed.name());
        }
        return renamed;
    }

    public CompletableFuture<Result<Domain, List<Failure>>> reshape(Actor actor, DomainId id, DomainShape requested,
            long expectedVersion, LimitProfile limits, WorldBounds height, @Nullable BigDecimal expected) {
        return at(id, actor, new DomainAction.Reshape(id, requested, expectedVersion, limits, height, expected), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain domain = record.domain();
            List<Failure> failures = resizeAccess(snapshot, actor, domain);
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            if (expectedVersion != domain.version()) {
                return Result.err(List.of(new Failure.Stale(id, expectedVersion, domain.version())));
            }
            Resize checked = assessResize(snapshot, actor, domain, requested, limits, height);
            if (!checked.failures.isEmpty()) {
                return Result.err(checked.failures);
            }
            DomainShape bounds = checked.shape();
            BigDecimal price = checked.price;
            if (expected != null && expected.compareTo(price) != 0) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.price_changed")));
            }
            if (regionNamesOnly(domain.shape(), bounds)) {
                var renamed = record.withDomain(domain.update(now, editor -> editor.shape(bounds)));
                return plan(ChangeSet.upsert(renamed), actor, id, REGION_RENAME, now);
            }
            // 退不退、退多少由比例决定，去掉的那部分花费都要划掉，否则之后删除时又会算一次。补的钱由写线程记上。
            Money released = isRefunded(actor, domain)
                    ? prices().released(domain.world(), domain.shape(), bounds, !domain.isTopLevel(), record.spent()) : Money.ZERO;
            ChangeSet changes = domain.shape().equals(bounds) ? ChangeSet.builder().build()
                    : ChangeSet.upsert(record.withDomain(domain.update(now, editor -> editor.shape(bounds))).withSpent(record.spent().minus(released)));
            return plan(changes, actor, id, "resize", now)
                    .map(plan -> actor.skips("limit") ? plan : plan.guardQuota(domain.owner(), limits))
                    .map(plan -> plan.with(switch (price.signum()) {
                        case 1 -> List.of(Payment.charge("resize", actor.player(), new Money(price)));
                        case -1 -> List.of(Payment.refund("resize", actor.player(), new Money(price.negate())));
                        default -> List.of();
                    }));
        }));
    }

    /// 扩缩前的预检，和 [#resize] 使用同一套校验，可以在任何线程上调用。
    public List<Failure> checkResize(DomainSnapshot snapshot, Actor actor, Domain domain, Cuboid bounds,
                                     LimitProfile limits, WorldBounds height) {
        if (domain.shape().regions().size() != 1 || !rules.safe(bounds, domain.depth()) && !domain.shape().covers(bounds)) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection"));
        }
        return assessResize(snapshot, actor, domain, domain.shape().resize(domain.shape().regions().getFirst().id(), bounds), limits, height).failures;
    }

    public record Resize(DomainShape shape, BigDecimal price, List<Failure> failures) {
        public Resize { failures = List.copyOf(failures); }
    }

    private static List<Failure> resizeAccess(DomainSnapshot snapshot, Actor actor, Domain domain) {
        return domain.parentId() == null ? authorize(snapshot, actor, domain, Role.OWNER)
                : authorize(snapshot, actor, domain, Management.CHILD_EDIT);
    }

    public Resize assessResize(DomainSnapshot snapshot, Actor actor, Domain domain, DomainShape requested,
                                LimitProfile limits, WorldBounds height) {
        var denied = resizeAccess(snapshot, actor, domain);
        if (!denied.isEmpty()) { return new Resize(requested, BigDecimal.ZERO, denied); }
        DomainShape bounds;
        try {
            bounds = requested.flat() ? requested.asFlat(domain.bounds().minY(), domain.bounds().maxY()) : requested;
        } catch (ArithmeticException invalid) {
            return new Resize(requested, BigDecimal.ZERO, List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection")));
        }
        DomainRecord record = Objects.requireNonNull(snapshot.record(domain.id()));
        if (Delivery.blocked(domain)) { return new Resize(bounds, BigDecimal.ZERO, List.of(Delivery.BLOCKED)); }
        if (record.isLeased()) { return new Resize(bounds, BigDecimal.ZERO, List.of(new Failure.Leased(domain.id()))); }
        if (record.sale() != null || record.rental() != null) {
            return new Resize(bounds, BigDecimal.ZERO, List.of(new Failure.InvalidRequest("yiyundomain.failure.region_listed")));
        }
        if (regionNamesOnly(domain.shape(), bounds)) {
            return new Resize(bounds, BigDecimal.ZERO, relax(actor, rules.checkRegionNames(snapshot, domain, bounds)));
        }
        if (bounds.nextId() < domain.shape().nextId() || bounds.nextId() - domain.shape().nextId() > DomainShape.MAX_REGIONS * 128
                || bounds.regions().stream().anyMatch(part -> part.id() < domain.shape().nextId()
                && domain.shape().regions().stream().noneMatch(old -> old.id() == part.id()))) {
            return new Resize(bounds, BigDecimal.ZERO, List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection")));
        }
        Position spot = domain.teleport();
        if (spot != null && !bounds.contains((int) Math.floor(spot.x()), (int) Math.floor(spot.y()), (int) Math.floor(spot.z()))) {
            return new Resize(bounds, BigDecimal.ZERO, List.of(new Failure.InvalidRequest("yiyundomain.failure.teleport_outside")));
        }
        if (!actor.bypassChecks() && !rules.canClaim(domain.world()) && !domain.shape().covers(bounds)) {
            return new Resize(bounds, BigDecimal.ZERO, List.of(new Failure.InvalidRequest("yiyundomain.failure.claim_disabled")));
        }
        List<Failure> failures = new ArrayList<>(rules.checkResize(snapshot, domain.id(), bounds,
                actor.skips("limit") ? LimitProfile.UNLIMITED : limits, height));
        BigDecimal price = BigDecimal.ZERO;
        if (isCharged(actor)) {
            price = resizeQuote(snapshot, actor, domain, bounds).total();
            failures.addAll(checkFunds(actor.player(), new Money(price.max(BigDecimal.ZERO))));
        }
        return new Resize(bounds, price, relax(actor, failures));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> patch(Actor actor, DomainId id, DomainEdit.Patch patch, LimitProfile limits) {
        return at(id, actor, new DomainAction.Patch(id, patch, limits), Domain.class, () -> writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain domain = record.domain();
            var denied = new ArrayList<Failure>();
            if (patch.name() != null) { denied.addAll(authorize(snapshot, actor, domain, Role.OWNER)); }
            if (patch.member() != null) {
                denied.addAll(authorize(snapshot, actor, domain, Management.MEMBER_ADD));
                denied.addAll(delegate(snapshot, actor, domain, patch.member(), null));
            }
            if (patch.removedMember() != null) { denied.addAll(authorize(snapshot, actor, domain, Management.MEMBER_REMOVE)); }
            for (boolean environment : patch.rules().stream().map(DomainEdit.Rule::environment).distinct().toList()) {
                denied.addAll(authorize(snapshot, actor, domain, environment ? Management.RULE_ENVIRONMENT : Management.RULE_GUEST));
            }
            if (!denied.isEmpty()) { return Result.err(denied.stream().distinct().toList()); }
            if (patch.expectedVersion() != domain.version()) {
                return Result.err(List.of(new Failure.Stale(id, patch.expectedVersion(), domain.version())));
            }
            List<Failure> failures = rules.checkEditable(snapshot, id);
            if (patch.name() != null) {
                failures.addAll(rules.checkRename(snapshot, id, patch.name()));
            }
            if (patch.member() != null) {
                failures.addAll(rules.checkMember(snapshot, id, patch.member(), limits));
                if (domain.owner().equals(patch.member()) || record.members().containsKey(patch.member())) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.already_member"));
                }
            }
            if (patch.removedMember() != null) {
                failures.addAll(memberFailures(snapshot, actor, domain, patch.removedMember(), false));
            }
            RuleSet environment = domain.envRules();
            RuleSet guests = domain.guestRules();
            for (DomainEdit.Rule rule : patch.rules()) {
                Set<FlagKey> targets = open(snapshot.flags(), actor, List.of(rule.flag()));
                failures.addAll(flagFailures(snapshot.flags(), actor.bypassChecks(), targets,
                        rule.environment() ? FlagKind.ENVIRONMENT : FlagKind.PRIVILEGE));
                for (FlagKey target : targets) {
                    if (rule.environment()) { environment = environment.with(target, rule.value()); }
                    else { guests = guests.with(target, rule.value()); }
                }
            }
            if (!failures.isEmpty()) { return Result.err(failures.stream().distinct().toList()); }
            Domain updated = domain.withRules(environment, guests, now);
            if (patch.name() != null) { updated = updated.amend(editor -> editor.name(patch.name())); }
            DomainRecord result = record.withDomain(updated);
            if (patch.member() != null) {
                result = result.withMember(new Member(id, patch.member(), granted(snapshot, domain, null), false, RuleSet.EMPTY, now, null));
            }
            if (patch.removedMember() != null) { result = result.withoutMember(patch.removedMember()); }
            return plan(ChangeSet.upsert(result), actor, id, "patch", now);
        }));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> rename(Actor actor, DomainId id, String name) {
        return at(id, actor, new DomainAction.Rename(id, name), Domain.class, () -> edit(actor, id, "rename", Role.OWNER, (snapshot, _) -> {
            List<Failure> failures = new ArrayList<>(rules.checkEditable(snapshot, id));
            failures.addAll(rules.checkRename(snapshot, id, name));
            return failures;
        }, (record, now) -> record.withDomain(record.domain().update(now, e -> e.name(name)))));
    }

    /// 删除领地：同主人的子领地一起删除，其他人的子领地挂到上一级（见 [LifecyclePlanner#delete]）。
    /// 冻结中的领地也可以删除；要删除的部分里有进行中的租约时不能删除。归档的领地用 [#purge]。
    public CompletableFuture<Result<Domain, List<Failure>>> delete(Actor actor, DomainId id) {
        return at(id, actor, new DomainAction.Delete(id), Domain.class, () -> remove(actor, id, "delete", false));
    }

    /// 永久清除归档的领地，释放名称。只有管理员可以。
    public CompletableFuture<Result<Domain, List<Failure>>> purge(Actor actor, DomainId id) {
        return at(id, actor, new DomainAction.Purge(id), Domain.class, () -> remove(actor, id, "purge", true));
    }

    private CompletableFuture<Result<Domain, List<Failure>>> remove(Actor actor, DomainId id, String action,
                                                                    boolean archived) {
        return writer.submit((snapshot, now) -> {
            Domain domain = snapshot.domain(id);
            if (domain == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            List<Failure> failures = new ArrayList<>(archived
                    ? requireAdmin(actor, id) : authorize(snapshot, actor, domain, Role.OWNER));
            if (archived == domain.state().isInWorld()) {
                failures.add(new Failure.InvalidState(id, domain.state()));
            }
            DeletePlan plan = LifecyclePlanner.delete(snapshot, id, now);
            for (Domain deleted : plan.deleted()) {
                if (Delivery.blocked(deleted)) { failures.add(Delivery.BLOCKED); }
                if (!actor.bypassChecks() && snapshot.isLeased(deleted.id())) {
                    failures.add(new Failure.Leased(deleted.id()));
                }
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            SideEffects.Builder effects = SideEffects.builder();
            List<Payment> payments = new ArrayList<>();
            Set<DomainId> deleted = new HashSet<>();
            for (Domain gone : plan.deleted()) {
                deleted.add(gone.id());
                endLease(Objects.requireNonNull(snapshot.record(gone.id())), now, effects, payments);
            }
            writer.mailbox().requests().stream().filter(request -> deleted.contains(request.domain()))
                    .forEach(request -> effects.removeRequest(request.id()));
            payments.add(Payment.refund("delete", domain.owner(), deleteRefund(snapshot, actor, domain)));
            return Result.ok(new DomainWriter.Plan<>(plan.changes(snapshot),
                    new HistoryEntry(id, actor, action, now), _ -> domain).with(effects.build())
                    .with(payments));
        });
    }

    /// 领地被归档或删除时终止租约：按剩余时间退款，并通知租户。出租人付不起时由服务器垫付，不能让租户吃亏。
    private static void endLease(DomainRecord record, Instant now, SideEffects.Builder effects,
                                 List<Payment> payments) {
        Rental rental = record.rental();
        if (rental == null || rental.tenant() == null) {
            return;
        }
        Money refund = RentalService.refund(rental, now);
        payments.add(new Payment("rent.refund", record.domain().owner(), rental.tenant(), refund, Money.ZERO, true));
        effects.send(InboxEntry.of(Objects.requireNonNull(rental.tenant()), Notice.of("yiyundomain.notice.lease_cancelled")
                .domain(record.domain()).money("refund", refund), now));
    }

    // ———————————————————————— 设置 ————————————————————————

    /// 设置传送点；`null` 表示清除，使用安全落点。必须在领地范围内。
    public CompletableFuture<Result<Domain, List<Failure>>> setTeleport(Actor actor, DomainId id,
                                                                        @Nullable Position position) {
        return at(id, actor, new DomainAction.SetTeleport(id, position), Domain.class, () -> edit(actor, id, "teleport", Management.TELEPORT, (snapshot, domain) -> {
            List<Failure> failures = rules.checkEditable(snapshot, id);
            if (position != null && !domain.shape().contains((int) Math.floor(position.x()),
                    (int) Math.floor(position.y()), (int) Math.floor(position.z()))) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.teleport_outside"));
            }
            return failures;
        }, (record, now) -> record.withDomain(record.domain().update(now, e -> e.teleport(position)))));
    }

    /// 显示名称、简介、进出消息的最大长度。
    public static final int MAX_DISPLAY_NAME = 64;
    public static final int MAX_DESCRIPTION = 200;

    /// 名称、显示名称和外观一起修改，要么全部生效，要么都不变。
    ///
    /// @param name        新的领地名，只有主人能改；为空表示不变
    /// @param displayName 为空表示使用领地名
    public CompletableFuture<Result<Domain, List<Failure>>> decorate(Actor actor, DomainId id, @Nullable String name,
                                                                     @Nullable String displayName, UnaryOperator<Appearance> change) {
        Domain current = snapshot().domain(id);
        if (current == null) {
            return CompletableFuture.completedFuture(Result.err(List.of(new Failure.NotFound(id))));
        }
        return at(id, actor, new DomainAction.Decorate(id, name, displayName, change.apply(current.appearance())), Domain.class, () -> edit(actor, id, "appearance", Management.APPEARANCE, (snapshot, domain) -> {
            List<Failure> failures = rules.checkEditable(snapshot, id);
            if (name != null && !name.equals(domain.name())) {
                failures.addAll(authorize(snapshot, actor, domain, Role.OWNER));
                failures.addAll(rules.checkRename(snapshot, id, name));
            }
            Appearance updated = change.apply(domain.appearance());
            if (isLong(displayName, MAX_DISPLAY_NAME) || isLong(updated.description(), MAX_DESCRIPTION)
                    || isLong(updated.enterMessage(), MAX_DESCRIPTION) || isLong(updated.leaveMessage(), MAX_DESCRIPTION)) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.appearance_too_long"));
            }
            return failures;
        }, (record, now) -> {
            Domain domain = record.domain();
            Appearance updated = change.apply(domain.appearance()).withMap(domain.appearance().map());
            String renamed = name == null ? domain.name() : name;
            return updated.equals(domain.appearance()) && Objects.equals(displayName, domain.displayName()) && renamed.equals(domain.name())
                    ? record : record.withDomain(domain.update(now, e -> e.name(renamed).displayName(displayName).appearance(updated)));
        }));
    }

    private static boolean isLong(@Nullable String text, int max) {
        return text != null && text.length() > max;
    }

    /// 修改附属插件的附加数据。跟随领地的生命周期，不受冻结和租约限制。
    ///
    /// @param values 要改的键；值为空表示删除
    public CompletableFuture<Result<Domain, List<Failure>>> setAttachments(Actor actor, DomainId id, String namespace,
                                                                           Map<String, Optional<String>> values) {
        return setAttachments(actor, id, namespace, values, 0);
    }

    public CompletableFuture<Result<Domain, List<Failure>>> setAttachments(Actor actor, DomainId id, String namespace,
            Map<String, Optional<String>> values, long expectedVersion) {
        if (Holds.NAMESPACE.equals(namespace)) {
            return CompletableFuture.completedFuture(Result.err(List.of(new Failure.NoPermission(id, true))));
        }
        var request = new DomainAction.SetAttachments(id, namespace, values, expectedVersion);
        return at(id, actor, request, Domain.class, () -> edit(actor, id, "attachment", Role.GUEST,
                (_, current) -> expectedVersion == 0 || expectedVersion == current.version() ? List.of()
                        : List.of(new Failure.Stale(id, expectedVersion, current.version())), (record, now) -> {
            Attachments updated = record.domain().attachments();
            for (Map.Entry<String, Optional<String>> value : request.values().entrySet()) {
                updated = value.getValue().isPresent() ? updated.put(namespace, value.getKey(), value.getValue().get())
                        : updated.remove(namespace, value.getKey());
            }
            Attachments changed = updated;
            return changed.equals(record.domain().attachments()) ? record
                    : record.withDomain(record.domain().update(now, e -> e.attachments(changed)));
        }));
    }

    /// 子领地的继承设置。
    public CompletableFuture<Result<Domain, List<Failure>>> setSettings(Actor actor, DomainId id,
                                                                        DomainSettings settings) {
        return at(id, actor, new DomainAction.SetSettings(id, settings), Domain.class, () -> edit(actor, id, "settings", Management.SETTINGS, (snapshot, domain) -> {
            List<Failure> failures = rules.checkEditable(snapshot, id);
            if (domain.isTopLevel()) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.not_subdomain"));
            }
            DomainRecord record = Objects.requireNonNull(snapshot.record(id));
            if (record.rental() != null && !settings.isIndependent()) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.rental_needs_independent"));
            }
            return failures;
        }, (record, now) -> record.domain().settings().equals(settings) ? record
                : record.withDomain(record.domain().withSettings(settings, now))));
    }

    // ———————————————————————— 规则 ————————————————————————

    /// 设置一项权限，见 [#setRules]。
    public CompletableFuture<Result<Domain, List<Failure>>> setRule(Actor actor, DomainId id, RuleSubject subject,
                                                                    FlagKey flag, TriState value) {
        return setRules(actor, id, subject, List.of(flag), value);
    }

    /// 把几项权限一起设为同一个值，只算一次修改。`value` 为"继承"时清除。
    /// 其中的分类展开为它下面的每一项；没有资格修改的管理员专用项不动。
    public CompletableFuture<Result<Domain, List<Failure>>> setRules(Actor actor, DomainId id, RuleSubject subject,
                                                                     List<FlagKey> targets, TriState value) {
        return at(id, actor, new DomainAction.SetRules(id, subject, targets, value), Domain.class, () -> {
            FlagTable flags = writer.snapshot().flags();
            Set<FlagKey> changed = open(flags, actor, targets);
            boolean scoped = targets.size() == 1 && changed.equals(Set.of(targets.getFirst())) && actor.scope().covers(server);
            return changeRules(actor, id, "rule", subject, changed, scoped || actor.bypassChecks(), current -> {
                RuleSet updated = current;
                for (FlagKey leaf : changed) {
                    updated = updated.with(leaf, value);
                }
                return updated;
            });
        });
    }

    public CompletableFuture<Result<Domain, List<Failure>>> setFlight(Actor actor, DomainId id, RuleSubject subject,
                                                                      DomainFlight.@Nullable Policy policy) {
        TriState permission = policy == null ? TriState.INHERIT : TriState.of(policy != DomainFlight.Policy.DENY);
        TriState grant = policy == null ? TriState.INHERIT : TriState.of(policy == DomainFlight.Policy.GRANT);
        return at(id, actor, new DomainAction.SetFlight(id, subject, policy), Domain.class, () ->
                changeRules(actor, id, "rule", subject, Set.of(BuiltinFlags.FLY, BuiltinFlags.GRANT_FLIGHT),
                        actor.scope().covers(server) || actor.bypassChecks(), current -> current
                                .with(BuiltinFlags.FLY, permission).with(BuiltinFlags.GRANT_FLIGHT, grant)));
    }

    /// 展开分类，去掉没有资格修改的管理员专用项。
    static Set<FlagKey> open(FlagTable flags, Actor actor, List<FlagKey> targets) {
        Set<FlagKey> changed = new LinkedHashSet<>();
        for (FlagKey target : targets) {
            List<FlagKey> leaves = flags.leaves(target);
            List<FlagKey> open = leaves.stream().filter(leaf -> {
                int index = flags.id(leaf);
                return index < 0 || !flags.locked(index) && (actor.bypassChecks() || flags.spec(index).visibility() != FlagVisibility.ADMIN);
            }).toList();
            // 全部是管理员专用时照常检查，返回没有权限。
            changed.addAll(open.isEmpty() ? leaves : open);
        }
        return changed;
    }

    /// 能不能把这些项设到 `expected` 这一类规则里。
    static List<Failure> flagFailures(FlagTable flags, boolean admin, Set<FlagKey> touched, FlagKind expected) {
        List<Failure> failures = new ArrayList<>();
        for (FlagKey flag : touched) {
            int flagId = flags.id(flag);
            if (flagId < 0) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.unknown_flag"));
            } else if (flags.kind(flagId) != expected) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.wrong_flag_kind"));
            } else if (flags.locked(flagId)) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.flag_locked"));
            } else if (flags.spec(flagId).visibility() == FlagVisibility.ADMIN && !admin) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.flag_admin_only"));
            }
        }
        // 一次改多项时，同样的原因只说一次。
        return failures.stream().distinct().toList();
    }

    /// 整组替换一个对象的规则，用于套用预设和模板。没有写到的 flag 恢复为"继承"。
    /// 预设不涉及的管理员专用 flag 保持不变。
    public CompletableFuture<Result<Domain, List<Failure>>> applyRules(Actor actor, DomainId id, RuleSubject subject,
                                                                       RuleSet replacement) {
        return at(id, actor, new DomainAction.ApplyRules(id, subject, replacement), Domain.class, () -> {
            FlagTable flags = writer.snapshot().flags();
            Set<FlagKey> touched = new LinkedHashSet<>(flags.expand(replacement).values().keySet());
            touched.removeIf(key -> flags.id(key) >= 0 && (flags.locked(flags.requireId(key))
                    || flags.spec(flags.requireId(key)).visibility() == FlagVisibility.ADMIN));
            return changeRules(actor, id, "preset", subject, touched, false, current -> replace(flags, current, replacement));
        });
    }

    /// 套用 `replacement` 之后的规则。界面用它显示套用前后的差异。
    public static RuleSet replace(FlagTable flags, RuleSet current, RuleSet replacement) {
        RuleSet.Builder result = RuleSet.builder();
        current.values().forEach((flag, value) -> {
            int id = flags.id(flag);
            if (id < 0 || flags.locked(id) || flags.spec(id).visibility() == FlagVisibility.ADMIN) {
                result.set(flag, value);
            }
        });
        flags.expand(replacement).values().forEach((key, value) -> {
            int index = flags.id(key);
            if (index >= 0 && !flags.locked(index) && flags.spec(index).visibility() != FlagVisibility.ADMIN) {
                result.set(key, value);
            }
        });
        return result.build();
    }

    private CompletableFuture<Result<Domain, List<Failure>>> changeRules(Actor actor, DomainId id, String action,
            RuleSubject subject, Set<FlagKey> touched, boolean adminRule, UnaryOperator<RuleSet> change) {
        Management power = switch (subject) {
            case RuleSubject.Environment _ -> Management.RULE_ENVIRONMENT;
            case RuleSubject.Guest _ -> Management.RULE_GUEST;
            case RuleSubject.OfMember _ -> Management.RULE_MEMBER;
        };
        return edit(actor, id, action, power, (snapshot, domain) -> {
            List<Failure> failures = rules.checkEditable(snapshot, id);
            failures.addAll(flagFailures(snapshot.flags(), adminRule, touched,
                    subject instanceof RuleSubject.Environment ? FlagKind.ENVIRONMENT : FlagKind.PRIVILEGE));
            failures.addAll(subjectFailures(snapshot, actor, domain, subject));
            return failures;
        }, (record, now) -> {
            RuleSet current = Objects.requireNonNull(rulesOf(record, subject));
            RuleSet updated = change.apply(current);
            return updated.equals(current) ? record : withRules(record, subject, updated, now);
        });
    }

    /// 一个对象目前的规则；成员不存在时返回 `null`。
    public static @Nullable RuleSet rulesOf(DomainRecord record, RuleSubject subject) {
        return switch (subject) {
            case RuleSubject.Environment _ -> record.domain().envRules();
            case RuleSubject.Guest _ -> record.domain().guestRules();
            case RuleSubject.OfMember(UUID player) -> {
                Member member = record.members().get(player);
                yield member == null ? null : member.overrides();
            }
        };
    }

    private static DomainRecord withRules(DomainRecord record, RuleSubject subject, RuleSet rules, Instant now) {
        Domain domain = record.domain();
        return switch (subject) {
            case RuleSubject.Environment _ -> record.withDomain(domain.withRules(rules, domain.guestRules(), now));
            case RuleSubject.Guest _ -> record.withDomain(domain.withRules(domain.envRules(), rules, now));
            case RuleSubject.OfMember(UUID player) -> touch(record.withMember(
                    Objects.requireNonNull(record.members().get(player)).withOverrides(rules)), now);
        };
    }

    /// 成员是否存在；管理者的规则只有主人能改。
    private static List<Failure> subjectFailures(DomainSnapshot snapshot, Actor actor, Domain domain,
                                                 RuleSubject subject) {
        DomainRecord record = Objects.requireNonNull(snapshot.record(domain.id()));
        return switch (subject) {
            case RuleSubject.OfMember(UUID player) -> {
                Member member = record.members().get(player);
                yield member == null ? List.of(new Failure.InvalidRequest("yiyundomain.failure.not_member"))
                        : ManagementAccess.protectedMember(snapshot.roles(domain.owner()), domain, member) || player.equals(actor.player()) ? authorize(snapshot, actor, domain, Role.OWNER) : List.of();
            }
            case RuleSubject.Environment _, RuleSubject.Guest _ -> List.of();
        };
    }

    // ———————————————————————— 成员 ————————————————————————

    /// 添加成员，或修改已有成员的到期时间。
    public CompletableFuture<Result<Domain, List<Failure>>> addMember(Actor actor, DomainId id, UUID player,
                                                                      @Nullable Instant expiresAt,
                                                                      LimitProfile limits) {
        return addMember(actor, id, player, expiresAt, null, limits);
    }

    /// 添加成员，同时选好身份。修改已有成员时不改变他的身份。
    ///
    /// @param role 主人的哪个身份；为空时用新成员的身份（见 [#newcomer]），[RoleId#VISITOR] 表示没有身份
    public CompletableFuture<Result<Domain, List<Failure>>> addMember(Actor actor, DomainId id, UUID player,
                                                                      @Nullable Instant expiresAt, @Nullable RoleId role,
                                                                      LimitProfile limits) {
        return at(id, actor, new DomainAction.AddMember(id, player, expiresAt, role, limits), Domain.class, () -> edit(actor, id, "member.add", Management.MEMBER_ADD, (snapshot, domain) -> {
            List<Failure> failures = new ArrayList<>(rules.checkMember(snapshot, id, player,
                    actor.skips("limit") ? LimitProfile.UNLIMITED : limits));
            if (domain.owner().equals(player)) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.owner_as_member"));
            }
            failures.addAll(roleFailures(snapshot, domain, role));
            Member existing = Objects.requireNonNull(snapshot.record(id)).members().get(player);
            if (existing == null) { failures.addAll(delegate(snapshot, actor, domain, player, role)); }
            if (existing != null || expiresAt != null) { failures.addAll(authorize(snapshot, actor, domain, Management.MEMBER_TEMPORARY)); }
            if (existing != null) {
                if (player.equals(actor.player())) { failures.add(new Failure.NoPermission(id, true)); }
                if (Objects.equals(existing.expiresAt(), expiresAt)) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.already_member"));
                } else if (ManagementAccess.protectedMember(snapshot.roles(domain.owner()), domain, existing)) {
                    failures.addAll(authorize(snapshot, actor, domain, Role.OWNER));
                }
            }
            return failures;
        }, (record, now) -> {
            Member existing = record.members().get(player);
            Member member = existing == null
                    ? new Member(id, player, granted(writer.snapshot(), record.domain(), role), false, RuleSet.EMPTY, now, expiresAt)
                    : new Member(id, player, existing.role(), existing.manager(), existing.overrides(),
                            existing.joinedAt(), expiresAt);
            return touch(record.withMember(member), now);
        }));
    }

    public CompletableFuture<Result<Domain, List<Failure>>> temporaryAccess(Actor actor, DomainId id, UUID player,
            FlagKey flag, int minutes, LimitProfile limits) {
        return edit(actor, id, "member.temporary", Management.MEMBER_TEMPORARY, (snapshot, domain) -> {
            if (!snapshot.isLocal(domain) || minutes < 1 || minutes > 43_200) {
                return List.of(new Failure.InvalidRequest("yiyundomain.failure.temporary_local"));
            }
            if (domain.owner().equals(player)) { return List.of(new Failure.InvalidRequest("yiyundomain.failure.owner_as_member")); }
            if (snapshot.member(id, player) != null || Role.of(snapshot, domain, player) != Role.GUEST) {
                return List.of(new Failure.InvalidRequest("yiyundomain.failure.already_member"));
            }
            var flags = snapshot.flags();
            var failures = flagFailures(flags, actor.bypassChecks(), Set.of(flag), FlagKind.PRIVILEGE);
            if (!failures.isEmpty()) { return failures; }
            int index = flags.requireId(flag);
            if (flags.isCategory(index) || flags.isDisabled(index) || flags.forced(index) != null) {
                return List.of(new Failure.InvalidRequest("yiyundomain.failure.flag_locked"));
            }
            return rules.checkMember(snapshot, id, player, limits);
        }, (record, now) -> touch(record.withMember(new Member(id, player, null, false,
                RuleSet.EMPTY.with(flag, TriState.ALLOW), now, now.plusSeconds(60L * minutes))), now));
    }

    /// 移除成员。成员可以自己退出，不需要管理权限；租户的朋友也可以自己退出，租户自己要用退租。
    public CompletableFuture<Result<Domain, List<Failure>>> removeMember(Actor actor, DomainId id, UUID player) {
        boolean self = player.equals(actor.player());
        return at(id, actor, new DomainAction.RemoveMember(id, player), Domain.class, () -> edit(actor, id, "member.remove", (snapshot, domain) -> self ? List.of() : authorize(snapshot, actor, domain, Management.MEMBER_REMOVE),
                (snapshot, domain) -> {
                    DomainRecord record = Objects.requireNonNull(snapshot.record(id));
                    if (self && !record.members().containsKey(player) && record.resident(player) != null) {
                        return player.equals(Objects.requireNonNull(record.rental()).tenant())
                                ? List.of(new Failure.InvalidRequest("yiyundomain.failure.tenant_leaves")) : List.of();
                    }
                    return memberFailures(snapshot, actor, domain, player, self);
                },
                (record, now) -> {
                    Rental rental = record.rental();
                    Lease lease = rental == null ? null : rental.lease();
                    DomainRecord updated = self && lease != null && lease.guests().contains(player)
                            ? record.withRental(rental.with(lease.withoutGuest(player))) : record;
                    return touch(updated.withoutMember(player), now);
                }));
    }

    /// 新成员的身份：主人自己选的，没有选过时按服务器的设置；那个身份已经删除时没有身份。
    public @Nullable MemberRole newcomer(DomainSnapshot snapshot, UUID owner) {
        RoleBook book = snapshot.roles(owner);
        return book.find(book.newcomer() == null ? policies.mail().newcomer() : book.newcomer());
    }

    /// 要保存的身份：没有指定时用新成员的身份，访客存为空。
    @Nullable RoleId granted(DomainSnapshot snapshot, Domain domain, @Nullable RoleId role) {
        if (role != null) {
            return role.equals(RoleId.VISITOR) ? null : role;
        }
        MemberRole found = newcomer(snapshot, domain.owner());
        return found == null ? null : found.id();
    }

    /// 主人有没有这个身份。
    static List<Failure> roleFailures(DomainSnapshot snapshot, Domain domain, @Nullable RoleId role) {
        return role == null || role.equals(RoleId.VISITOR) || snapshot.roles(domain.owner()).find(role) != null ? List.of()
                : List.of(new Failure.InvalidRequest("yiyundomain.failure.no_role"));
    }

    /// 变更游戏行为身份，保留独立的管理标记与个人覆盖。
    ///
    /// @param role 主人的哪个身份；[RoleId#VISITOR] 表示没有身份
    public CompletableFuture<Result<Domain, List<Failure>>> setMemberRole(Actor actor, DomainId id, UUID player, RoleId role) {
        return at(id, actor, new DomainAction.SetMemberRole(id, player, role), Domain.class, () -> edit(actor, id, "member.role", Management.MEMBER_ROLE, (snapshot, domain) -> {
            List<Failure> failures = memberFailures(snapshot, actor, domain, player, false);
            failures.addAll(roleFailures(snapshot, domain, role));
            if (failures.isEmpty()) { failures.addAll(delegate(snapshot, actor, domain, player, role)); }
            return failures;
        }, (record, now) -> {
            Member current = Objects.requireNonNull(record.members().get(player));
            Member changed = current.withRole(granted(writer.snapshot(), record.domain(), role));
            return changed.equals(current) ? record : touch(record.withMember(changed), now);
        }));
    }

    /// 任命或撤销管理者。只有主人可以。
    public CompletableFuture<Result<Domain, List<Failure>>> setMemberManager(Actor actor, DomainId id, UUID player,
                                                                             boolean manager) {
        return at(id, actor, new DomainAction.SetMemberManager(id, player, manager), Domain.class, () -> edit(actor, id, "member.manager", Role.OWNER,
                (snapshot, domain) -> memberFailures(snapshot, actor, domain, player, false),
                (record, now) -> touch(record.withMember(
                        Objects.requireNonNull(record.members().get(player)).withManager(manager)), now)));
    }

    /// 移除所有到期的临时成员。没有到期的成员时不提交任何修改。
    public CompletableFuture<Result<Integer, List<Failure>>> expireMembers() {
        return writer.submit((snapshot, now) -> {
            ChangeSet.Builder changes = ChangeSet.builder();
            DomainId first = null;
            int count = 0;
            for (DomainRecord record : snapshot.localRecords()) {
                DomainRecord updated = record;
                for (Member member : record.members().values()) {
                    if (member.expiresAt() != null && !member.expiresAt().isAfter(now)) {
                        updated = updated.withoutMember(member.player());
                        count++;
                    }
                }
                if (updated != record) {
                    changes.upsert(touch(updated, now));
                    first = first == null ? record.domain().id() : first;
                }
            }
            int expired = count;
            DomainId subject = first == null ? new DomainId(new UUID(0, 0)) : first;
            return Result.ok(new DomainWriter.Plan<>(changes.build(),
                    new HistoryEntry(subject, Actor.system(), "member.expire", now), _ -> expired));
        });
    }

    // ———————————————————————— 状态（管理员） ————————————————————————

    /// 锁定一块领地：它和同主人的子领地冻结，直到管理员解除。
    public CompletableFuture<Result<Domain, List<Failure>>> freeze(Actor actor, DomainId id) {
        return at(id, actor, new DomainAction.Freeze(id), Domain.class, () -> state(actor, id, "freeze", (snapshot, now) -> {
            DomainRecord record = Objects.requireNonNull(snapshot.record(id));
            return Result.ok(Holds.isLocked(record.domain()) ? ChangeSet.builder().build()
                    : ChangeSet.upsert(record.withDomain(Holds.lock(record.domain(), now))));
        }));
    }

    /// 解除冻结，不管是什么原因：去掉锁定，免除欠缴的维护费，不活跃重新计时。
    /// 随父领地冻结的子领地要在父领地上解除，否则马上又会冻结。
    public CompletableFuture<Result<Domain, List<Failure>>> unfreeze(Actor actor, DomainId id) {
        return at(id, actor, new DomainAction.Unfreeze(id), Domain.class, () -> state(actor, id, "unfreeze", (snapshot, now) -> {
            Domain target = Objects.requireNonNull(snapshot.domain(id));
            if (Holds.isInherited(snapshot, target)) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.frozen_by_parent")));
            }
            ChangeSet.Builder changes = ChangeSet.builder();
            for (Domain domain : snapshot.sameOwnerSubtree(target, d -> d.state().isInWorld())) {
                DomainRecord record = Objects.requireNonNull(snapshot.record(domain.id()));
                if (!Holds.own(record).isEmpty()) {
                    changes.upsert(record.withUpkeep(record.upkeep() == null ? null : record.upkeep().paid())
                            .withDomain(domain.update(now, editor -> editor.attachments(Holds.lifted(domain.attachments(), now)))));
                }
            }
            return Result.ok(changes.build());
        }));
    }

    public static boolean recycled(Domain domain) {
        return domain.state() == DomainState.ARCHIVED && domain.archivedAt() != null
                && domain.attachments().get(Holds.NAMESPACE, "recycle")
                .filter(marker -> marker.equals(domain.owner() + ":" + domain.archivedAt().toEpochMilli())).isPresent();
    }

    public CompletableFuture<Result<Domain, List<Failure>>> recycle(Actor actor, DomainId id, long expectedVersion,
            boolean restore, LimitProfile limits, WorldBounds height) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) { return Result.err(List.of(new Failure.NotFound(id))); }
            Domain domain = record.domain();
            if (!domain.owner().equals(actor.player()) || !snapshot.isLocal(domain)) {
                return Result.err(List.of(new Failure.NoPermission(id, true)));
            }
            if (expectedVersion != domain.version()) {
                return Result.err(List.of(new Failure.Stale(id, expectedVersion, domain.version())));
            }
            if (!domain.isTopLevel() || !snapshot.children(id).isEmpty() || domain.detachedFrom() != null
                    || !domain.freezeReasons().isEmpty() || Holds.isLocked(domain) || Holds.inactiveSince(domain) != null
                    || record.rental() != null || record.sale() != null || Delivery.blocked(domain)
                    || record.upkeep() != null && record.upkeep().inArrears()) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.recycle")));
            }
            if (!restore) {
                if (domain.state() != DomainState.ACTIVE || snapshot.ownedBy(domain.owner()).stream().filter(DomainService::recycled).count() >= 10) {
                    return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.recycle")));
                }
                var marker = domain.attachments().put(Holds.NAMESPACE, "recycle", domain.owner() + ":" + now.toEpochMilli());
                var archived = domain.update(now, edit -> edit.state(DomainState.ARCHIVED, Set.of(), now).attachments(marker));
                return plan(ChangeSet.upsert(record.withDomain(archived)), actor, id, "recycle", now);
            }
            if (!recycled(domain)) { return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.recycle"))); }
            var without = snapshot.apply(ChangeSet.builder().remove(id).build());
            var assessment = assessCreate(without, Actor.player(domain.owner(), actor.name()), domain.name(), domain.owner(),
                    domain.world(), domain.shape(), limits, height, false);
            if (!assessment.failures().isEmpty()) { return Result.err(assessment.failures()); }
            if (assessment.parent() != null || !assessment.shape().equals(domain.shape())) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.recycle")));
            }
            var restored = domain.update(now, edit -> edit.state(DomainState.ACTIVE, Set.of(), null)
                    .attachments(domain.attachments().remove(Holds.NAMESPACE, "recycle")));
            return plan(ChangeSet.upsert(record.withDomain(restored)), actor, id, "recycle.restore", now)
                    .map(change -> change.guardQuota(domain.owner(), limits));
        });
    }

    public CompletableFuture<Result<Domain, List<Failure>>> archive(Actor actor, DomainId id) {
        return at(id, actor, new DomainAction.Archive(id), Domain.class, () -> writer.submit((snapshot, now) -> {
            List<Failure> failures = requireAdmin(actor, id);
            Domain domain = snapshot.domain(id);
            if (domain == null) {
                failures.add(new Failure.NotFound(id));
            } else if (!domain.state().isInWorld()) {
                failures.add(new Failure.InvalidState(id, domain.state()));
            }
            return failures.isEmpty() ? planArchive(snapshot, actor, id, "archive", null, now) : Result.err(failures);
        }));
    }

    /// 系统归档（长期欠费或主人长期不上线）。执行时再确认一次条件，排队期间可能已经补缴或上线。
    CompletableFuture<Result<Domain, List<Failure>>> retire(DomainId id, String action, String notice,
                                                            Predicate<DomainRecord> stillDue) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            return record == null || !record.domain().state().isInWorld() || !stillDue.test(record)
                    ? Result.err(List.of(new Failure.NotFound(id)))
                    : planArchive(snapshot, Actor.system(), id, action, notice, now);
        });
    }

    private Result<DomainWriter.Plan<Domain>, List<Failure>> planArchive(DomainSnapshot snapshot, Actor actor,
                                                                         DomainId id, String action,
                                                                         @Nullable String notice, Instant now) {
        ArchivePlan archive = LifecyclePlanner.archive(snapshot, id, now);
        SideEffects.Builder effects = SideEffects.builder();
        List<Payment> payments = new ArrayList<>();
        for (DomainId leased : archive.endedLeases()) {
            endLease(Objects.requireNonNull(snapshot.record(leased)), now, effects, payments);
        }
        Domain domain = Objects.requireNonNull(snapshot.domain(id));
        if (notice != null) {
            People.managers(snapshot, domain).forEach(player ->
                    effects.send(InboxEntry.of(player, Notice.of(notice).domain(domain), now)));
        }
        return plan(archive.changes(snapshot), actor, id, action, now)
                .map(plan -> plan.with(effects.build()).with(payments));
    }

    /// 发送提醒。同样内容的提醒还在收件箱里时不重复发送。
    CompletableFuture<?> remind(Set<UUID> players, Notice notice, DomainId id) {
        List<UUID> targets = players.stream().filter(player -> writer.mailbox().inbox(player).stream()
                .noneMatch(entry -> entry.notice().equals(notice))).toList();
        if (targets.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        return writer.submit((_, now) -> {
            SideEffects.Builder effects = SideEffects.builder();
            targets.forEach(player -> effects.send(InboxEntry.of(player, notice, now)));
            return Result.ok(new DomainWriter.Plan<>(ChangeSet.builder().build(),
                    new HistoryEntry(id, Actor.system(), "remind", now), _ -> true).with(effects.build()));
        });
    }

    /// 恢复归档的领地。只有管理员可以；位置已经被占用时失败并列出冲突。
    public CompletableFuture<Result<Domain, List<Failure>>> restore(Actor actor, DomainId id, WorldBounds height) {
        return at(id, actor, new DomainAction.Restore(id, height), Domain.class, () -> writer.submit((snapshot, now) -> {
            List<Failure> denied = requireAdmin(actor, id);
            if (!denied.isEmpty()) {
                return Result.err(denied);
            }
            if (snapshot.domain(id) == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Result<RestorePlan, List<Failure>> plan = LifecyclePlanner.restore(snapshot, id, now, rules,
                    LimitProfile.UNLIMITED, height);
            if (!plan.isOk()) {
                return Result.err(plan.error());
            }
            return plan(plan.value().changes(snapshot), actor, id, "restore", now);
        }));
    }

    /// 把内容恢复成以前的样子。只有管理员可以；名称或位置已经被别人占用时失败。不涉及退款和补款。
    ///
    /// @param expectedVersion 计算 `revision` 时领地的版本；之后又被修改过时不恢复
    public CompletableFuture<Result<Domain, List<Failure>>> rewind(Actor actor, DomainId id, long expectedVersion,
                                                                   Revision revision, WorldBounds height) {
        return at(id, actor, new DomainAction.Rewind(id, expectedVersion, revision, height), Domain.class, () -> writer.submit((snapshot, now) -> {
            List<Failure> failures = requireAdmin(actor, id);
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            Domain domain = record.domain();
            if (!domain.state().isInWorld()) {
                failures.add(new Failure.InvalidState(id, domain.state()));
            }
            if (domain.version() != expectedVersion) {
                failures.add(new Failure.Stale(id, expectedVersion, domain.version()));
            }
            if (!revision.name().equals(domain.name())) {
                failures.addAll(rules.checkRename(snapshot, id, revision.name()));
            }
            if (Delivery.blocked(domain)) { failures.add(Delivery.BLOCKED); }
            if (!revision.shape().equals(domain.shape())) {
                if (record.sale() != null || record.rental() != null) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.region_listed"));
                }
                failures.addAll(relax(actor, rules.checkResize(snapshot, id, revision.shape(), LimitProfile.UNLIMITED, height)));
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            // 正在出租的子领地必须一直是独立的。
            DomainSettings settings = record.rental() == null ? revision.settings() : domain.settings();
            DomainShape restoredShape = new DomainShape(revision.shape().regions(), Math.max(domain.shape().nextId(), revision.shape().nextId()),
                    revision.shape().flat());
            Domain updated = domain.update(now, editor -> editor.name(revision.name()).displayName(revision.displayName())
                    .shape(restoredShape).appearance(revision.appearance()).teleport(revision.teleport())
                    .settings(settings).envRules(revision.envRules()).guestRules(revision.guestRules()));
            DomainRecord restored = record.withoutMembers().withDomain(updated);
            for (Member member : revision.members().values()) {
                boolean expired = member.expiresAt() != null && !member.expiresAt().isAfter(now);
                restored = expired || member.player().equals(domain.owner()) ? restored : restored.withMember(member);
            }
            return plan(ChangeSet.upsert(restored), actor, id, "rewind", now);
        }));
    }

    private CompletableFuture<Result<Domain, List<Failure>>> state(Actor actor, DomainId id, String action,
            BiFunction<DomainSnapshot, Instant, Result<ChangeSet, List<Failure>>> change) {
        return writer.submit((snapshot, now) -> {
            List<Failure> failures = requireAdmin(actor, id);
            Domain domain = snapshot.domain(id);
            if (domain == null) {
                failures.add(new Failure.NotFound(id));
            } else if (!domain.state().isInWorld()) {
                failures.add(new Failure.InvalidState(id, domain.state()));
            }
            return failures.isEmpty()
                    ? change.apply(snapshot, now).flatMap(changes -> plan(changes, actor, id, action, now))
                    : Result.err(failures);
        });
    }

    // ———————————————————————— 公共部分 ————————————————————————

    /// 修改单块领地的通用流程：存在 → 权限 → 校验 → 生成新记录。
    private CompletableFuture<Result<Domain, List<Failure>>> edit(Actor actor, DomainId id, String action,
            Role required, BiFunction<DomainSnapshot, Domain, List<Failure>> check,
            BiFunction<DomainRecord, Instant, DomainRecord> change) {
        return edit(actor, id, action, (snapshot, domain) -> authorize(snapshot, actor, domain, required), check, change);
    }

    private CompletableFuture<Result<Domain, List<Failure>>> edit(Actor actor, DomainId id, String action,
            Management required, BiFunction<DomainSnapshot, Domain, List<Failure>> check,
            BiFunction<DomainRecord, Instant, DomainRecord> change) {
        return edit(actor, id, action, (snapshot, domain) -> authorize(snapshot, actor, domain, required), check, change);
    }

    private CompletableFuture<Result<Domain, List<Failure>>> edit(Actor actor, DomainId id, String action,
            BiFunction<DomainSnapshot, Domain, List<Failure>> permission, BiFunction<DomainSnapshot, Domain, List<Failure>> check,
            BiFunction<DomainRecord, Instant, DomainRecord> change) {
        return writer.submit((snapshot, now) -> {
            DomainRecord record = snapshot.record(id);
            if (record == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            // 没有权限时只报告这一条，不透露领地的其他情况。
            List<Failure> denied = permission.apply(snapshot, record.domain());
            if (!denied.isEmpty()) {
                return Result.err(denied);
            }
            List<Failure> failures = relax(actor, check.apply(snapshot, record.domain()));
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            DomainRecord updated = change.apply(record, now);
            ChangeSet changes = updated == record ? ChangeSet.builder().build() : ChangeSet.upsert(updated);
            return plan(changes, actor, id, action, now);
        });
    }

    static Result<DomainWriter.Plan<Domain>, List<Failure>> plan(ChangeSet changes, Actor actor, DomainId id,
                                                                         String action, Instant now) {
        return Result.ok(new DomainWriter.Plan<>(changes, new HistoryEntry(id, actor, action, now),
                after -> Objects.requireNonNull(after.domain(id))));
    }

    static List<Failure> authorize(DomainSnapshot snapshot, Actor actor, Domain domain, Management required) {
        return actor.manages(domain) || actor.player() != null && ManagementAccess.allows(snapshot, domain, actor.player(), required)
                ? List.of() : List.of(new Failure.NoPermission(domain.id(), false));
    }

    List<Failure> delegate(DomainSnapshot snapshot, Actor actor, Domain domain, UUID target, @Nullable RoleId role) {
        if (actor.bypassChecks() || domain.owner().equals(actor.player())) { return List.of(); }
        if (target.equals(actor.player()) || !ManagementAccess.delegable(snapshot.roles(domain.owner()), granted(snapshot, domain, role))) {
            return List.of(new Failure.NoPermission(domain.id(), true));
        }
        return List.of();
    }

    static List<Failure> authorize(DomainSnapshot snapshot, Actor actor, Domain domain, Role required) {
        if (actor.bypassChecks() || required == Role.GUEST) {
            return List.of();
        }
        if (actor.player() != null && Role.of(snapshot, domain, actor.player()).atLeast(required)) {
            return List.of();
        }
        return List.of(new Failure.NoPermission(domain.id(), required == Role.OWNER));
    }

    static List<Failure> requireAdmin(Actor actor, DomainId id) {
        List<Failure> failures = new ArrayList<>();
        if (!actor.bypassChecks()) {
            failures.add(new Failure.NoPermission(id, true));
        }
        return failures;
    }

    /// 管理员操作不受冻结、租约和保护区限制；归档的领地仍然不能修改。
    private static List<Failure> relax(Actor actor, List<Failure> failures) {
        if (!actor.bypassChecks()) {
            return actor.skips("protected-area") ? failures.stream().filter(failure -> !(failure instanceof Failure.ProtectedArea)).toList() : failures;
        }
        return failures.stream().filter(failure -> !switch (failure) {
            case Failure.InvalidState(_, DomainState state) -> state == DomainState.FROZEN;
            case Failure.Leased _, Failure.ProtectedArea _ -> true;
            default -> false;
        }).toList();
    }

    private List<Failure> memberFailures(DomainSnapshot snapshot, Actor actor, Domain domain, UUID player,
                                         boolean self) {
        // 自己退出不受冻结限制：退出不会给领地增加任何东西。
        List<Failure> failures = self ? new ArrayList<>() : rules.checkEditable(snapshot, domain.id());
        Member member = Objects.requireNonNull(snapshot.record(domain.id())).members().get(player);
        if (member == null) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.not_member"));
        } else if (!self && ManagementAccess.protectedMember(snapshot.roles(domain.owner()), domain, member)) {
            failures.addAll(authorize(snapshot, actor, domain, Role.OWNER));
        }
        return failures;
    }

    /// 成员的修改也算领地的一次修改，版本号加 1。
    static DomainRecord touch(DomainRecord record, Instant now) {
        return record.withDomain(record.domain().update(now, _ -> { }));
    }
}
