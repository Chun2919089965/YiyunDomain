package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.AddonPlayerData;
import cn.chlchun.yiyundomain.api.DomainEditor;
import cn.chlchun.yiyundomain.api.DomainExtensions;
import cn.chlchun.yiyundomain.api.DomainNetwork;
import cn.chlchun.yiyundomain.api.DomainOperations;
import cn.chlchun.yiyundomain.api.DomainPlayers.Selection;
import cn.chlchun.yiyundomain.api.DomainDelivery;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Delivery;
import cn.chlchun.yiyundomain.core.service.DomainAction;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import cn.chlchun.yiyundomain.api.DomainUi;
import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.paper.AddonContext;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.storage.JdbcAddonPlayerData;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.minimessage.translation.MiniMessageTranslationStore;
import net.kyori.adventure.translation.GlobalTranslator;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.text.Texts;
import org.bukkit.entity.Player;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.bukkit.plugin.Plugin;

final class AddonScope implements AddonContext, DomainDelivery {
    private final YiyunDomainPlatform platform;
    private final Plugin plugin;
    private final String namespace;
    private final Modifications editor;
    private final Deque<Registration> resources = new ArrayDeque<>();
    private volatile boolean closed;

    AddonScope(YiyunDomainPlatform platform, Plugin plugin) {
        this.platform = platform;
        this.plugin = plugin;
        namespace = plugin.getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        editor = new Modifications(platform, this);
    }

    String name() { return plugin.getName(); }
    @Override public String namespace() { return namespace; }

    @Override public Locale locale(Player viewer) {
        requireActive();
        return platform.messages().locale(viewer);
    }

    private String translationKey(String key) {
        if (!key.matches("[a-z0-9_.-]+")) { throw new IllegalArgumentException("无效语言键: " + key); }
        return "addon." + namespace + "." + key;
    }

    @Override public Registration translations(Map<Locale, Map<String, String>> catalogs) {
        requireActive();
        if (catalogs.isEmpty()) { throw new IllegalArgumentException("缺少语言包"); }
        var source = MiniMessageTranslationStore.create(Key.key(namespace, "messages"));
        source.defaultLocale(catalogs.containsKey(Locale.US) ? Locale.US : catalogs.keySet().stream().sorted(java.util.Comparator.comparing(Locale::toString)).findFirst().orElseThrow());
        catalogs.forEach((locale, entries) -> entries.forEach((key, value) -> source.register(translationKey(key), locale, value)));
        GlobalTranslator.translator().addSource(source);
        return bind(() -> GlobalTranslator.translator().removeSource(source));
    }

    @Override public Component render(Player viewer, String key, Map<String, String> variables) {
        var arguments = variables.entrySet().stream().map(entry -> Messages.arg(entry.getKey(), Texts.inert(Component.text(entry.getValue()))))
                .toArray(ComponentLike[]::new);
        return GlobalTranslator.render(Component.translatable(translationKey(key), arguments), locale(viewer));
    }
    @Override public DomainEditor editor() { requireActive(); return editor; }

    @Override
    public AddonPlayerData playerData() {
        requireActive();
        var store = new JdbcAddonPlayerData(platform.database(), name());
        return new AddonPlayerData() {
            @Override public CompletionStage<Entry> read(UUID player) {
                requireActive();
                return platform.schedulers().query(() -> {
                    requireActive();
                    return store.read(player);
                });
            }

            @Override public CompletionStage<Boolean> compareAndSet(UUID player, long revision, int schema, Optional<String> value) {
                requireActive();
                return platform.schedulers().query(() -> {
                    requireActive();
                    if (platform.writer().settlementPaused()) { throw new IllegalStateException("维护期间暂停写入"); }
                    return store.compareAndSet(player, revision, schema, value);
                });
            }
        };
    }

    @Override public DomainDelivery delivery() { requireActive(); return this; }

    @Override
    public Optional<Hold> pending(DomainId domain) {
        requireActive();
        return platform.snapshot().find(domain).flatMap(Delivery::pending);
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> acquire(DomainId domain, UUID contract, String reason) {
        return hold(new DomainAction.DeliveryHold(domain, contract, Objects.requireNonNull(reason)));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> release(DomainId domain, UUID contract) {
        return hold(new DomainAction.DeliveryHold(domain, contract, null));
    }

    private CompletionStage<Result<DomainView, List<Failure>>> hold(DomainAction.DeliveryHold request) {
        requireActive();
        if (!has(Capability.MANAGE_DELIVERY)) { throw new IllegalStateException("Missing delivery authorization"); }
        return Modifications.view(platform.service().delivery(Actor.plugin(name()), request));
    }

    void requireActive() {
        if (closed || !plugin.isEnabled()) { throw new IllegalStateException("附属已停用: " + name()); }
    }

    @Override
    public boolean has(Capability capability) {
        if (closed || !plugin.isEnabled()) { return false; }
        var config = platform.settings().advanced().addons();
        return switch (capability) {
            case FREE_CREATION, IGNORE_SIZE -> config.trustedPlugins().contains(name());
            case ADMINISTER -> config.administrators().contains(name());
            case MODIFY_POLICIES -> config.policyProviders().contains(name());
            case MANAGE_DELIVERY -> config.deliveryProviders().contains(name());
            case SHARE_DATABASE -> config.shareDatabase();
        };
    }

    @Override
    public synchronized <T extends Registration> T track(T resource) {
        if (closed || !plugin.isEnabled()) {
            resource.close();
            throw new IllegalStateException("附属已停用: " + name());
        }
        resources.push(resource);
        return resource;
    }

    private Registration bind(Registration registration) {
        track(registration);
        return () -> {
            synchronized (this) {
                if (resources.remove(registration)) { registration.close(); }
            }
        };
    }

    @Override
    public Registration onCommit(Consumer<DomainOperations.Operation> listener) {
        return bind(platform.extensions().events().onCommit(listener));
    }

    @Override
    public Registration onCreation(Consumer<DomainOperations.Creation> listener) {
        return bind(platform.extensions().events().onCreation(listener));
    }

    @Override
    public Registration onTeleport(Consumer<DomainOperations.Teleport> listener) {
        return bind(platform.extensions().events().onTeleport(listener));
    }

    @Override public Registration onSelectionChange(Consumer<PlayerChange<Selection>> listener) {
        return bind(platform.extensions().events().onSelectionChange(listener));
    }

    @Override public Registration onPresence(Consumer<Presence> listener) {
        return bind(platform.extensions().events().onPresence(listener));
    }

    @Override public Registration onDomainChange(Consumer<PlayerChange<DomainId>> listener) {
        return bind(platform.extensions().events().onDomainChange(listener));
    }

    @Override public Registration onPageOpen(Consumer<PageOpen> listener) {
        return bind(platform.extensions().events().onPageOpen(listener));
    }

    @Override
    public Registration onReload(Runnable listener) {
        return bind(platform.extensions().events().onReload(listener));
    }

    @Override
    public Registration respond(String channel, Function<DomainNetwork.Request, CompletionStage<String>> handler) {
        return bind(platform.extensions().respond(namespace + ":" + channel, handler));
    }

    @Override
    public CompletionStage<String> request(String server, String channel, int version, String payload) {
        requireActive();
        return platform.extensions().request(server, namespace + ":" + channel, version, payload);
    }

    @Override
    public Registration registerFlightProvider(String key, Predicate<org.bukkit.entity.Player> provider) {
        requireActive();
        if (!has(Capability.MODIFY_POLICIES)) { throw new IllegalStateException("附属没有授飞权限"); }
        Objects.requireNonNull(provider, "provider");
        if (!key.matches("[a-z0-9_][a-z0-9_.-]{0,63}")) { throw new IllegalArgumentException(key); }
        return bind(platform.flight().register(namespace + ":" + key, player -> has(Capability.MODIFY_POLICIES) && provider.test(player)));
    }

    @Override
    public Registration shapeConstraint(DomainExtensions.ShapeConstraint constraint) {
        return bind(platform.extensions().addShapeConstraint(constraint));
    }

    @Override
    public Registration constraint(DomainExtensions.Constraint constraint) {
        return bind(platform.extensions().addConstraint(constraint));
    }

    @Override
    public Registration command(DomainExtensions.SubCommand command) {
        return bind(platform.extensions().addCommand(command));
    }

    @Override
    public Registration page(String key, DomainUi.PageContent content) {
        return bind(platform.extensions().registerPage(namespace + ":" + key, content));
    }

    @Override
    public Registration button(String page, DomainUi.Button button, Predicate<DomainUi.Context> visible) {
        if (!button.namespace().equals(namespace)) { throw new IllegalArgumentException("按钮命名空间应为 " + namespace); }
        return bind(platform.extensions().addButton(page, button, visible));
    }

    @Override
    public Registration placeholder(String key, Function<UUID, String> value) {
        if (!key.matches("[a-z0-9_]+")) { throw new IllegalArgumentException("非法占位符: " + key); }
        return bind(platform.extensions().placeholder(namespace + "_" + key, value));
    }

    @Override
    public Registration priceModifier(Function<Charge, BigDecimal> modifier) {
        if (!has(Capability.MODIFY_POLICIES)) { throw new IllegalStateException("附属没有价格调整权限"); }
        return bind(platform.service().priceModifier((player, world, resize, amount) -> has(Capability.MODIFY_POLICIES)
                ? modifier.apply(new Charge(player, world, resize, amount)) : amount));
    }

    @Override
    public Registration extraQuota(BiFunction<UUID, UUID, Quota> provider) {
        if (!has(Capability.MODIFY_POLICIES)) { throw new IllegalStateException("附属没有额度调整权限"); }
        return bind(platform.extensions().extraQuota((player, world) -> has(Capability.MODIFY_POLICIES)
                ? provider.apply(player, world) : new Quota(0, 0)));
    }

    @Override
    public synchronized void close() {
        if (closed) { return; }
        closed = true;
        platform.extensions().detach(plugin, this);
        while (!resources.isEmpty()) {
            try {
                resources.pop().close();
            } catch (RuntimeException | LinkageError failure) {
                platform.plugin().getSLF4JLogger().error("注销附属 {} 的资源失败", name(), failure);
            }
        }
    }
}
