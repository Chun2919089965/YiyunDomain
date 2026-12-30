/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainGroups;
import cn.chlchun.yiyundomain.api.DomainHistory;
import cn.chlchun.yiyundomain.api.DomainEconomy;
import cn.chlchun.yiyundomain.api.DomainLimits;

import cn.chlchun.yiyundomain.api.DomainAttachments;
import cn.chlchun.yiyundomain.api.DomainEditSessions;
import cn.chlchun.yiyundomain.api.DomainEditor;
import cn.chlchun.yiyundomain.api.DomainExtensions;
import cn.chlchun.yiyundomain.api.DomainInbox;
import cn.chlchun.yiyundomain.api.DomainMemberships;
import cn.chlchun.yiyundomain.api.DomainNetwork;
import cn.chlchun.yiyundomain.api.DomainPlanner;
import cn.chlchun.yiyundomain.api.DomainProtection;
import cn.chlchun.yiyundomain.api.DomainQuery;
import cn.chlchun.yiyundomain.api.DomainStorage;
import cn.chlchun.yiyundomain.api.DomainUi;
import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.edit.EditLimit;
import cn.chlchun.yiyundomain.core.edit.FaceLimits;
import cn.chlchun.yiyundomain.core.edit.FaceStop;
import cn.chlchun.yiyundomain.api.DomainDiagnostics;
import cn.chlchun.yiyundomain.api.DomainPlayers;
import cn.chlchun.yiyundomain.api.paper.AddonContext;
import cn.chlchun.yiyundomain.api.paper.PaperApi;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.snapshot.SnapshotQueries;
import cn.chlchun.yiyundomain.core.rules.DomainConstraint;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.editor.Editor;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.sql.DataSource;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.Plugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.jspecify.annotations.Nullable;

/// 附属注册的约束、页面、按钮和命令，以及 [YiyunDomainApi] 的实现。
///
/// 附属的回调出错时记录日志并跳过，不影响本体。
public final class Extensions implements PaperApi, Listener, DomainAttachments, DomainPlanner, DomainInbox, DomainExtensions,
        DomainUi, DomainEditSessions, DomainNetwork, DomainStorage, DomainHistory {

    private record Injected(String page, DomainUi.Button button, Predicate<DomainUi.Context> visible) {
    }

    private final YiyunDomainPlatform platform;
    private final Modifications modifications;
    private final SnapshotQueries queries;
    private final People people;
    private final Commerce commerce;
    private final PlayerActions players;
    private final Map<Plugin, AddonScope> addons = new ConcurrentHashMap<>();
    private final Map<String, Function<Request, CompletionStage<String>>> channels = new ConcurrentHashMap<>();
    private final Map<String, Function<UUID, String>> placeholders = new ConcurrentHashMap<>();
    private final List<BiFunction<UUID, UUID, AddonContext.Quota>> quotas = new CopyOnWriteArrayList<>();
    private volatile boolean active;
    private final WorldVisuals visuals;
    private final DomainEvents events;
    private final List<DomainExtensions.ShapeConstraint> shapes = new CopyOnWriteArrayList<>();
    private final List<DomainExtensions.Constraint> constraints = new CopyOnWriteArrayList<>();
    private final List<Injected> buttons = new CopyOnWriteArrayList<>();
    private final Map<String, DomainUi.PageContent> pages = new ConcurrentHashMap<>();
    private final Map<String, DomainExtensions.SubCommand> commands = new ConcurrentSkipListMap<>();

    public Extensions(YiyunDomainPlatform platform) {
        this.platform = platform;
        this.modifications = new Modifications(platform);
        this.queries = new SnapshotQueries(platform::snapshot, platform.schedulers()::executeIo,
                () -> platform.settings().advanced().protection().pvpMode());
        this.people = new People(platform);
        this.commerce = new Commerce(platform);
        this.players = new PlayerActions(platform);
        this.events = new DomainEvents(platform.settings().server().value());
        this.visuals = new WorldVisuals(platform);
    }

    public void start() {
        platform.writer().addGate(events);
        platform.writer().addListener((DomainWriter.CommitListener) events);
        platform.writer().addListener((DomainWriter.ReplicationListener) events);
        Bukkit.getPluginManager().registerEvents(visuals, platform.plugin());
        Bukkit.getPluginManager().registerEvents(this, platform.plugin());
        active = true;
        Bukkit.getServicesManager().register(YiyunDomainApi.class, this, platform.plugin(), ServicePriority.Normal);
    }

    public void stop() {
        active = false;
        Bukkit.getServicesManager().unregister(YiyunDomainApi.class, this);
        List.copyOf(addons.values()).forEach(AddonScope::close);
        commands.clear();
        pages.clear();
        buttons.clear();
        channels.clear();
        constraints.clear();
        shapes.clear();
        events.stop();
        placeholders.clear();
        quotas.clear();
        visuals.stop();
    }

    @Override
    public AddonContext attach(Plugin plugin) {
        if (!active || !plugin.isEnabled() || Bukkit.getPluginManager().getPlugin(plugin.getName()) != plugin) {
            throw new IllegalStateException("只能在附属启用期间注册");
        }
        AddonScope scope = addons.computeIfAbsent(plugin, owner -> new AddonScope(platform, owner));
        if (!active || !plugin.isEnabled()) { scope.close(); }
        scope.requireActive();
        return scope;
    }

    @EventHandler
    public void disabled(PluginDisableEvent event) {
        AddonScope scope = addons.get(event.getPlugin());
        if (scope != null) { scope.close(); }
    }

    void detach(Plugin owner, AddonScope scope) { addons.remove(owner, scope); }

    Registration placeholder(String key, Function<UUID, String> provider) {
        if (placeholders.putIfAbsent(key, provider) != null) { throw new IllegalArgumentException("占位符已注册: " + key); }
        return () -> placeholders.remove(key, provider);
    }

    public @Nullable Component placeholder(UUID player, String key) {
        var provider = placeholders.get(key);
        return provider == null ? null : guard("占位符", () -> Component.text(provider.apply(player)), Component.empty());
    }

    Registration extraQuota(BiFunction<UUID, UUID, AddonContext.Quota> provider) {
        quotas.add(provider);
        return () -> quotas.remove(provider);
    }

    public LimitProfile applyQuota(UUID player, UUID world, LimitProfile limits) {
        if (quotas.isEmpty()) { return limits; }
        for (var provider : quotas) {
            var value = guard("额度", () -> provider.apply(player, world), null);
            if (value != null) {
                limits = limits.plus(new cn.chlchun.yiyundomain.core.model.Quota(player, value.domains(), value.area()));
            }
        }
        return limits;
    }

    @Override
    public DomainPlayers players() { return players; }

    @Override
    public cn.chlchun.yiyundomain.api.map.DomainMaps maps() { return platform.maps(); }

    private final DomainProtection protection = new DomainProtection() {
        @Override public java.util.Optional<Snapshot> snapshot(DomainId domain) { return queries.protection(domain); }

        @Override public Status status() {
            var settings = platform.settings().advanced().protection();
            return new Status(settings.observeOnly(), settings.disabledModules());
        }
    };

    @Override public DomainProtection protection() { return protection; }

    @Override
    public DomainDiagnostics diagnostics() {
        var snapshot = platform.snapshot();
        var borders = platform.borders().stats().snapshot();
        return new DomainDiagnostics(platform.plugin().getPluginMeta().getVersion(), snapshot.size(), snapshot.flags().size(),
                platform.writer().queueLength(), platform.writer().lastCommit(), borders.packets(), borders.particles(),
                borders.dropped(), borders.p99Micros(), addons.values().stream().map(AddonScope::name).collect(java.util.stream.Collectors.toSet()),
                isEnabled(), platform.settings().advanced().addons().shareDatabase());
    }

    @Override
    public DomainEvents events() { return events; }

    @Override
    public DomainHistory history() {
        return this;
    }

    @Override
    public CompletionStage<List<DomainHistory.Entry>> recent(DomainId domain, int limit) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("历史查询条数应为 1 到 100");
        }
        return platform.schedulers().query(() -> platform.history().lines(domain, limit).stream()
                .map(line -> new DomainHistory.Entry(line.id(), line.at(), line.actor(), line.action(), line.origin().value(),
                        line.mode().name(), line.topics().stream().map(Enum::name).collect(java.util.stream.Collectors.toSet()),
                        line.reversible())).toList());
    }

    @Override
    public CompletionStage<List<DomainHistory.Audit>> query(DomainHistory.Query query) {
        return platform.schedulers().query(() -> platform.history().query(query));
    }

    private <T> T guard(String what, Supplier<T> callback, T fallback) {
        try {
            return callback.get();
        } catch (RuntimeException | LinkageError e) {
            platform.plugin().getSLF4JLogger().error("附属插件的{}出错", what, e);
            return fallback;
        }
    }

    // ———————————————————————— 供本体使用 ————————————————————————

    /// 交给校验规则的约束。列表是活的，注册后立即生效。
    public List<DomainConstraint> constraints() {
        return List.of((before, proposed) -> violated(before, proposed)
                .map(reason -> new Failure.ConstraintViolated("addon", reason)), new DomainConstraint() {
            @Override
            public Optional<Failure> check(@Nullable Domain before, Cuboid proposed) {
                return shapes.isEmpty() ? Optional.empty() : shape(before, DomainShape.of(proposed));
            }

            @Override
            public Optional<Failure> shape(@Nullable Domain before, DomainShape proposed) {
                for (var constraint : shapes) {
                    var reason = guard("区域约束", () -> constraint.check(before, proposed), Optional.of("yiyundomain.failure.busy"));
                    if (reason.isPresent()) { return Optional.of(new Failure.ConstraintViolated("addon", reason.get())); }
                }
                return Optional.empty();
            }
        });
    }

    private Optional<String> violated(@Nullable Domain before, Cuboid proposed) {
        for (DomainExtensions.Constraint constraint : constraints) {
            Optional<String> reason = guard("约束", () -> constraint.check(before, proposed), Optional.empty());
            if (reason.isPresent()) {
                return reason;
            }
        }
        return Optional.empty();
    }

    /// 编辑时用来让面停住的约束。
    public List<EditLimit> limits(@Nullable Domain domain) {
        return constraints.isEmpty() ? List.of() : List.of(proposed -> violated(domain, proposed)
                .map(reason -> (FaceStop) new FaceStop.Constraint("addon", reason)).orElse(null));
    }

    /// 把附属的按钮加进页面。
    public void extend(String page, @Nullable DomainId domain, Player player, Screen.Builder screen) {
        for (Injected injected : buttons) {
            if (injected.page().equals(page) && guard("按钮", () -> injected.visible().test(new Preview(player.getUniqueId(), domain)), false)) {
                add(screen, injected.button(), domain, () -> buttons.stream().anyMatch(current -> current == injected)
                        && injected.visible().test(new Preview(player.getUniqueId(), domain)));
            }
        }
    }

    boolean registered(String id, DomainUi.PageContent content) { return pages.get(id) == content; }

    void add(Screen.Builder screen, DomainUi.Button button, @Nullable DomainId domain, java.util.function.BooleanSupplier active) {
        Screen.Builder.Item item = screen.button(button.namespace() + "_" + button.id(), Icon.of(button.icon()))
                .label(Component.translatable(button.label())).argument("is_extension", true);
        button.lines().forEach(line -> item.about(Component.translatable(line)));
        item.on((view, _) -> guard("按钮", () -> {
            if (!active.getAsBoolean()) { return false; }
            button.action().accept(new ViewContext(this, view, domain));
            return true;
        }, false));
    }

    public Collection<DomainExtensions.SubCommand> commands() {
        return commands.values();
    }

    public DomainExtensions.@Nullable SubCommand command(String name) {
        return commands.get(name);
    }

    cn.chlchun.yiyundomain.paper.ui.@Nullable Page page(String id, @Nullable DomainId domain) {
        DomainUi.PageContent content = pages.get(id);
        if (content != null) {
            return new AddonPage(this, id, content, domain);
        }
        Pages.Entry entry = Pages.find(id);
        DomainId any = domain == null ? new DomainId(new UUID(0, 0)) : domain;
        // 查看成员、身份和申请的页面还需要别的参数，不能这样打开。
        return entry == null || entry.needsDomain() && domain == null || entry.needsMore() ? null
                : entry.factory().apply(new Pages.Subject(any, new UUID(0, 0), RoleId.VISITOR, new UUID(0, 0)));
    }

    /// 只用来判断按钮要不要显示，此时还没有页面可以导航。
    private record Preview(UUID player, @Nullable DomainId domain) implements DomainUi.Context {
        @Override
        public void open(String page, @Nullable DomainId target) {
        }

        @Override
        public void back() {
        }

        @Override
        public void refresh() {
        }

        @Override
        public void close() {
        }

        @Override
        public void message(String text, boolean error) {
        }
    }

    // ———————————————————————— YiyunDomainApi ————————————————————————

    @Override
    public DomainQuery domains() {
        return queries;
    }

    @Override
    public cn.chlchun.yiyundomain.api.paper.PaperFlight flight() { return platform.flight(); }

    @Override
    public DomainAttachments attachments() {
        return this;
    }

    @Override
    public DomainPlanner planner() {
        return this;
    }

    @Override
    public DomainUi ui() {
        return this;
    }

    @Override
    public DomainInbox inbox() {
        return this;
    }

    @Override
    public DomainExtensions extensions() {
        return this;
    }

    @Override
    public DomainGroups groups() { return new Groups(platform); }

    @Override
    public cn.chlchun.yiyundomain.api.DomainTeams teams() { return new Teams(platform); }

    @Override
    public DomainEditor editor() {
        return modifications;
    }

    @Override
    public DomainMemberships memberships() {
        return people;
    }

    @Override
    public cn.chlchun.yiyundomain.api.DomainRoles roles() { return people; }

    @Override
    public DomainLimits limits() { return commerce; }

    @Override
    public DomainEconomy.Pricing pricing() { return commerce; }

    @Override
    public DomainEconomy.Market market() { return commerce; }

    @Override
    public DomainEconomy.Rentals rentals() { return commerce; }

    @Override
    public DomainEconomy.Maintenance upkeep() { return commerce; }

    @Override
    public DomainEditSessions editSessions() {
        return this;
    }

    @Override
    public WorldVisuals visuals() {
        return visuals;
    }

    @Override
    public DomainNetwork network() {
        return this;
    }

    @Override
    public DomainStorage storage() {
        return this;
    }

    @Override
    public Optional<DataSource> dataSource() {
        return platform.settings().advanced().addons().shareDatabase() ? Optional.of(platform.database().shared()) : Optional.empty();
    }

    @Override
    public boolean isEnabled() {
        return platform.network().isEnabled();
    }

    @Override
    public String server() {
        return platform.network().self().value();
    }

    @Override
    public boolean isHome(DomainId domain) {
        return platform.snapshot().find(domain).filter(found -> !platform.network().isRemote(found)).isPresent();
    }

    @Override
    public Optional<String> serverOf(DomainId domain) {
        return platform.snapshot().find(domain).map(found -> found.server().value());
    }

    @Override
    public boolean isOnline(String server) {
        return server().equals(server) || isEnabled() && platform.network().isOnline(new ServerId(server));
    }

    @Override
    public List<Server> servers() {
        if (!isEnabled()) {
            return List.of(new Server(server(), platform.settings().network().displayName(), true, false, true,
                    platform.network().players(), Optional.empty()));
        }
        return platform.network().peers().stream().map(peer -> new Server(peer.id().value(), peer.displayName(),
                peer.online(), peer.connected(), peer.self(), peer.players(), Optional.ofNullable(peer.lastSeen()))).toList();
    }

    @Override
    public Optional<String> worldName(UUID world) { return Optional.ofNullable(platform.network().worldName(world)); }

    @Override
    public Registration respond(String channel, Function<Request, CompletionStage<String>> handler) {
        new cn.chlchun.yiyundomain.network.Message.AddonRequest(channel, 1, "");
        if (channels.putIfAbsent(channel, handler) != null) { throw new IllegalArgumentException("频道已经存在: " + channel); }
        return () -> channels.remove(channel, handler);
    }

    public CompletionStage<String> receive(Request request) {
        return platform.schedulers().query(() -> {
            var handler = channels.get(request.channel());
            if (handler == null) { throw new IllegalStateException("附属频道未注册"); }
            return handler.apply(request);
        }).thenCompose(stage -> stage);
    }

    @Override
    public CompletionStage<String> request(String server, String channel, int version, String payload) {
        var node = platform.network().node();
        if (node == null) { return java.util.concurrent.CompletableFuture.failedStage(new IllegalStateException("群组服未启用")); }
        return node.addon(new ServerId(server), new cn.chlchun.yiyundomain.network.Message.AddonRequest(channel, version, payload));
    }

    @Override
    public void open(UUID player, DomainId domain, Consumer<Optional<Cuboid>> done) {
        Domain found = platform.snapshot().domain(domain);
        edit(player, done, found == null ? null : (online, once) -> platform.editor().request(online, found, once));
    }

    @Override
    public void openDraft(UUID player, Cuboid draft, Consumer<Optional<Cuboid>> done) {
        edit(player, done, (online, once) -> platform.editor().request(online, draft, once));
    }

    @Override
    public void openRegionDraft(UUID player, DomainId domain, int region, Consumer<Optional<Cuboid>> done) {
        edit(player, done, (online, once) -> {
            Domain found = platform.snapshot().domain(domain);
            if (found == null || !found.owner().equals(player)) { once.accept(Optional.empty()); return; }
            var part = found.shape().regions().stream().filter(item -> item.id() == region).findFirst();
            if (part.isEmpty()) { once.accept(Optional.empty()); return; }
            platform.editor().request(online, found, part.get().bounds(), once);
        });
    }

    private void edit(UUID player, Consumer<Optional<Cuboid>> done, @Nullable BiConsumer<Player, Consumer<Optional<Cuboid>>> start) {
        Player online = Bukkit.getPlayer(player);
        Consumer<Optional<Cuboid>> guarded = result -> guard("编辑回调", () -> {
            done.accept(result);
            return true;
        }, false);
        if (online == null || start == null) {
            guarded.accept(Optional.empty());
        } else {
            platform.schedulers().entity(online, () -> start.accept(online, guarded), () -> guarded.accept(Optional.empty()));
        }
    }

    @Override
    public cn.chlchun.yiyundomain.api.DomainPermissions permissions() { return queries; }

    @Override
    public cn.chlchun.yiyundomain.api.DomainFlags flags() { return queries; }

    @Override
    public cn.chlchun.yiyundomain.api.DomainSpatial spatial() { return queries; }

    @Override
    public Optional<String> get(DomainId domain, String namespace, String key) {
        return platform.snapshot().find(domain).flatMap(found -> found.attachments().get(namespace, key));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> put(DomainId domain, String namespace, String key, String value) {
        return attach(domain, namespace, key, Optional.of(value));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> remove(DomainId domain, String namespace, String key) {
        return attach(domain, namespace, key, Optional.empty());
    }

    private CompletionStage<Result<DomainView, List<Failure>>> attach(DomainId domain, String namespace, String key,
                                                                      Optional<String> value) {
        return update(domain, namespace, Map.of(key, value));
    }

    @Override
    public Map<String, String> all(DomainId domain, String namespace) {
        return platform.snapshot().find(domain).map(found -> found.data(namespace)).orElse(Map.of());
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> update(DomainId domain, String namespace, Map<String, Optional<String>> values) {
        return update(domain, namespace, values, 0);
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> compareAndSet(DomainId domain, long expectedVersion,
            String namespace, Map<String, Optional<String>> values) {
        if (expectedVersion < 1) { throw new IllegalArgumentException("Invalid expected version"); }
        return update(domain, namespace, values, expectedVersion);
    }

    private CompletionStage<Result<DomainView, List<Failure>>> update(DomainId domain, String namespace,
            Map<String, Optional<String>> values, long expectedVersion) {
        if (namespace.equals("yiyundomain")) {
            throw new IllegalArgumentException("命名空间 yiyundomain 由本体使用");
        }
        // 附加数据只属于附属自己，所以不受服务器管理范围限制。
        var updates = Map.copyOf(values);
        if (namespace.isBlank() || namespace.length() > 64 || updates.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank()
                || entry.getKey().length() > 64 || entry.getValue().orElse("").length() > MAX_VALUE_LENGTH)) {
            throw new IllegalArgumentException("附加数据的命名空间、键或值长度不合法");
        }
        return Modifications.view(platform.service().setAttachments(Actor.plugin(namespace),
                domain, namespace, updates, expectedVersion));
    }

    private LimitProfile limitsOf(UUID owner, UUID world) {
        return platform.limits(owner, world);
    }

    private static WorldBounds height(UUID world) {
        World loaded = Bukkit.getWorld(world);
        if (loaded == null) {
            throw new IllegalArgumentException("世界没有加载: " + world);
        }
        return Editor.height(loaded);
    }

    @Override
    public boolean isFlatWorld(UUID world) {
        return platform.service().mode(world) == cn.chlchun.yiyundomain.core.model.ClaimMode.FLAT;
    }

    @Override
    public DomainPlanner.Preview preflight(UUID owner, UUID world, Cuboid bounds) {
        if (!platform.service().rules().safe(bounds, 0)) {
            return new DomainPlanner.Preview(bounds, false, BigDecimal.ZERO, List.of(),
                    List.of(new Failure.InvalidRequest("yiyundomain.failure.unsafe_selection")));
        }
        var preview = preflight(owner, world, DomainShape.of(bounds));
        return new DomainPlanner.Preview(preview.shape().envelope(), preview.shape().flat(), preview.price(), preview.conflicts(), preview.failures());
    }

    @Override
    public DomainPlanner.ShapePreview preflight(UUID owner, UUID world, DomainShape shape) {
        var assessed = platform.service().assessCreate(platform.snapshot(), Actor.player(owner, platform.names().name(owner)),
                "x", owner, world, shape, limitsOf(owner, world), height(world), true);
        List<Failure> failures = assessed.failures().stream()
                .filter(failure -> !(failure instanceof Failure.NameTaken) && !(failure instanceof Failure.NameInvalid)).toList();
        List<DomainId> conflicts = failures.stream().flatMap(failure -> switch (failure) {
            case Failure.Overlap(List<DomainId> ids) -> ids.stream();
            case Failure.TooClose(List<DomainId> ids, _) -> ids.stream();
            default -> Stream.<DomainId>empty();
        }).distinct().toList();
        return new DomainPlanner.ShapePreview(assessed.shape(), assessed.price().amount(), conflicts, failures);
    }

    @Override
    public Optional<DomainPlanner.Fit> fit(UUID owner, UUID world, int x, int y, int z, Cuboid desired) {
        if (!desired.contains(x, y, z)) {
            throw new IllegalArgumentException("期望范围必须包含中心");
        }
        DomainSnapshot snapshot = platform.snapshot();
        LimitProfile limits = limitsOf(owner, world);
        WorldBounds height = height(world);
        Cuboid box = new Cuboid(x, y, z, x, y, z);
        Domain parent = DomainService.enclosing(snapshot, world, box);
        boolean flat = isFlatWorld(world) && (parent == null || parent.isFlat());
        if (flat) { box = box.withHeight(height.minY(), height.maxY()); }
        FaceLimits faces = new FaceLimits(snapshot, world, owner, null, parent, limits, height, flat, limits(null));
        Set<Face> limited = EnumSet.noneOf(Face.class);
        // 每次每个面推进一小步，让各个方向均匀扩展，而不是先推的方向占满全部预算。
        boolean moved = true;
        while (moved) {
            moved = false;
            for (Face face : Face.values()) {
                if (flat && (face == Face.UP || face == Face.DOWN)) { continue; }
                int here = box.coordinate(face);
                int target = desired.coordinate(face);
                if (here == target || limited.contains(face)) {
                    continue;
                }
                int next = face.direction() * Math.min(face.direction() * (here + face.direction() * 4), face.direction() * target);
                FaceLimits.Reach reach = faces.reach(box, face, next);
                if (reach.coordinate() != here) {
                    box = box.withFace(face, reach.coordinate());
                    moved = true;
                }
                if (reach.coordinate() != next) {
                    limited.add(face);
                }
            }
        }
        var preview = preflight(owner, world, flat ? DomainShape.flat(box) : DomainShape.of(box));
        return preview.isAllowed() ? Optional.of(new DomainPlanner.Fit(preview.shape(), limited)) : Optional.empty();
    }

    @Override
    public void send(Collection<UUID> players, String key, Map<String, String> arguments, @Nullable DomainId domain) {
        Notice notice = Notice.of(key);
        Domain found = domain == null ? null : platform.snapshot().domain(domain);
        if (found != null) {
            notice = notice.domain(found);
        }
        for (Map.Entry<String, String> argument : arguments.entrySet()) {
            notice = notice.text(argument.getKey(), argument.getValue());
        }
        platform.services().mail().send(players, notice);
    }

    @Override
    public Registration addShapeConstraint(DomainExtensions.ShapeConstraint constraint) {
        shapes.add(constraint);
        return () -> shapes.remove(constraint);
    }

    @Override
    public Registration addConstraint(DomainExtensions.Constraint constraint) {
        constraints.add(constraint);
        return () -> constraints.remove(constraint);
    }

    @Override
    public Registration addCommand(DomainExtensions.SubCommand command) {
        if (platform.reservedCommands().contains(command.name()) || commands.putIfAbsent(command.name(), command) != null) {
            throw new IllegalArgumentException("子命令已经存在: " + command.name());
        }
        return () -> commands.remove(command.name(), command);
    }

    @Override
    public boolean open(UUID player, String page, @Nullable DomainId domain) {
        Player online = Bukkit.getPlayer(player);
        cn.chlchun.yiyundomain.paper.ui.Page target = page(page, domain);
        if (online == null || target == null) {
            return false;
        }
        platform.ui().open(online, target);
        return true;
    }

    @Override
    public Registration registerPage(String id, DomainUi.PageContent content) {
        if (!id.matches("[a-z0-9_]+:[a-z0-9_]+")) {
            throw new IllegalArgumentException("页面名的格式是 命名空间:页面名: " + id);
        }
        if (pages.putIfAbsent(id, content) != null) {
            throw new IllegalArgumentException("页面已经存在: " + id);
        }
        return () -> pages.remove(id, content);
    }

    @Override
    public Registration addButton(String page, DomainUi.Button button, Predicate<DomainUi.Context> visible) {
        if (Pages.find(page) == null) {
            throw new IllegalArgumentException("没有这个页面: " + page);
        }
        Injected injected = new Injected(page, button, visible);
        buttons.add(injected);
        return () -> buttons.remove(injected);
    }
}
