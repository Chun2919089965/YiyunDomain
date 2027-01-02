/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import cn.chlchun.yiyundomain.paper.flight.FlightListener;
import cn.chlchun.yiyundomain.paper.flight.FlightManager;

import cn.chlchun.yiyundomain.core.rules.RegionPolicy;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.console.StartupBanner;
import cn.chlchun.yiyundomain.core.flag.FlagRegistry;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.network.CommitEncoder;
import cn.chlchun.yiyundomain.core.network.NetworkStore;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.Services;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.network.NetworkNode;
import cn.chlchun.yiyundomain.nms.NmsAccess;
import cn.chlchun.yiyundomain.nms.NmsSelector;
import cn.chlchun.yiyundomain.paper.admin.AdminDomainCommand;
import cn.chlchun.yiyundomain.paper.admin.FlagMaintenance;
import cn.chlchun.yiyundomain.paper.admin.JsonTransfer;
import cn.chlchun.yiyundomain.paper.admin.ReleaseCheck;
import cn.chlchun.yiyundomain.paper.admin.ReleaseCheck.Trigger;
import cn.chlchun.yiyundomain.paper.admin.ReleaseMessages;
import cn.chlchun.yiyundomain.paper.border.Borders;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.Settings;
import cn.chlchun.yiyundomain.paper.config.Tier;
import cn.chlchun.yiyundomain.paper.craftengine.CraftEngineBridge;
import cn.chlchun.yiyundomain.paper.economy.VaultTreasury;
import cn.chlchun.yiyundomain.paper.editor.Editor;
import cn.chlchun.yiyundomain.paper.editor.Wand;
import cn.chlchun.yiyundomain.paper.extension.Extensions;
import cn.chlchun.yiyundomain.paper.network.Network;
import cn.chlchun.yiyundomain.paper.placeholder.Placeholders;
import cn.chlchun.yiyundomain.paper.presence.Greeter;
import cn.chlchun.yiyundomain.paper.presence.Greetings;
import cn.chlchun.yiyundomain.paper.presence.Signs;
import cn.chlchun.yiyundomain.paper.presence.Teleports;
import cn.chlchun.yiyundomain.paper.protection.Guard;
import cn.chlchun.yiyundomain.paper.protection.NewerEvents;
import cn.chlchun.yiyundomain.paper.protection.ProtectionModules;
import cn.chlchun.yiyundomain.paper.session.PlayerNames;
import cn.chlchun.yiyundomain.paper.session.Sessions;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.text.Titles;
import cn.chlchun.yiyundomain.paper.transfer.ImportCoordinator;
import cn.chlchun.yiyundomain.paper.ui.Ui;
import cn.chlchun.yiyundomain.paper.ui.UiConfig;
import cn.chlchun.yiyundomain.storage.Database;
import cn.chlchun.yiyundomain.storage.Dialect;
import cn.chlchun.yiyundomain.storage.HistoryStore;
import cn.chlchun.yiyundomain.storage.JdbcDomainStore;
import cn.chlchun.yiyundomain.storage.JdbcNetworkStore;
import cn.chlchun.yiyundomain.storage.JdbcPlayerStore;
import cn.chlchun.yiyundomain.storage.StorageDiagnostics;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.event.server.ServiceUnregisterEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;

/// 组装根：手写构造函数注入，按依赖顺序启动、按逆序关闭。
public final class YiyunDomainPlatform implements Listener {

    private static final int WRITE_QUEUE_CAPACITY = 1024;
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(15);

    /// 最近一轮定时处理。
    private volatile CompletableFuture<?> sweeping = CompletableFuture.completedFuture(null);

    private final JavaPlugin plugin;
    private final Schedulers schedulers;
    private final Messages messages;
    private final Database database;
    private final DomainWriter writer;
    private final DomainService service;
    private final PlayerNames names;
    private final Sessions sessions;
    private final Guard guard;
    private final CraftEngineBridge craftEngine;
    /// 关闭时注销占位符。
    private final List<Runnable> placeholders = new ArrayList<>();
    private final Wand wand;
    private final Editor editor;
    private final VaultTreasury treasury;
    private final Services services;
    private final ImportCoordinator imports;
    private final FlagMaintenance flagMaintenance;
    private final Greeter greeter;
    private final FlightManager flight;
    private final Borders borders;
    private final Signs signs;
    private final Teleports teleports;
    private final Extensions extensions;
    private final Ui ui;
    private final Network network;
    private final HistoryStore history;
    private final cn.chlchun.yiyundomain.paper.admin.BackupArchive backups;
    private final cn.chlchun.yiyundomain.paper.admin.OperationsJournal journal;
    private volatile boolean overloaded;
    private volatile boolean ready;
    private volatile boolean backupFailed;
    private final ReleaseCheck updates;
    private final AtomicBoolean updateQueued = new AtomicBoolean();
    private final PluginMetrics metrics;
    private final AdminDomainCommand adminCommands;
    private final JsonTransfer transfer;
    private final cn.chlchun.yiyundomain.paper.map.MapService maps;
    private final cn.chlchun.yiyundomain.paper.map.MapPlugins mapPlugins;
    private volatile Settings settings;
    private volatile cn.chlchun.yiyundomain.paper.session.AccessSettings access;
    private volatile cn.chlchun.yiyundomain.paper.config.ConfigSnapshot configuration;
    public cn.chlchun.yiyundomain.paper.config.ConfigSnapshot configuration() { return configuration; }
    public void refreshTexts(ConfigFiles files, String prefix) { configuration = configuration.refresh(files.snapshot(), prefix); }

    public cn.chlchun.yiyundomain.paper.session.AccessSettings access() { return access; }
    /// 启动时写坏了、改用副本的文件。重新加载成功之后为空。
    private volatile List<ConfigException> broken = List.of();
    private volatile List<String> warnings = List.of();

    private YiyunDomainPlatform(JavaPlugin plugin, Settings settings, Messages messages,
                                UiConfig ui, Database database, @Nullable NmsAccess nms) throws StoreException {
        this.plugin = plugin;
        this.settings = settings;
        this.messages = messages;
        this.database = database;
        this.schedulers = new Schedulers(plugin);
        messages.timers(schedulers);
        NetworkStore networkStore = new JdbcNetworkStore(database);
        NetworkNode node = settings.network().node(networkStore);
        JdbcDomainStore store = new JdbcDomainStore(database, node == null ? CommitEncoder.NONE : node);
        this.history = new HistoryStore(database);
        this.backups = new cn.chlchun.yiyundomain.paper.admin.BackupArchive(plugin.getDataPath(), database, plugin.getPluginMeta().getVersion());
        this.updates = new ReleaseCheck(plugin.getPluginMeta().getVersion(), settings.updates());
        this.metrics = new PluginMetrics(plugin);
        // 没有加入群组服时不区分归属服，全部领地都由本服保护。
        JdbcDomainStore.Initial initial = store.initial();
        DomainSnapshot loaded = DomainSnapshot.empty(settings.flags(), settings.defaultRules(), node == null ? null : settings.server())
                .apply(ChangeSet.builder().all(ChangeSet.upsertAll(initial.domains())).roles(initial.roles()).build())
                .reconfigure(settings.flags(), settings.defaultRules(), worldRules(settings), settings.roles().stock());
        Mailbox mailbox = new Mailbox();
        mailbox.apply(initial.mail());
        this.treasury = new VaultTreasury(plugin.getSLF4JLogger());
        this.writer = new DomainWriter(store, loaded, Clock.systemUTC(), WRITE_QUEUE_CAPACITY,
                treasury, mailbox);
        this.journal = new cn.chlchun.yiyundomain.paper.admin.OperationsJournal(plugin.getDataPath(), schedulers::executeIo, () -> this.settings.main().audit());
        writer.onIncident(journal::lock);
        writer.addListener((DomainWriter.CommitListener) (before, after, commit) -> {
            var historyEntry = commit.history();
            var actor = historyEntry.actor();
            if ((actor.bypassChecks() || !actor.exceptions().isEmpty()) && !actor.isSystem()) {
                journal.record(actor.player() == null ? actor.name() : actor.player().toString(),
                        historyEntry.action() + "." + actor.mode(), historyEntry.operationId() + "/" + historyEntry.domain() + "/" + actor.exceptions());
            }
        });
        this.extensions = new Extensions(this);
        this.service = new DomainService(writer, settings.server(), rules(settings));
        this.services = Services.create(service, Instant.now());
        this.network = new Network(this, node, networkStore);
        this.adminCommands = new AdminDomainCommand(this);
        this.transfer = new JsonTransfer(this);
        this.imports = new ImportCoordinator(this);
        this.flagMaintenance = new FlagMaintenance(this);
        JdbcPlayerStore players = new JdbcPlayerStore(database);
        Map<UUID, JdbcPlayerStore.Profile> profiles = players.profiles();
        Map<UUID, String> known = new HashMap<>();
        profiles.forEach((id, profile) -> known.put(id, profile.name()));
        this.names = new PlayerNames(known);
        this.maps = new cn.chlchun.yiyundomain.paper.map.MapService(writer::snapshot,
                owner -> names.isKnown(owner) ? names.name(owner) : null, settings.maps(),
                (id, error) -> plugin.getSLF4JLogger().warn("网页地图 {} 更新失败，将重新同步", id, error));
        this.mapPlugins = new cn.chlchun.yiyundomain.paper.map.MapPlugins(plugin, maps);
        this.sessions = new Sessions(this, players, profiles, nms);
        messages.preferences(id -> {
            var active = sessions.find(id);
            return active == null ? "auto" : active.preferences().language();
        });
        this.greeter = new Greeter(this);
        this.borders = new Borders(this);
        this.signs = new Signs(this);
        this.teleports = new Teleports(this);
        this.ui = new Ui(this, ui);
        this.guard = new Guard(this);
        this.flight = new FlightManager(this);
        this.craftEngine = CraftEngineBridge.create(this);
        this.wand = new Wand(this::settings, craftEngine);
        this.editor = new Editor(this);
    }

    static YiyunDomainPlatform create(JavaPlugin plugin, FlagRegistry flags)
            throws ConfigException, IOException, StoreException {
        ClassLoader resources = plugin.getClass().getClassLoader();
        ConfigFiles files = new ConfigFiles(plugin.getDataPath(), resources);
        List<String> changes = addNewOptions(plugin, files);
        if (CraftEngineBridge.isInstalled()) {
            flags.register(CraftEngineBridge.FURNITURE_FLAG);
        }
        Bukkit.getServicesManager().getRegistrations(cn.chlchun.yiyundomain.api.flag.FlagSpec.class).stream()
                .map(org.bukkit.plugin.RegisteredServiceProvider::getProvider)
                .sorted(java.util.Comparator.comparing(cn.chlchun.yiyundomain.api.flag.FlagSpec::key))
                .forEach(flags::register);
        List<ConfigException> broken = new ArrayList<>();
        Settings settings = loadAtStartup(files, flags, broken);
        var access = cn.chlchun.yiyundomain.paper.session.AccessSettings.load(files);
        if (!changes.isEmpty() && settings.advanced().logging().startup() == StartupBanner.Mode.DETAILED) {
            plugin.getSLF4JLogger().info("配置变更：\n  {}", String.join("\n  ", changes));
        }
        Messages messages = new Messages(resources, plugin.getDataPath());
        messages.apply(Messages.prepare(settings.language(), files, broken));
        List<ConfigException> problems = new ArrayList<>();
        UiConfig ui = UiConfig.load(files, problems);
        if (!problems.isEmpty()) {
            plugin.getSLF4JLogger().warn("{} 个菜单文件有错误，这些页面先用自带的样子，领地保护不受影响。改好之后执行 /yd ui reload，"
                    + "或者删掉文件恢复默认：\n  {}", problems.size(), lines(problems));
        }
        reportWarnings(plugin, files.warnings());
        NmsAccess nms = switch (NmsSelector.select(Bukkit.getMinecraftVersion(), resources)) {
            case NmsSelector.Selection.Selected selected -> selected.access();
            case NmsSelector.Selection.Degraded degraded -> {
                plugin.getSLF4JLogger().warn("{}；线框改用粒子显示", degraded.reason());
                yield null;
            }
        };
        Database database = Database.open(settings.storage().database().connection(plugin.getDataPath()));
        try {
            YiyunDomainPlatform platform = new YiyunDomainPlatform(plugin, settings, messages, ui, database, nms);
            platform.access = access;
            cn.chlchun.yiyundomain.paper.border.Paint.configure(settings.borders());
            platform.configuration = files.snapshot();
            platform.services().roles().identities(access.identities());
            saveCopy(plugin, files);
            if (!broken.isEmpty()) {
                plugin.getSLF4JLogger().error("""
                        配置文件有错误。advanced/maps.yml 出错时停用地图发布，其他出错的文件使用上次可用的内容。改好之后执行 /yd admin reload。
                          {}""", lines(broken));
                platform.broken = List.copyOf(broken);
            }
            return platform;
        } catch (StoreException | RuntimeException e) {
            database.close();
            throw e;
        }
    }

    /// 升级之后把新选项加进服主的文件。加不进去也不影响使用，没有写的选项用默认值。
    private static List<String> addNewOptions(JavaPlugin plugin, ConfigFiles files) {
        try {
            List<String> changes = files.addNewOptions();
            if (!changes.isEmpty()) {
                plugin.getSLF4JLogger().info("已自动更新 {} 个配置文件（展开行内配置或补齐缺项），原文件备份见 data/backups/", changes.size());
            }
            return changes;
        } catch (ConfigException | IOException e) {
            plugin.getSLF4JLogger().warn("未能自动更新配置文件，继续加载现有配置：{}", e.getMessage());
            return List.of();
        }
    }

    /// 启动时的加载：写坏的文件换成上次能用的那一份。没有领地保护比用旧设置更糟。
    ///
    /// @param broken 收集每个写坏的文件的错误
    private static Settings loadAtStartup(ConfigFiles files, FlagRegistry flags, List<ConfigException> broken) throws ConfigException {
        AtomicReference<@Nullable FlagTable> frozen = new AtomicReference<>();
        while (true) {
            try {
                return Settings.load(files, overrides -> {
                    // 注册窗口只能关闭一次。
                    FlagTable table = frozen.get();
                    table = table == null ? flags.freeze(overrides) : table.withOverrides(overrides);
                    frozen.set(table);
                    return table;
                });
            } catch (ConfigException e) {
                if (!files.fallBack(e)) {
                    throw e;
                }
                broken.add(e);
            }
        }
    }

    /// 留一份能用的，下次启动时文件写坏了就用它。存不下来不影响这一次。
    private static void saveCopy(JavaPlugin plugin, ConfigFiles files) {
        try {
            files.saveCopy();
        } catch (IOException e) {
            plugin.getSLF4JLogger().warn("没能保存配置的副本，下次启动时如果配置写坏了，就没有可以代替的：{}", e.toString());
        }
    }

    private static String lines(List<ConfigException> problems) {
        return problems.stream().map(ConfigException::getMessage).collect(Collectors.joining("\n  "));
    }

    private static void reportWarnings(JavaPlugin plugin, List<String> warnings) {
        if (!warnings.isEmpty()) {
            plugin.getSLF4JLogger().warn("配置文件里有 {} 处看不懂的内容，其他设置照常生效：\n  {}", warnings.size(), String.join("\n  ", warnings));
        }
    }

    void start(long started) throws StoreException {
        try {
            if (!journal.pending().isEmpty()) {
                writer.pauseForReview();
                plugin.getSLF4JLogger().error("本节点存在未复核的提交故障，已暂停修改。请用 yd admin finance incidents 核对。");
            }
        } catch (IOException failure) { throw new StoreException("无法检查提交故障锁", failure); }
        checkSettlement(network.isEnabled() ? Instant.now().minusSeconds(300) : Instant.now());
        writer.start();
        network.start();
        listen(this);
        listen(sessions);
        listen(new FlightListener(this));
        ProtectionModules.create(guard).forEach((name, module) -> {
            if (settings.advanced().protection().isEnabled(name)) {
                listen(module);
                if (module instanceof NewerEvents newer) {
                    newer.registerNewer(plugin);
                }
            }
        });
        boolean craftEngineReady = craftEngine.start(settings.advanced().protection().isEnabled("craft-engine") ? guard : null);
        listen(editor.input());
        listen(signs);
        listen(ui);
        treasury.refresh(false);
        applyPolicies();
        Announcer announcer = new Announcer(this);
        writer.addListener((DomainWriter.CommitListener) announcer);
        writer.addListener((DomainWriter.ReplicationListener) announcer);
        writer.addListener((DomainWriter.CommitListener) (before, after, commit) -> flight.changed(before, after, commit.changes()));
        writer.addListener((DomainWriter.ReplicationListener) (before, after, changes, effects) -> flight.changed(before, after, changes));
        writer.addListener((DomainWriter.CommitListener) (before, after, commit) -> maps.changed(commit.changes()));
        writer.addListener((DomainWriter.ReplicationListener) (before, after, changes, effects) -> maps.changed(changes));
        listen(mapPlugins);
        mapPlugins.configure(settings.maps());
        maps.start();
        extensions.start();
        var registered = new Placeholders(this).register();
        placeholders.addAll(registered.values());
        Bukkit.getOnlinePlayers().forEach(sessions::open);
        scheduleUpdates();
        schedulers.asyncRepeat(Duration.ofMinutes(1), this::sweep);
        schedulers.io("整理审计日志", journal::maintain);
        schedulers.asyncRepeat(Duration.ofHours(1), this::purgeHistory);
        metrics.configure(settings.main().bstats().enabled());
        List<String> hooks = new ArrayList<>();
        String provider = treasury.provider();
        if (!provider.isBlank()) { hooks.add("Vault (" + provider + ")"); }
        hooks.addAll(registered.keySet());
        if (craftEngineReady) { hooks.add("CraftEngine"); }
        hooks.addAll(mapPlugins.installed());
        StartupLog.report(this, hooks, !broken.isEmpty(), Duration.ofNanos(System.nanoTime() - started).toMillis());
        ready = true;
    }

    private void checkSettlement(Instant cutoff) throws StoreException {
        if (!writer.settlementPaused() && new StorageDiagnostics(database).requiresReview(cutoff)) {
            writer.pauseForReview();
            plugin.getSLF4JLogger().error("存在未复核资金，已暂停领地修改。用 /yd admin database payments 核对外部经济账本，勿重复付款。");
        }
    }

    /// 每分钟一次的定时处理：到期的成员、租约、挂牌、申请，维护费和不活跃领地。
    /// 上一轮还没有处理完时跳过，例如很多领地的维护费同时到期。
    private void sweep() {
        var thresholds = settings.advanced().monitoring();
        int queued = writer.queueLength();
        long millis = writer.lastCommit().toMillis();
        boolean warning = queued >= thresholds.queueWarning() || millis >= thresholds.slowCommitMillis();
        if (warning != overloaded) {
            overloaded = warning;
            if (warning) { plugin.getSLF4JLogger().warn("领地写入延迟告警：队列 {}，上次提交 {} ms", queued, millis); }
            else { plugin.getSLF4JLogger().info("领地写入延迟恢复正常"); }
        }
        queueUpdateCheck(Trigger.SCHEDULED);
        schedulers.io("检查未结算流水", () -> {
            try { checkSettlement(Instant.now().minusSeconds(300)); }
            catch (StoreException failure) {
                writer.pauseForReview();
                plugin.getSLF4JLogger().error("数据库不可用，保留当前保护快照并暂停领地修改。请检查连接后重启。", failure);
            }
        });
        if (settings.storage().database().type() == Dialect.SQLITE && settings.backup().enabled()) {
            var policy = settings.backup();
            schedulers.io("定时备份", () -> {
                String created;
                try {
                    created = backups.scheduled(policy, java.time.LocalDateTime.now(policy.zone()));
                    if (!created.isEmpty()) { backupFailed = false; }
                } catch (IOException | StoreException | RuntimeException error) {
                    backupFailed = true;
                    throw error;
                }
                if (policy.notifySuccess() && !created.isEmpty()) { plugin.getSLF4JLogger().info("SQLite 自动备份完成：{}", created); }
            });
        }
        if (writer.settlementPaused()) { return; }
        if (!sweeping.isDone()) {
            return;
        }
        Instant now = Instant.now();
        sweeping = writer.inBackground(() -> CompletableFuture.allOf(service.expireMembers(), services.rentals().sweep(now),
                services.sales().sweep(now), services.upkeep().sweep(now), services.inactivity().sweep(now, sessions::lastSeen),
                services.mail().sweep(now)));
    }

    private void scheduleUpdates() {
        var policy = updates.status().policy();
        if (policy.enabled()) {
            schedulers.asyncLater(Duration.ofSeconds(policy.startupDelaySeconds()), () -> queueUpdateCheck(Trigger.SCHEDULED));
        }
    }

    private void queueUpdateCheck(Trigger trigger) {
        if (!updates.due(trigger) || !updateQueued.compareAndSet(false, true)) { return; }
        schedulers.io("检查发行版", () -> {
            try {
                checkUpdates(trigger, null);
            } catch (IOException failure) {
                reportUpdateChange();
                plugin.getSLF4JLogger().debug("检查发行版失败", failure);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                reportUpdateChange();
            } finally {
                updateQueued.set(false);
            }
        });
    }

    private void reportUpdateChange() {
        if (!plugin.isEnabled()) { return; }
        updates.consoleChange().ifPresent(state -> {
            String message = ReleaseMessages.console(messages, state);
            if (state.problem() == null) { plugin.getSLF4JLogger().info("{}", message); }
            else { plugin.getSLF4JLogger().warn("{}", message); }
        });
    }

    public void checkUpdates(CommandSender requester) throws IOException, InterruptedException {
        checkUpdates(Trigger.MANUAL, requester);
    }

    private void checkUpdates(Trigger trigger, @Nullable CommandSender requester) throws IOException, InterruptedException {
        var result = updates.check(trigger);
        if (result.failures() == 0) { reportUpdateChange(); }
        if (!result.policy().enabled() || result.available().isEmpty() || result.failures() > 0 || !plugin.isEnabled()) { return; }
        if (requester instanceof Player player) { updates.notification(player.getUniqueId().toString(), false); }
        else if (requester instanceof org.bukkit.command.ConsoleCommandSender) { updates.notification("console", true); }
        Bukkit.getGlobalRegionScheduler().execute(plugin, () -> {
            if (result != updates.status()) { return; }
            updates.notification("console", true).ifPresent(release ->
                    ReleaseMessages.announce(messages, Bukkit.getConsoleSender(), updates, release));
            if (result.policy().notifyAdmins()) {
                Bukkit.getOnlinePlayers().forEach(player -> schedulers.entity(player, () -> notifyUpdate(player)));
            }
        });
    }

    private void notifyUpdate(Player player) {
        if (!player.hasPermission(Permissions.ADMIN)) { return; }
        updates.notification(player.getUniqueId().toString(), false).ifPresent(release -> ReleaseMessages.announce(messages, player, updates, release));
    }

    /// 删除过期的历史记录。群组里的服务器共用一张表，谁先删都一样。
    private void purgeHistory() {
        schedulers.io("整理审计日志", journal::maintain);
        var retention = settings.advanced().history();
        if (retention.retentionDays() > 0 || retention.paymentDays() > 0 || retention.contractDays() > 0) {
            Instant now = Instant.now();
            schedulers.io("清理历史记录", () -> history.purge(cutoff(now, retention.retentionDays()),
                    cutoff(now, retention.paymentDays()), cutoff(now, retention.contractDays()), retention.batchSize()));
        }
    }

    private static @Nullable Instant cutoff(Instant now, int days) {
        return days == 0 ? null : now.minus(Duration.ofDays(days));
    }

    /// 经济插件可能比本插件晚注册服务。
    @EventHandler
    void onServiceRegister(ServiceRegisterEvent event) {
        treasury.refresh(true);
    }

    @EventHandler
    void onServiceUnregister(ServiceUnregisterEvent event) {
        treasury.refresh(true);
    }

    /// 上线后稍等片刻再提醒，避免被进服消息淹没；同时处理不活跃状态。
    @EventHandler
    void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        services.inactivity().returned(player.getUniqueId());
        schedulers.entityLater(player, 40, () -> {
            if (player.hasPermission(Permissions.ADMIN)) {
                if (updates.due(Trigger.ADMIN_JOIN)) { queueUpdateCheck(Trigger.ADMIN_JOIN); }
                else { notifyUpdate(player); }
                broken.forEach(problem -> messages.send(player, text("admin.config_broken", arg("reason", String.valueOf(problem.getMessage())))));
            }
            int pending = writer.mailbox().attention(player.getUniqueId()).size();
            if (pending > 0) {
                messages.send(player, text("inbox.pending", arg("count", pending)).append(Component.space())
                        .append(text("button.inbox").clickEvent(ClickEvent.runCommand("/yd inbox"))));
            }
        });
    }

    public cn.chlchun.yiyundomain.core.rules.AccessLimits accessLimits(UUID owner) {
        var policy = access;
        return settings.tier(sessions.tier(owner)).access().restrict(policy.permanent(), policy.grantMinutes());
    }

    private void applyPolicies() {
        Settings current = settings;
        service.policies(current.policies(name -> {
            World world = Bukkit.getWorld(name);
            return world == null ? null : world.getUID();
        }, owner -> current.tier(sessions.tier(owner))));
        services.roles().quotas(this::accessLimits);
        services.templates().quotas(owner -> accessLimits(owner).templates());
        services.rentals().defaultTenant(current.roles().tenant().rules());
        service.notifyOwners(settings.main().admin().notifyOwner());
        service.allowMapHide(settings.maps().display().allowHide()
                || settings.maps().privacy().mode() == cn.chlchun.yiyundomain.paper.config.MapConfig.Visibility.PRIVATE);
    }

    /// 玩家的限额档案。没有启用的维度见 [Tier]。
    public Tier tier(Player player) {
        return settings.tier(player::hasPermission);
    }

    public LimitProfile limits(Player player) {
        return extensions.applyQuota(player.getUniqueId(), player.getWorld().getUID(),
                tier(player).limits(player.getWorld().getName()).plus(writer.mailbox().quota(player.getUniqueId())));
    }

    /// 领地所在世界的限额：成员数等上限按领地的主人计算，主人不在线时用上次在线时的档案。
    public LimitProfile limits(Domain domain) {
        return limits(domain.owner(), domain.world());
    }

    /// 一名玩家在某个世界的限额。不在线时用上次在线时的档案。
    public LimitProfile limits(UUID owner, UUID world) {
        return limits(owner, world, tier(owner));
    }

    public LimitProfile limits(UUID owner, UUID world, Tier tier) {
        String name = network.worldName(world);
        return extensions.applyQuota(owner, world, tier.limits(name == null ? "" : name).plus(writer.mailbox().quota(owner)));
    }

    public Tier tier(UUID owner) {
        Player online = Bukkit.getPlayer(owner);
        return online != null && Bukkit.isOwnedByCurrentRegion(online) ? settings.tier(online::hasPermission) : settings.tier(sessions.tier(owner));
    }

    void stop() {
        ready = false;
        metrics.close();
        flight.stop();
        ui.closeAll();
        placeholders.forEach(Runnable::run);
        sessions.closeAll();
        extensions.stop();
        maps.close();
        try {
            if (!writer.stop(SHUTDOWN_TIMEOUT)) {
                plugin.getSLF4JLogger().error("写队列没有在限定时间内排空，剩余 {} 个修改可能丢失", writer.queueLength());
            }
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
        network.stop();
        schedulers.stop(SHUTDOWN_TIMEOUT);
        database.close();
        messages.unload();
    }

    private void listen(Listener listener) {
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
    }

    /// 重新加载全部配置。有错误时抛出，旧配置继续生效。在 IO 线程上调用。
    ///
    /// @return 新配置在写线程上生效后完成；写队列已满时为 `false`
    public CompletableFuture<Boolean> reload() throws ConfigException, IOException {
        ConfigFiles files = new ConfigFiles(plugin.getDataPath(), plugin.getClass().getClassLoader());
        Settings loaded = Settings.load(files, settings.flags()::withOverrides);
        if (!settings.flags().sameDefinitions(loaded.flags())) {
            throw new ConfigException("rules/flags/", "custom", "增删自定义权限或改变其种类需要重启服务器");
        }
        settings.storage().requireUnchanged(loaded.storage());
        settings.advanced().requireSameModules(loaded.advanced());
        var loadedAccess = cn.chlchun.yiyundomain.paper.session.AccessSettings.load(files);
        UiConfig loadedUi = UiConfig.load(files);
        var language = Messages.prepare(loaded.language(), files, null);
        saveCopy(plugin, files);
        broken = List.of();
        reportWarnings(plugin, files.warnings());
        warnings = files.warnings();
        return writer.reconfigure(snapshot -> {
            DomainSnapshot updated = snapshot.reconfigure(loaded.flags(), loaded.defaultRules(), worldRules(loaded), loaded.roles().stock());
            service.rules(rules(loaded));
            cn.chlchun.yiyundomain.paper.border.Paint.configure(loaded.borders());
            settings = loaded;
            access = loadedAccess;
            configuration = files.snapshot();
            services.roles().identities(loadedAccess.identities());
            applyPolicies();
            messages.apply(language);
            ui.config(loadedUi);
            return updated;
        }).thenApply(applied -> {
            if (applied) {
                schedulers.io("整理审计日志", journal::maintain);
                if (updates.configure(loaded.updates())) { scheduleUpdates(); }
                maps.configure(loaded.maps());
                Bukkit.getGlobalRegionScheduler().execute(plugin, () -> {
                    metrics.configure(settings.main().bstats().enabled());
                    mapPlugins.configure(settings.maps());
                });
                extensions.events().reloaded();
                flight.refreshAll();
            }
            return applied;
        });
    }

    /// 最近一次重新加载时看不懂、已经忽略的内容。
    public List<String> warnings() {
        return warnings;
    }

    /// 世界名写错时不会报错，所以说一声。有的世界会晚一点才加载。
    @EventHandler
    void onServerLoad(ServerLoadEvent event) {
        List<String> missing = java.util.stream.Stream.concat(settings.worlds().keySet().stream(),
                        settings.economy().resolver().worlds().keySet().stream())
                .distinct().filter(name -> Bukkit.getWorld(name) == null).sorted().toList();
        if (!missing.isEmpty()) {
            plugin.getSLF4JLogger().warn("rules/worlds/ 或 economy.yml 里写了 {}，但现在没有这个世界。请检查名字，之后才加载的世界不用管。现在有：{}",
                    String.join("、", missing), Bukkit.getWorlds().stream().map(World::getName).collect(Collectors.joining("、")));
        }
    }

    private static Map<UUID, WorldRules> worldRules(Settings settings) {
        Map<UUID, WorldRules> rules = new HashMap<>();
        Map<String, WorldRules> named = settings.worldRules();
        for (World world : Bukkit.getWorlds()) {
            WorldRules configured = named.get(world.getName());
            if (configured != null) {
                rules.put(world.getUID(), configured);
            }
        }
        return rules;
    }

    @EventHandler
    void onWorldLoad(WorldLoadEvent event) {
        service.rules(rules(settings));
        applyPolicies();
        network.registerWorlds();
        writer.reconfigure(snapshot -> snapshot.reconfigure(settings.flags(), settings.defaultRules(), worldRules(settings), settings.roles().stock()))
                .thenAccept(applied -> { if (applied) { maps.reset(); flight.refreshAll(); } });
    }

    /// 重新加载之后说什么：有看不懂的内容时一起说，否则写错了名字也不知道为什么没有生效。
    public Component reloaded() {
        List<String> found = warnings;
        return found.isEmpty() ? text("admin.reloaded")
                : text("admin.reloaded_warnings", arg("count", found.size()), arg("list", String.join("\n", found)));
    }

    /// 在后台重新加载全部配置，在玩家线程上报告结果。
    public void reload(Player player, Consumer<Component> done, Consumer<Component> failed) {
        schedulers.io("重新加载配置", () -> {
            try {
                reload().thenAccept(applied -> schedulers.entity(player, () -> {
                    if (applied) {
                        done.accept(reloaded());
                    } else {
                        failed.accept(text("failure.busy"));
                    }
                }));
            } catch (ConfigException | IOException e) {
                plugin.getSLF4JLogger().warn("配置有误，继续使用旧配置：{}", e.getMessage());
                schedulers.entity(player, () -> failed.accept(text("admin.reload_failed", arg("reason", String.valueOf(e.getMessage())))));
            }
        });
    }

    /// 只重新加载界面布局。
    public void reloadUi() throws ConfigException {
        ConfigFiles files = new ConfigFiles(plugin.getDataPath(), plugin.getClass().getClassLoader());
        ui.config(UiConfig.load(files));
        refreshTexts(files, "ui/");
        reportWarnings(plugin, files.warnings());
        warnings = files.warnings();
    }

    /// 写出一个页面的布局文件，让服主修改。
    ///
    /// @return 写出的文件，已经有的不会覆盖
    public List<String> exportPage(String page, boolean chest, boolean dialog) throws ConfigException {
        return UiConfig.export(new ConfigFiles(plugin.getDataPath(), plugin.getClass().getClassLoader()), page, chest, dialog);
    }

    private DomainRules rules(Settings settings) {
        Map<UUID, Boolean> enabled = new HashMap<>();
        for (World world : Bukkit.getWorlds()) {
            enabled.put(world.getUID(), settings.claimEnabled(world.getName()));
        }
        var safety = settings.advanced().safety();
        return new DomainRules(settings.names(),
                settings.advanced().protection().spawnProtection() ? new VanillaSpawnArea() : (_, _) -> null,
                extensions.constraints(), settings.advanced().safety().maxClaimChunks(), settings.advanced().safety().maxNestingDepth(),
                world -> enabled.getOrDefault(world, settings.claimEnabled("")),
                new RegionPolicy(safety.maxRegions(), safety.maxChildRegions(),
                        safety.maxOwnerRegions(), safety.connectivity(), safety.maxGap()));
    }

    /// 修改完成后回应发起者：成功时执行 `success`，失败时说明原因。玩家的回应在玩家线程上执行。
    public <T> void respond(CommandSender receiver, CompletableFuture<Result<T, List<Failure>>> future,
                            Consumer<T> success) {
        respond(receiver, future, success, message -> messages.fail(receiver, message));
    }

    /// @param failure 怎样显示失败原因
    public <T> void respond(CommandSender receiver, CompletableFuture<Result<T, List<Failure>>> future,
                            Consumer<T> success, Consumer<Component> failure) {
        future.whenComplete((result, error) -> {
            Runnable reply = () -> {
                if (error != null) {
                    plugin.getSLF4JLogger().error("修改领地时出错", error);
                    failure.accept(text("failure.internal"));
                } else if (result.isOk()) {
                    success.accept(result.value());
                } else {
                    failure.accept(failures(result.error()));
                }
            };
            if (receiver instanceof Player player) {
                schedulers.entity(player, reply);
            } else {
                reply.run();
            }
        });
    }

    /// 失败原因，金额按经济插件的格式写。
    public Component failures(List<Failure> failures) {
        return Texts.failures(snapshot(), failures, this::money);
    }

    /// 按经济插件的格式显示金额。
    public Component money(Money amount) {
        return money(amount.amount());
    }

    public Component money(BigDecimal amount) {
        return text("format.money", arg("formatted", treasury.format(amount)), arg("amount", amount.stripTrailingZeros().toPlainString()));
    }

    public Network network() {
        return network;
    }

    /// 领地的修改历史。
    public HistoryStore history() {
        return history;
    }

    public Database database() {
        return database;
    }

    public cn.chlchun.yiyundomain.paper.admin.BackupArchive backups() { return backups; }

    public cn.chlchun.yiyundomain.paper.admin.OperationsJournal journal() { return journal; }


    public boolean ready() { return ready; }
    public boolean backupFailed() { return backupFailed; }
    public int fallbackCount() { return broken.size(); }

    public String health() {
        if (settings.advanced().protection().observeOnly()) { return "OBSERVE_ONLY"; }
        if (writer.settlementPaused()) { return "READ_ONLY"; }
        var node = network.node();
        return overloaded || backupFailed || !broken.isEmpty() || node != null && !node.isConnected() ? "DEGRADED" : "RUNNING";
    }

    public void beforeBulkWrite() throws IOException, StoreException {
        if (writer.settlementPaused()) { throw new IOException("只读保护中"); }
        if (settings.storage().database().type() == Dialect.SQLITE) {
            String name = backups.create(settings.backup(), java.time.LocalDate.now(), false);
            journal.record("system", "backup.before-write", name);
        }
        if (writer.settlementPaused()) { throw new IOException("备份期间已进入只读保护"); }
    }

    public boolean economyAvailable() { return treasury.available(); }

    public ReleaseCheck updates() { return updates; }

    public JsonTransfer transfer() {
        return transfer;
    }

    public AdminDomainCommand adminCommands() {
        return adminCommands;
    }

    public CraftEngineBridge craftEngine() {
        return craftEngine;
    }

    public ImportCoordinator imports() {
        return imports;
    }

    public FlagMaintenance flagMaintenance() { return flagMaintenance; }

    public Services services() {
        return services;
    }

    public FlightManager flight() { return flight; }

    public Greeter greeter() {
        return greeter;
    }

    public Borders borders() {
        return borders;
    }

    public Signs signs() {
        return signs;
    }

    public Teleports teleports() {
        return teleports;
    }

    public Extensions extensions() {
        return extensions;
    }

    public cn.chlchun.yiyundomain.paper.map.MapService maps() { return maps; }

    /// 本体已经占用的子命令名。
    public Set<String> reservedCommands() {
        return Set.of("addon");
    }

    public Ui ui() {
        return ui;
    }

    public JavaPlugin plugin() {
        return plugin;
    }

    public Settings settings() {
        return settings;
    }

    public Schedulers schedulers() {
        return schedulers;
    }

    public Messages messages() {
        return messages;
    }

    public DomainService service() {
        return service;
    }

    public DomainWriter writer() {
        return writer;
    }

    public DomainSnapshot snapshot() {
        return writer.snapshot();
    }

    /// 在世界里怎么称呼领地。
    public Titles titles() {
        return new Titles(snapshot(), names);
    }

    /// 给这名玩家看的进出提示。
    public Greetings greetings(Player player) {
        return new Greetings(titles(), player.getUniqueId(), player.getName(), text -> messages.render(player, text));
    }

    public PlayerNames names() {
        return names;
    }

    public Sessions sessions() {
        return sessions;
    }

    public Guard guard() {
        return guard;
    }

    public Wand wand() {
        return wand;
    }

    public Editor editor() {
        return editor;
    }
}
