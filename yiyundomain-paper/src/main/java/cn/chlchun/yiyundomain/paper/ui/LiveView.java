/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Treasury;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Services;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import cn.chlchun.yiyundomain.paper.config.MainConfig;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 对应真实数据的 [View]。在玩家线程上使用。
class LiveView implements View {

    /// 导航请求，由窗口处理。
    sealed interface Move {
        record Open(Page page) implements Move {
        }

        record Replace(Page page) implements Move {
        }

        record Back(@Nullable Page through) implements Move {
        }

        record Refresh() implements Move {
        }

        record Input(Component label, String initial, int maxLength, Consumer<String> answer) implements Move {
        }

        record Close() implements Move {
        }

        /// 回到世界里，见 [View#leave]。
        record Leave(boolean keep) implements Move {
        }

        record Notice(Component message, @Nullable String sound, boolean error) implements Move {
        }
    }

    protected final YiyunDomainPlatform platform;
    protected final Player bukkit;
    private final Consumer<Move> navigator;
    private final boolean dialog;
    private @Nullable Paint paint;

    private UnaryOperator<Component> feedback = UnaryOperator.identity();
    private @Nullable UnaryOperator<Component> operation;

    void paint(Paint paint, Page page) {
        this.paint = paint;
        feedback = page instanceof Page.Prompt prompt ? prompt::supplied : paint::translate;
    }

    private Component resultText(Component message) {
        return operation == null ? message : operation.apply(message);
    }

    LiveView(YiyunDomainPlatform platform, Player bukkit, Consumer<Move> navigator, boolean dialog) {
        this.platform = platform;
        this.bukkit = bukkit;
        this.navigator = navigator;
        this.dialog = dialog;
    }

    @Override
    public boolean dialog() { return dialog; }

    @Override
    public UUID player() {
        return bukkit.getUniqueId();
    }

    @Override
    public String playerName() {
        return bukkit.getName();
    }

    @Override
    public DomainSnapshot snapshot() {
        return platform.snapshot();
    }

    @Override
    public Mailbox mailbox() {
        return platform.writer().mailbox();
    }

    @Override
    public Services services() {
        return platform.services();
    }

    @Override
    public Instant now() {
        return Instant.now();
    }

    @Override
    public boolean has(String permission) {
        return bukkit.hasPermission(permission);
    }

    @Override public boolean allowMapHide() { return privateMap() || platform.settings().maps().display().allowHide(); }
    @Override public boolean privateMap() {
        return platform.settings().maps().privacy().mode() == cn.chlchun.yiyundomain.paper.config.MapConfig.Visibility.PRIVATE;
    }
    @Override public String mapVisibility(UUID world, boolean child) {
        var maps = platform.settings().maps();
        if (!maps.enabled() || !maps.privacy().allows(world, false, "publish") || child && !maps.display().subdomains()) { return "off"; }
        if (privateMap()) { return "private"; }
        return maps.display().owner() && maps.privacy().allows(world, false, "owner") ? "owner" : "outline";
    }
    @Override public Icon wandIcon() { return Icon.of(platform.settings().main().claim().tool().material()); }
    @Override public boolean hasButton(String page, String action) {
        var config = platform.ui().config();
        var locale = platform.messages().locale(bukkit);
        if (dialog) { return config.dialog(locale).layout(page).buttons().containsKey(action); }
        var layout = config.chest(locale).layout(page);
        return layout.items().containsKey(action) || layout.variants().values().stream().anyMatch(variant -> variant.items().containsKey(action));
    }
    @Override public boolean hasText(String page, String key) {
        return platform.ui().config().texts(!dialog, page, platform.messages().locale(bukkit)).contains(key);
    }
    @Override public boolean automaticBackups() { return platform.settings().backup().enabled(); }

    @Override public boolean queueWarning(AdminHealth health) {
        var thresholds = platform.settings().advanced().monitoring();
        return health.queue() >= thresholds.queueWarning() || health.commitMillis() >= thresholds.slowCommitMillis();
    }

    @Override public AdminHealth adminHealth() {
        var disabled = platform.settings().advanced().protection().disabledModules().stream().sorted().toList();
        return new AdminHealth(platform.health(), platform.network().isEnabled(),
                platform.settings().storage().database().type() == cn.chlchun.yiyundomain.storage.Dialect.SQLITE,
                platform.backupFailed(), platform.warnings().size(), platform.fallbackCount(), platform.writer().queueLength(),
                platform.writer().lastCommit().toMillis(), disabled, (int) platform.network().peers().stream().filter(peer -> !peer.online()).count());
    }

    @Override public boolean allowMapColors() { return platform.settings().maps().display().customColors(); }
    @Override public BorderConfig.TerrainOutline terrainOutline() { return platform.settings().borders().terrainOutline(); }

    @Override
    public boolean isAdmin() {
        return Permissions.isAdmin(bukkit);
    }

    @Override
    public boolean administers(Domain domain) {
        return Permissions.administers(platform, bukkit, domain);
    }

    @Override
    public List<Peer> servers() {
        return platform.network().peers();
    }

    @Override
    public String server(ServerId server) {
        return platform.network().displayName(server);
    }

    @Override
    public boolean isRemote(Domain domain) {
        return platform.network().isRemote(domain);
    }

    @Override
    public @Nullable Component remote(Domain domain) {
        return platform.network().label(domain, has(Permissions.ADMIN_NETWORK));
    }

    @Override
    public @Nullable Instant lastSeen(UUID player) {
        return platform.sessions().lastSeen(player);
    }

    @Override
    public Actor actor() {
        return platform.sessions().actor(bukkit);
    }

    @Override
    public Actor resizeActor(Domain domain) {
        return platform.editor().resizeActor(bukkit, domain);
    }

    @Override
    public cn.chlchun.yiyundomain.paper.session.AccessSettings accessSettings() { return platform.access(); }

    @Override
    public cn.chlchun.yiyundomain.paper.config.RoleDefaults roleDefaults() { return platform.settings().roles(); }
    @Override public cn.chlchun.yiyundomain.core.rules.AccessLimits accessLimits() { return platform.accessLimits(player()); }
    @Override public boolean allowUiSwitch() { return platform.settings().main().ui().allowPlayerSwitch(); }

    @Override
    public boolean isBypassing() {
        return platform.sessions().isBypassing(player());
    }

    @Override public cn.chlchun.yiyundomain.paper.session.BypassState.@Nullable Grant bypassGrant() {
        return platform.sessions().bypassGrant(player());
    }

    @Override
    public Preferences preferences() {
        return platform.sessions().of(bukkit).preferences();
    }

    @Override
    public FlagMenus flagMenus() {
        return platform.settings().flagMenus();
    }

    @Override
    public MainConfig config() {
        return platform.settings().main();
    }

    @Override
    public String name(UUID player) {
        return platform.names().name(player);
    }

    @Override
    public Component money(BigDecimal amount) {
        return platform.money(amount);
    }

    @Override
    public Component wand() {
        return platform.wand().name(bukkit);
    }

    @Override
    public @Nullable BigDecimal balance() {
        Treasury treasury = platform.writer().treasury();
        return treasury.available() ? treasury.balance(player()) : null;
    }

    @Override
    public LimitProfile limits() {
        return platform.limits(bukkit);
    }

    @Override
    public LimitProfile limits(Domain domain) {
        return platform.limits(domain);
    }

    @Override
    public String plain(Component component) {
        return paint == null ? platform.messages().plain(bukkit, component)
                : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(paint.translate(component));
    }

    @Override
    public @Nullable String world(UUID world) {
        return platform.network().worldName(world);
    }

    @Override
    public View.Spot here() {
        Location at = bukkit.getLocation();
        return new View.Spot(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), at.getYaw());
    }

    @Override
    public List<UUID> online() {
        Location at = bukkit.getLocation();
        // 其他玩家可能在别的区域线程上，只读取位置用来排序，差一点没有关系。
        return Bukkit.getOnlinePlayers().stream().filter(other -> !other.equals(bukkit) && bukkit.canSee(other))
                .sorted(Comparator.comparingDouble(other -> {
                    Location there = other.getLocation();
                    return there.getWorld().equals(at.getWorld()) ? there.distanceSquared(at) : Double.MAX_VALUE;
                })).map(Player::getUniqueId).map(UUID.class::cast).toList();
    }

    @Override
    public @Nullable UUID find(String name) {
        return platform.names().find(name);
    }

    @Override
    public List<String> names(String prefix, int limit) {
        return platform.names().startingWith(prefix, limit);
    }

    @Override
    public View.@Nullable Draft draft() {
        return platform.editor().draft(bukkit);
    }

    @Override
    public cn.chlchun.yiyundomain.core.edit.@Nullable RegionDraft regions() {
        return platform.sessions().of(bukkit).editor().regions();
    }

    @Override
    public cn.chlchun.yiyundomain.core.model.Draft.@Nullable Parent binding() {
        return platform.sessions().of(bukkit).editor().binding();
    }

    @Override
    public cn.chlchun.yiyundomain.core.rules.WorldBounds height() {
        return cn.chlchun.yiyundomain.paper.editor.Editor.height(bukkit.getWorld());
    }

    @Override
    public void extend(String page, @Nullable DomainId domain, Screen.Builder screen) {
        platform.extensions().extend(page, domain, bukkit, screen);
    }

    @Override
    public void open(Page page) {
        navigator.accept(new Move.Open(page));
    }

    @Override
    public void replace(Page page) {
        navigator.accept(new Move.Replace(page));
    }

    @Override
    public void back() {
        navigator.accept(new Move.Back(null));
    }

    @Override
    public void backFrom(Page page) {
        navigator.accept(new Move.Back(page));
    }

    @Override
    public void refresh() {
        navigator.accept(new Move.Refresh());
    }

    @Override
    public void prompt(Component label, String initial, int maxLength, Consumer<String> answer) {
        navigator.accept(new Move.Input(label, initial, maxLength, answer));
    }

    @Override
    public void close() {
        navigator.accept(new Move.Close());
    }

    @Override
    public void leave() {
        navigator.accept(new Move.Leave(false));
    }

    @Override
    public void keepDraft() {
        navigator.accept(new Move.Leave(true));
    }

    @Override
    public void notice(Component message) {
        navigator.accept(new Move.Notice(resultText(message), null, false));
    }

    @Override
    public void celebrate(Component message) {
        navigator.accept(new Move.Notice(resultText(message), "success", false));
    }

    @Override
    public void fail(Component message) {
        navigator.accept(new Move.Notice(resultText(message), "fail", true));
    }

    @Override
    public <T> void run(Supplier<CompletableFuture<Result<T, List<Failure>>>> change, Consumer<T> success) {
        var origin = feedback;
        change.get().whenComplete((result, error) -> platform.schedulers().entity(bukkit, () -> {
            if (error != null) {
                platform.plugin().getSLF4JLogger().error("修改领地时出错", error);
                fail(text("failure.internal"));
            } else if (result.isOk()) {
                var previous = operation;
                operation = origin;
                try { success.accept(result.value()); }
                finally { operation = previous; }
            } else {
                fail(failures(result.error()));
            }
        }));
    }

    @Override
    public void act(BiConsumer<YiyunDomainPlatform, Player> action) {
        action.accept(platform, bukkit);
    }
}
