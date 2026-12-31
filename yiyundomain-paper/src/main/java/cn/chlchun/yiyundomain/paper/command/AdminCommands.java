/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;
import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Quota;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.Ticket;
import cn.chlchun.yiyundomain.core.permission.Decision;
import cn.chlchun.yiyundomain.core.query.DomainSearch;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.RelocationService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.transfer.RecordImport;
import cn.chlchun.yiyundomain.network.NetworkNode;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.admin.AdminChange;
import cn.chlchun.yiyundomain.paper.admin.Bulk;
import cn.chlchun.yiyundomain.paper.admin.JsonTransfer;
import cn.chlchun.yiyundomain.paper.command.DomainCommands.Call;
import cn.chlchun.yiyundomain.paper.network.Network;
import cn.chlchun.yiyundomain.paper.protection.Guard;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.page.ManagePage;
import cn.chlchun.yiyundomain.storage.StorageDiagnostics;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// `/yd admin` 下的跨服管理、批量操作、运维和诊断命令。
final class AdminCommands {

    private static final int MAX_LINES = 20;
    private static final int BULK_WINDOW = 32;
    private static final int REMOTE_BULK_WINDOW = 4;

    private final DomainCommands commands;
    private record ImportPreview(Actor actor, String file, JsonTransfer.Loaded loaded, RecordImport.Checked checked, Instant expires) { }
    private final java.util.concurrent.atomic.AtomicReference<ImportPreview> jsonPreview = new java.util.concurrent.atomic.AtomicReference<>();
    private record BulkPreview(Actor actor, String command, Map<cn.chlchun.yiyundomain.api.domain.DomainId, Long> targets, Instant expires) { }
    private final java.util.concurrent.atomic.AtomicReference<BulkPreview> bulkPreview = new java.util.concurrent.atomic.AtomicReference<>();

    AdminCommands(DomainCommands commands) {
        this.commands = commands;
    }

    void addTo(LiteralArgumentBuilder<CommandSourceStack> admin) {
        new OperationsCommands(commands).addTo(admin);
        admin.then(domain()).then(search()).then(servers()).then(quota()).then(LimitCommands.root(commands)).then(bulk()).then(migrate()).then(decommission())
                .then(EconomyCommands.root(commands)).then(check()).then(export()).then(database())
                .then(literal("inspect").requires(source -> source.getSender().hasPermission(Permissions.ADMIN))
                        .then(commands.playerArgument().executes(commands.run((call, context) ->
                                inspect(call, DomainCommands.string(context, "player"))))))
                .then(literal("flight").requires(source -> source.getSender().hasPermission(Permissions.ADMIN))
                        .then(commands.playerArgument().executes(commands.run((call, context) ->
                                flight(call, DomainCommands.string(context, "player"))))))
                .then(literal("performance").requires(source -> source.getSender().hasPermission(Permissions.ADMIN))
                        .executes(commands.run((call, _) -> debug(call)))
                        .then(literal("database").executes(commands.run((call, _) -> diagnose(call, 0, false))))
                        .then(literal("protection").executes(commands.run((call, _) -> protectionPerformance(call))))
                        .then(literal("network").executes(commands.run((call, _) -> networkPerformance(call))))
                        .then(literal("border").executes(commands.run((call, _) -> borderPerformance(call)))
                                .then(argument("player", StringArgumentType.word()).executes(commands.run((call, context) ->
                                        borderPlayer(call, DomainCommands.string(context, "player")))))))
                .then(literal("reconcile").executes(commands.run((call, _) -> reconcile(call))))
                .then(literal("backup").requires(DomainCommands.permission(Permissions.ADMIN)).executes(commands.run((call, _) -> backup(call))));
    }

    /// 能管理全网，或者没有加入群组服。
    private static boolean isNetworkAdmin(Call call) {
        return call.sender().hasPermission(call.platform().network().isEnabled() ? Permissions.ADMIN_NETWORK : Permissions.ADMIN);
    }

    static boolean requireNetworkAdmin(Call call) {
        if (!isNetworkAdmin(call)) {
            call.send("admin.network_only");
            return false;
        }
        return true;
    }

    // ———————————————————————— 单块领地 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> domain() {
        return literal("domain").then(argument("line", StringArgumentType.greedyString()).suggests((context, builder) -> {
            YiyunDomainPlatform platform = commands.platform();
            if (platform != null) {
                CommandSender sender = context.getSource().getSender();
                String typed = builder.getRemaining();
                SuggestionsBuilder word = builder.createOffset(builder.getStart() + typed.lastIndexOf(' ') + 1);
                String prefix = word.getRemaining().toLowerCase(Locale.ROOT);
                List<String> options = new ArrayList<>(platform.adminCommands().suggest(typed,
                        domain -> Permissions.administers(platform, sender, domain)));
                if (typed.split("\\s+", -1).length == 2 && sender instanceof Player) {
                    options.addAll(List.of("open", "tp", "edit"));
                }
                options.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(prefix))
                        .limit(DomainCommands.MAX_SUGGESTIONS).forEach(word::suggest);
                return word.buildFuture();
            }
            return builder.buildFuture();
        }).executes(commands.run((call, context) -> {
            String line = DomainCommands.string(context, "line");
            List<String> tokens = CommandInput.split(line);
            Predicate<Domain> allowed = domain -> Permissions.administers(call.platform(), call.sender(), domain);
            if (tokens.size() == 2 && call.sender() instanceof Player player && List.of("open", "tp", "edit").contains(tokens.get(1))) {
                Domain domain = call.domain(tokens.getFirst());
                if (domain != null) {
                    visit(call, player, domain, tokens.get(1), allowed.test(domain));
                }
                return;
            }
            call.platform().adminCommands().run(call.actor(), line, allowed, text -> call.messages().line(call.sender(), text));
        })));
    }

    /// 需要到场的操作。
    private static void visit(Call call, Player player, Domain domain, String operation, boolean allowed) {
        if (!allowed) {
            call.send("admin.not_yours", arg("domain", Texts.domain(domain)),
                    arg("server", call.platform().network().displayName(domain.server())));
        } else if (operation.equals("open")) {
            call.platform().ui().open(player, new ManagePage(domain.id()));
        } else if (operation.equals("edit") && !call.platform().network().isRemote(domain)) {
            if (call.platform().editor().begin(player, domain)) {
                call.platform().editor().panel(player);
            }
        } else {
            call.platform().teleports().start(player, domain, operation.equals("edit") ? Ticket.Action.RESIZE : Ticket.Action.NONE);
        }
    }

    // ———————————————————————— 查找 ————————————————————————

    private static DomainSearch.Directory directory(YiyunDomainPlatform platform) {
        return new DomainSearch.Directory() {
            @Override
            public String name(UUID player) {
                return platform.names().name(player);
            }

            @Override
            public @Nullable String world(UUID world) {
                return platform.network().worldName(world);
            }

            @Override
            public @Nullable Instant lastSeen(UUID player) {
                return platform.sessions().lastSeen(player);
            }
        };
    }

    /// 符合条件、并且执行者可以管理的领地；条件写错时已经说明，返回空。
    private static @Nullable List<Domain> find(Call call, String query, boolean everythingAllowed) {
        try {
            DomainSearch.Directory directory = directory(call.platform());
            DomainSearch search = DomainSearch.parse(query, directory, Instant.now());
            if (search.isEmpty() && !everythingAllowed) {
                call.send("admin.bulk_needs_filter");
                return null;
            }
            return call.snapshot().records().stream().map(DomainRecord::domain).filter(search::matches)
                    .filter(domain -> Permissions.administers(call.platform(), call.sender(), domain))
                    .sorted(DomainSearch.comparator(DomainSearch.Order.NAME, directory)).toList();
        } catch (DomainSearch.InvalidTermException e) {
            call.send("search.invalid", arg("term", e.term()));
            return null;
        }
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> query() {
        return argument("query", StringArgumentType.greedyString()).suggests(commands.suggest((platform, context) -> {
            String input = context.getInput();
            String word = input.substring(input.lastIndexOf(' ') + 1).toLowerCase(Locale.ROOT);
            if (word.startsWith("server:")) {
                return platform.network().peers().stream().map(peer -> "server:" + peer.id()).toList();
            }
            if (word.startsWith("world:")) {
                return platform.snapshot().records().stream().map(record -> platform.network().worldName(record.domain().world()))
                        .filter(Objects::nonNull).distinct().map(world -> "world:" + world).toList();
            }
            if (word.startsWith("owner:")) {
                return platform.names().startingWith(word.substring(6), DomainCommands.MAX_SUGGESTIONS).stream()
                        .map(name -> "owner:" + name).toList();
            }
            return word.startsWith("state:") ? List.of("state:active", "state:frozen", "state:archived") : DomainSearch.KEYS;
        }));
    }

    private static void list(Call call, List<Domain> domains) {
        domains.stream().limit(MAX_LINES).forEach(domain -> call.messages().line(call.sender(), text("admin.search_line",
                arg("domain", Texts.domain(domain)), arg("owner", call.platform().names().name(domain.owner())),
                arg("place", call.platform().network().displayName(domain.server()) + " · "
                        + Objects.requireNonNullElse(call.platform().network().worldName(domain.world()), "?")),
                arg("size", Texts.size(domain.shape())), arg("state", text("state." + domain.state().name().toLowerCase(Locale.ROOT))))
                .clickEvent(ClickEvent.runCommand("/yd admin domain " + domain.name() + (call.sender() instanceof Player ? " open" : "")))));
        if (domains.size() > MAX_LINES) {
            call.messages().line(call.sender(), text("admin.search_more", arg("count", domains.size() - MAX_LINES)));
        }
    }

    private LiteralArgumentBuilder<CommandSourceStack> search() {
        return literal("search").then(query().executes(commands.run((call, context) -> {
            List<Domain> found = find(call, DomainCommands.string(context, "query"), true);
            if (found != null) {
                call.send("admin.search", arg("count", found.size()));
                list(call, found);
            }
        })));
    }

    // ———————————————————————— 批量操作 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> bulk() {
        LiteralArgumentBuilder<CommandSourceStack> root = literal("bulk");
        for (AdminChange change : List.of(AdminChange.FREEZE, AdminChange.UNFREEZE, AdminChange.ARCHIVE, AdminChange.DELETE)) {
            bulk(root, change);
        }
        return root;
    }

    private static Actor admin(Call call) {
        return call.actor().withBypass();
    }

    /// 先列出受影响的领地，末尾加 `confirm` 才执行。
    private void bulk(LiteralArgumentBuilder<CommandSourceStack> root, AdminChange change) {
        String name = change.command();
        root.then(literal(name).then(query().executes(commands.run((call, context) -> {
            String input = DomainCommands.string(context, "query").trim();
            boolean confirmed = input.equals("confirm") || input.endsWith(" confirm");
            String query = confirmed ? input.substring(0, input.length() - "confirm".length()).trim() : input;
            List<Domain> found = find(call, query, false);
            if (found == null) {
                return;
            }
            List<Domain> targets = found.stream().filter(domain -> change.applies(call.snapshot(), domain))
                    .sorted(Comparator.comparingInt(Domain::depth)).toList();
            Actor operator = call.actor();
            confirmOrRun(call, targets, confirmed, "/yd admin bulk " + name + " " + query, text("admin.bulk." + name),
                    domain -> {
                        // 前面处理父领地时，子领地可能已经一起处理了。
                        Domain now = call.snapshot().domain(domain.id());
                        return now == null || !change.applies(call.snapshot(), now) ? CompletableFuture.completedFuture(Result.ok(domain))
                                : change.apply(call.platform(), operator, now);
                    });
        }))));
    }

    private CompletableFuture<Bulk.@Nullable Summary> confirmOrRun(Call call, List<Domain> targets, boolean confirmed, String command,
            Component what, Function<Domain, CompletableFuture<? extends Result<?, List<Failure>>>> action) {
        Actor operator = call.actor();
        var revisions = targets.stream().collect(Collectors.toUnmodifiableMap(Domain::id, Domain::version));
        if (!confirmed || targets.isEmpty()) {
            var plan = new BulkPreview(operator, command, revisions, Instant.now().plusSeconds(600));
            bulkPreview.set(plan);
            call.platform().schedulers().asyncLater(Duration.ofMinutes(10), () -> bulkPreview.compareAndSet(plan, null));
            call.send("admin.bulk_preview", arg("action", what), arg("count", targets.size()));
            list(call, targets);
            if (!targets.isEmpty()) {
                call.messages().line(call.sender(), text("admin.bulk_confirm", arg("command", command + " confirm")).append(Component.space())
                        .append(text("button.confirm").clickEvent(ClickEvent.suggestCommand(command + " confirm"))));
            }
            return CompletableFuture.completedFuture(null);
        }
        var pending = bulkPreview.get();
        if (pending == null || !pending.actor().equals(operator) || !pending.command().equals(command)
                || !pending.targets().equals(revisions) || !pending.expires().isAfter(Instant.now()) || !bulkPreview.compareAndSet(pending, null)) {
            call.send("ops.stale");
            return CompletableFuture.completedFuture(null);
        }
        call.send("admin.bulk_running", arg("action", what), arg("count", targets.size()));
        // 玩家的操作优先。转发给其他服务器的只同时发几个，不让那台服的玩家等。
        int window = targets.stream().allMatch(call.snapshot()::isLocal) ? BULK_WINDOW : REMOTE_BULK_WINDOW;
        DomainWriter writer = call.platform().writer();
        return call.platform().schedulers().query(() -> {
            call.platform().beforeBulkWrite();
            var latest = call.snapshot();
            for (Domain target : targets) {
                Domain current = latest.domain(target.id());
                if (current == null || current.version() != target.version()) { throw new IOException("备份期间领地发生变化，请重新预览"); }
            }
            return true;
        }).toCompletableFuture().handle((ready, error) -> {
            if (error != null) {
                call.platform().plugin().getSLF4JLogger().error("批量操作前备份失败", error);
                respond(call, () -> call.send("ops.failed", arg("error", "backup")));
                return CompletableFuture.<Bulk.Summary>completedFuture(null);
            }
            return Bulk.run(targets, window, domain -> writer.inBackground(() -> action.apply(domain)));
        }).thenCompose(Function.identity()).thenApply(summary -> {
            if (summary == null) { return null; }
            call.send("admin.bulk_done", arg("action", what), arg("count", summary.succeeded()), arg("failed", summary.failures().size()));
            summary.failures().entrySet().stream().limit(MAX_LINES).forEach(failure -> call.messages().line(call.sender(),
                    text("admin.bulk_failure", arg("domain", Texts.domain(failure.getKey())),
                            arg("reason", call.platform().failures(failure.getValue())))));
            return summary;
        });
    }

    // ———————————————————————— 服务器 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> servers() {
        return literal("servers").executes(commands.run((call, _) -> {
            Network network = call.platform().network();
            if (!network.isEnabled()) {
                call.send("admin.no_network");
                return;
            }
            Map<ServerId, Long> counts = call.snapshot().records().stream()
                    .collect(Collectors.groupingBy(record -> record.domain().server(), Collectors.counting()));
            call.send("admin.servers", arg("count", network.peers().size()));
            for (Peer peer : network.peers()) {
                call.messages().line(call.sender(), text("admin.server_line", arg("server", peer.displayName()), arg("id", peer.id()),
                        arg("state", text(!peer.online() ? "ui.servers.offline" : peer.self() ? "ui.servers.self"
                                : peer.connected() ? "ui.servers.up" : "ui.servers.degraded")),
                        arg("domains", counts.getOrDefault(peer.id(), 0L)),
                        arg("seen", peer.lastSeen() == null ? text("ui.servers.stopped") : Texts.relative(peer.lastSeen(), Instant.now()))));
            }
        }));
    }

    private static void reconcile(Call call) {
        NetworkNode node = call.platform().network().node();
        if (node == null) {
            call.send("admin.no_network");
            return;
        }
        node.reconcile().thenAccept(count -> respond(call,
                () -> call.send(count < 0 ? "failure.storage" : "admin.reconciled", arg("count", count))));
    }

    /// 把领地从另一台服务器（或旧的标识）迁到本服，在世界搬过来之后执行。
    private LiteralArgumentBuilder<CommandSourceStack> migrate() {
        return literal("migrate").then(argument("arguments", StringArgumentType.greedyString())
                .suggests(commands.suggest((platform, _) -> platform.snapshot().records().stream()
                        .filter(record -> platform.network().isRemote(record.domain())).map(record -> record.domain().server().value())
                        .distinct().toList()))
                .executes(commands.run((call, context) -> {
                    List<String> tokens = new ArrayList<>(CommandInput.split(DomainCommands.string(context, "arguments")));
                    boolean confirmed = tokens.size() > 1 && tokens.getLast().equals("confirm");
                    if (confirmed) {
                        tokens.removeLast();
                    }
                    if (requireNetworkAdmin(call)) {
                        migrate(call, tokens, confirmed);
                    }
                })));
    }

    /// @param tokens `<来源服务器> [来源世界] [本服世界]`；不写世界时迁移所有在本服也存在的世界
    private void migrate(Call call, List<String> tokens, boolean confirmed) {
        YiyunDomainPlatform platform = call.platform();
        ServerId self = platform.settings().server();
        ServerId source = new ServerId(tokens.getFirst().replaceAll("[^A-Za-z0-9_.-]", "_"));
        if (!platform.network().isEnabled() || source.equals(self) || tokens.size() > 3) {
            call.send(platform.network().isEnabled() ? "admin.migrate_usage" : "admin.no_network");
            return;
        }
        Map<UUID, UUID> worlds = new HashMap<>();
        for (UUID world : call.snapshot().records().stream().map(DomainRecord::domain).filter(domain -> domain.server().equals(source))
                .map(Domain::world).collect(Collectors.toSet())) {
            String name = platform.network().worldName(world);
            boolean chosen = tokens.size() == 1 || tokens.get(1).equals(name) || tokens.get(1).equals(world.toString());
            World local = tokens.size() == 3 ? Bukkit.getWorld(tokens.get(2)) : Bukkit.getWorld(world) != null ? Bukkit.getWorld(world)
                    : name == null ? null : Bukkit.getWorld(name);
            if (chosen && local != null) {
                worlds.put(world, local.getUID());
            } else if (chosen) {
                call.send("admin.migrate_no_world", arg("world", name == null ? world : name));
            }
        }
        List<Domain> roots = worlds.keySet().stream().flatMap(world -> RelocationService.roots(call.snapshot(), source, world).stream()).toList();
        Actor operator = admin(call);
        confirmOrRun(call, roots, confirmed, "/yd admin migrate " + String.join(" ", tokens), text("admin.bulk.migrate"),
                root -> platform.services().relocation().relocate(operator, List.of(root.id()), self,
                        Objects.requireNonNull(worlds.get(root.world()))));
    }

    /// 归档一台不再使用的服务器的全部领地，并删除它的登记。
    private LiteralArgumentBuilder<CommandSourceStack> decommission() {
        return literal("decommission").then(argument("server", StringArgumentType.word())
                .suggests(commands.suggest((platform, _) -> platform.network().peers().stream().filter(peer -> !peer.online())
                        .map(peer -> peer.id().value()).toList()))
                .executes(commands.run((call, context) -> decommission(call, DomainCommands.string(context, "server"), false)))
                .then(literal("confirm").executes(commands.run((call, context) ->
                        decommission(call, DomainCommands.string(context, "server"), true)))));
    }

    private void decommission(Call call, String name, boolean confirmed) {
        Network network = call.platform().network();
        NetworkNode node = network.node();
        if (!requireNetworkAdmin(call)) {
            return;
        }
        if (node == null) {
            call.send("admin.no_network");
            return;
        }
        ServerId server = new ServerId(name);
        if (network.isOnline(server)) {
            call.send("admin.decommission_online", arg("server", network.displayName(server)));
            return;
        }
        List<Domain> domains = call.snapshot().records().stream().map(DomainRecord::domain).filter(domain -> domain.server().equals(server))
                .filter(domain -> domain.state().isInWorld()).sorted(Comparator.comparingInt(Domain::depth)).toList();
        if (domains.isEmpty() && confirmed) {
            node.forget(server);
            call.send("admin.decommissioned", arg("server", name));
            return;
        }
        if (domains.isEmpty()) {
            call.messages().send(call.sender(), text("admin.decommission_empty", arg("server", name)).append(Component.space())
                    .append(text("button.confirm").clickEvent(ClickEvent.suggestCommand("/yd admin decommission " + name + " confirm"))));
            return;
        }
        Actor operator = call.actor();
        confirmOrRun(call, domains, confirmed, "/yd admin decommission " + name, text("admin.bulk.archive"), domain -> {
            Domain now = call.snapshot().domain(domain.id());
            return now == null || !AdminChange.ARCHIVE.applies(call.snapshot(), now) ? CompletableFuture.completedFuture(Result.ok(domain))
                    : AdminChange.ARCHIVE.apply(call.platform(), operator, now);
        }).thenAccept(summary -> {
            if (summary != null && summary.failures().isEmpty()) {
                node.forget(server);
                call.send("admin.decommissioned", arg("server", name));
            }
        });
    }

    // ———————————————————————— 额度 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> quota() {
        return literal("quota").then(commands.playerArgument().executes(commands.run((call, context) -> {
            UUID player = call.target(DomainCommands.string(context, "player"));
            if (player != null) {
                showQuota(call, player);
            }
        })).then(argument("domains", IntegerArgumentType.integer(-1_000_000, 1_000_000))
                .then(argument("area", LongArgumentType.longArg(-1_000_000_000_000L, 1_000_000_000_000L)).executes(commands.run((call, context) -> {
                    UUID player = requireNetworkAdmin(call) ? call.target(DomainCommands.string(context, "player")) : null;
                    if (player != null) {
                        call.platform().respond(call.sender(), call.platform().service().setQuota(admin(call), new Quota(player,
                                IntegerArgumentType.getInteger(context, "domains"), LongArgumentType.getLong(context, "area"))),
                                _ -> showQuota(call, player));
                    }
                })))));
    }

    private static void showQuota(Call call, UUID player) {
        Quota quota = call.platform().writer().mailbox().quota(player);
        List<Domain> owned = call.snapshot().ownedBy(player);
        call.send("admin.quota", arg("player", call.platform().names().name(player)), arg("domains", signed(quota.domains())),
                arg("area", signed(quota.area())), arg("owned", owned.size()),
                arg("used", owned.stream().filter(domain -> domain.isTopLevel() && domain.state().isInWorld())
                        .mapToLong(domain -> domain.shape().footprintArea()).sum()));
    }

    private static String signed(long value) {
        return value > 0 ? "+" + value : String.valueOf(value);
    }

    // ———————————————————————— 诊断 ————————————————————————

    /// 在执行者的位置上，说明一名玩家对每个 flag 的判定和依据。
    private LiteralArgumentBuilder<CommandSourceStack> check() {
        return literal("check").then(commands.playerArgument().executes(commands.runPlayerContext((call, player, context) -> {
            UUID target = call.target(DomainCommands.string(context, "player"));
            if (target == null) {
                return;
            }
            Location at = player.getLocation();
            UUID world = player.getWorld().getUID();
            DomainSnapshot snapshot = call.snapshot();
            FlagTable flags = snapshot.flags();
            call.send("admin.check", arg("player", call.platform().names().name(target)),
                    arg("place", at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ()),
                    arg("bypass", text(call.platform().sessions().isBypassing(target) ? "value.yes" : "value.no")));
            for (FlagKey key : flags.keys()) {
                int id = flags.requireId(key);
                if (flags.isDisabled(id) || flags.isCategory(id)) {
                    continue;
                }
                Decision decision = flags.kind(id) == FlagKind.ENVIRONMENT
                        ? snapshot.explainEnvironment(world, at.getBlockX(), at.getBlockY(), at.getBlockZ(), key)
                        : snapshot.explainPrivilege(world, at.getBlockX(), at.getBlockY(), at.getBlockZ(), target, key);
                String name = call.platform().settings().flagMenus().names().get(key);
                Component label = name == null ? Texts.flag(key) : Component.text(name);
                if (flags.kind(id) != FlagKind.ENVIRONMENT && call.platform().sessions().bypass(target, snapshot, world,
                        at.getBlockX(), at.getBlockY(), at.getBlockZ(), id, false)) { label = label.append(Component.text(" [BYPASS]")); }
                call.messages().line(call.sender(), text("admin.check_line", arg("flag", label), arg("key", key.asString()),
                        arg("value", text(decision.allowed() ? "value.allow" : "value.deny")), arg("reason", Texts.reason(snapshot, decision))));
                decision.sources().forEach(source -> player.sendMessage(Component.text("  " + source)));
            }
        })));
    }

    private static void inspect(Call call, String name) {
        Player player = Bukkit.getPlayerExact(name);
        var session = player == null ? null : call.platform().sessions().find(player.getUniqueId());
        if (session == null) { call.send("admin.border_offline"); return; }
        var history = session.denials();
        if (history.isEmpty()) { call.send("admin.inspect_empty"); return; }
        for (var denial : history) {
            call.send("admin.inspect", arg("player", name), arg("seconds", Math.max(0, System.currentTimeMillis() - denial.time()) / 1000),
                arg("world", denial.world()), arg("east", denial.east()), arg("height", denial.height()), arg("south", denial.south()),
                arg("domain", denial.domain()), arg("key", denial.key()), arg("reason", denial.reason()), arg("observe", denial.observed()),
                arg("action", denial.action().isEmpty() ? "" : " · " + denial.action()));
        }
    }

    private static void flight(Call call, String name) {
        Player player = Bukkit.getPlayerExact(name);
        if (player == null) { call.send("admin.border_offline"); return; }
        var platform = call.platform();
        platform.schedulers().entity(player, () -> {
            Location at = player.getLocation();
            var decision = platform.flight().decision(player.getUniqueId(), at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
            var state = platform.flight().state(player);
            String domain = decision.domain().flatMap(platform.snapshot()::find).map(Domain::name).orElse("-");
            respond(call, () -> call.send("admin.flight", arg("player", name), arg("domain", domain), arg("policy", state.policy()),
                    arg("permit", decision.permission().allowed()), arg("permission_reason", decision.permission().reason()),
                    arg("grant", decision.grant().allowed()), arg("grant_reason", decision.grant().reason()),
                    arg("allowed", state.allowed()), arg("flying", state.flying()), arg("managed", state.managed()),
                    arg("providers", state.providers()), arg("protected", state.protectedFall())));
        }, () -> respond(call, () -> call.send("admin.border_offline")));
    }

    private static void borderPlayer(Call call, String name) {
        var player = org.bukkit.Bukkit.getPlayerExact(name);
        var session = player == null ? null : call.platform().sessions().find(player.getUniqueId());
        if (session == null) { call.send("admin.border_offline"); return; }
        var stats = session.overlay().diagnostics();
        call.send("admin.border_player", arg("player", name), arg("swaps", stats.swaps()), arg("created", stats.created()),
                arg("updated", stats.updated()), arg("removed", stats.removed()), arg("active", stats.active()),
                arg("retiring", stats.retiring()), arg("reason", stats.reason()));
    }

    private static void borderPerformance(Call call) {
        var stats = call.platform().borders().stats().report();
        call.send("admin.border_frames", arg("active", call.platform().sessions().activeBorders()), arg("frames", stats.frames()),
                arg("mean", stats.meanMicros()), arg("p99", stats.p99Micros()));
        call.send("admin.border_particles", arg("particles", stats.particles()), arg("fallback", stats.fallback()), arg("dropped", stats.dropped()));
        call.send("admin.border_rates", arg("particles", String.format(Locale.ROOT, "%.1f", stats.particleRate())),
                arg("packets", String.format(Locale.ROOT, "%.1f", stats.packetRate())));
        call.send("admin.border_entities", arg("created", stats.created()), arg("updated", stats.updated()), arg("removed", stats.removed()),
                arg("packets", stats.packets()), arg("bundles", stats.bundles()));
        call.send("admin.border_cache", arg("hits", stats.hits()), arg("rebuilt", stats.rebuilds()), arg("columns", stats.columns()), arg("reused", stats.reused()));
    }

    static void debug(Call call) {
        YiyunDomainPlatform platform = call.platform();
        DomainSnapshot snapshot = call.snapshot();
        call.send("admin.debug", arg("version", snapshot.version()), arg("domains", snapshot.size()),
                arg("queue", platform.writer().queueLength()), arg("flags", snapshot.flags().size()));
        protectionPerformance(call);
        if (platform.network().isEnabled()) { networkPerformance(call); }
    }

    private static void protectionPerformance(Call call) {
        var platform = call.platform();
        var snapshot = call.snapshot();
        Guard.Statistics statistics = platform.guard().statistics();
        call.messages().line(call.sender(), text("admin.debug_checks", arg("checks", statistics.checks()),
                arg("rate", String.format(Locale.ROOT, "%.1f", statistics.checksPerSecond())), arg("denied", statistics.denials())));
        call.messages().line(call.sender(), text("admin.debug_write", arg("millis", millis(platform.writer().lastCommit()))));
        for (World world : platform.plugin().getServer().getWorlds()) {
            var stats = snapshot.indexStats(world.getUID());
            call.messages().line(call.sender(), text("admin.debug_world", arg("world", world.getName()),
                    arg("pages", stats.pages()), arg("tiles", stats.tiles()), arg("bytes", stats.estimatedBytes())));
        }
    }

    private static void networkPerformance(Call call) {
        NetworkNode node = call.platform().network().node();
        if (node == null) { call.send("admin.no_network"); }
        else {
            call.messages().line(call.sender(), text("admin.debug_network", arg("transport", node.transportName()),
                    arg("state", text(node.isConnected() ? "ui.servers.up" : "ui.servers.degraded")), arg("millis", millis(node.lag())),
                    arg("received", node.receivedCount()), arg("rejected", node.rejectedCount())));
        }
    }

    private static String millis(Duration duration) {
        return String.format(Locale.ROOT, "%.1f", duration.toNanos() / 1_000_000.0);
    }

    // ———————————————————————— 备份与导出 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> database() {
        return literal("database")
                .executes(commands.run((call, _) -> diagnose(call, 0, false)))
                .then(literal("status").executes(commands.run((call, _) -> diagnose(call, 0, false))))
                .then(literal("analyze").executes(commands.run((call, _) -> analyze(call))))
                .then(literal("check").executes(commands.run((call, _) -> diagnose(call, 0, true))))
                .then(literal("payments").executes(commands.run((call, _) -> diagnose(call, 1, false)))
                        .then(argument("page", IntegerArgumentType.integer(1, Integer.MAX_VALUE / 10))
                                .executes(commands.run((call, context) -> diagnose(call, IntegerArgumentType.getInteger(context, "page"), false)))));
    }

    private static void analyze(Call call) {
        if (!requireNetworkAdmin(call)) { return; }
        YiyunDomainPlatform platform = call.platform();
        platform.schedulers().io("数据库容量分析", () -> {
            try {
                var stats = new StorageDiagnostics(platform.database()).analyze();
                respond(call, () -> {
                    call.send("admin.database.analyze", arg("domains", stats.domains()), arg("regions", stats.regions()),
                            arg("members", stats.members()), arg("bindings", stats.bindings()));
                    call.line("admin.database.records", arg("history", stats.history()), arg("bytes", stats.payloadBytes()),
                            arg("payments", stats.payments()), arg("invoices", stats.invoices()));
                    call.line("admin.database.queues", arg("unread", stats.unread()), arg("requests", stats.requests()), arg("outbox", stats.outbox()));
                });
            } catch (StoreException failure) {
                respond(call, () -> call.send("failure.storage"));
                throw failure;
            }
        });
    }

    static void diagnose(Call call, int page, boolean check) {
        if (!requireNetworkAdmin(call)) {
            return;
        }
        YiyunDomainPlatform platform = call.platform();
        StorageDiagnostics database = new StorageDiagnostics(platform.database());
        platform.schedulers().io("数据库诊断", () -> {
            try {
                if (page > 0) {
                    var lines = database.pending((page - 1) * 10, 10);
                    respond(call, () -> {
                        call.send("admin.database.payments", arg("page", page), arg("count", lines.size()));
                        for (var line : lines) {
                            call.line("admin.database.payment", arg("operation", line.operation()), arg("line", line.line()),
                                    arg("state", line.state()), arg("kind", line.kind()), arg("domain", line.domain()),
                                    arg("payer", Objects.toString(line.payer(), "-")), arg("payee", Objects.toString(line.payee(), "-")),
                                    arg("amount", line.amount().amount().toPlainString()), arg("fee", line.fee().amount().toPlainString()),
                                    arg("updated", line.updated()));
                        }
                    });
                } else if (check) {
                    var result = database.check();
                    respond(call, () -> call.send("admin.database.check", arg("hierarchy", result.hierarchyErrors()),
                            arg("listings", result.invalidListings()), arg("grants", result.invalidGrants()), arg("cursors", result.cursorErrors()),
                            arg("keys", result.foreignKeyErrors() < 0 ? "-" : result.foreignKeyErrors())));
                } else {
                    var status = database.status();
                    respond(call, () -> {
                        call.send("admin.database.status", arg("dialect", status.dialect()), arg("domains", status.domains()),
                                arg("members", status.members()), arg("history", status.history()), arg("pending", status.pending()),
                                arg("outbox", status.unpublished()));
                        if (status.databaseBytes() >= 0) {
                            call.line("admin.database.size", arg("bytes", status.databaseBytes()), arg("free", status.freeBytes()));
                        }
                        if (platform.writer().settlementPaused()) {
                            call.line("admin.database.paused");
                        }
                    });
                }
            } catch (StoreException failure) {
                respond(call, () -> call.send("failure.storage"));
                throw failure;
            }
        });
    }

    static void respond(Call call, Runnable response) {
        if (call.sender() instanceof Player player) {
            call.platform().schedulers().entity(player, response);
        } else {
            response.run();
        }
    }

    private static void backup(Call call) {
        if (!requireNetworkAdmin(call)) { return; }
        YiyunDomainPlatform platform = call.platform();
        platform.schedulers().io("备份数据库", () -> {
            try {
                Path directory = Files.createDirectories(platform.plugin().getDataPath().resolve("data/backups"));
                Path file = directory.resolve("data-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").format(LocalDateTime.now()) + ".db");
                platform.database().backup(file);
                respond(call, () -> call.send("admin.backup_done", arg("path", file)));
            } catch (StoreException | IOException e) {
                respond(call, () -> call.send("admin.backup_failed", arg("reason", String.valueOf(e.getMessage()))));
            }
        });
    }

    private LiteralArgumentBuilder<CommandSourceStack> export() {
        return literal("export").executes(commands.run((call, _) -> {
            if (requireNetworkAdmin(call)) {
                export(call, call.snapshot().records(), true);
            }
        })).then(query().executes(commands.run((call, context) -> {
            List<Domain> found = find(call, DomainCommands.string(context, "query"), true);
            if (found != null) {
                DomainSnapshot snapshot = call.snapshot();
                export(call, found.stream().map(domain -> snapshot.record(domain.id())).filter(Objects::nonNull).toList(), false);
            }
        })));
    }

    private static void export(Call call, List<DomainRecord> records, boolean everything) {
        call.platform().schedulers().io("导出领地", () -> {
            try {
                Path file = call.platform().transfer().export(records, everything);
                call.send("admin.exported", arg("count", records.size()), arg("path", file));
            } catch (IOException e) {
                call.platform().plugin().getSLF4JLogger().error("导出失败", e);
                call.send("admin.export_failed", arg("reason", String.valueOf(e.getMessage())));
            }
        });
    }

    /// `/yd admin import json <文件> [confirm]`。
    LiteralArgumentBuilder<CommandSourceStack> importJson() {
        return literal("json").then(argument("file", StringArgumentType.greedyString())
                .suggests(commands.suggest((platform, _) -> platform.transfer().files()))
                .executes(commands.run((call, context) -> {
                    String input = DomainCommands.string(context, "file").trim();
                    boolean confirmed = input.endsWith(" confirm");
                    String file = confirmed ? input.substring(0, input.length() - " confirm".length()).trim() : input;
                    if (requireNetworkAdmin(call)) {
                        Actor operator = admin(call);
                        call.platform().schedulers().io("导入领地", () -> importJson(call, operator, file, confirmed));
                    }
                })));
    }

    private void importJson(Call call, Actor operator, String file, boolean confirmed) {
        YiyunDomainPlatform platform = call.platform();
        JsonTransfer transfer = platform.transfer();
        try {
            JsonTransfer.Loaded loaded = transfer.load(file);
            RecordImport importer = new RecordImport(platform.writer(), platform.settings().server(), platform.service().rules());
            RecordImport.Checked checked = importer.check(loaded.domains());
            if (!confirmed) {
                var preview = new ImportPreview(operator, file, loaded, checked, Instant.now().plusSeconds(600));
                jsonPreview.set(preview);
                platform.schedulers().asyncLater(Duration.ofMinutes(10), () -> jsonPreview.compareAndSet(preview, null));
                call.send("admin.import_preview", arg("count", checked.accepted().size()), arg("skipped", checked.skipped().size()),
                        arg("unreadable", loaded.unreadable()), arg("path", transfer.report(file, checked, loaded.unreadable())));
                call.messages().line(call.sender(), text("button.confirm").clickEvent(
                        ClickEvent.suggestCommand("/yd admin import json " + file + " confirm")));
                return;
            }
            var preview = jsonPreview.get();
            if (preview == null || !preview.actor().equals(operator) || !preview.file().equals(file) || !preview.loaded().equals(loaded)
                    || !preview.checked().equals(checked) || !preview.expires().isAfter(Instant.now()) || !jsonPreview.compareAndSet(preview, null)) {
                respond(call, () -> call.send("ops.stale"));
                return;
            }
            platform.beforeBulkWrite();
            if (!checked.equals(importer.check(loaded.domains())) || !loaded.equals(transfer.load(file))) {
                respond(call, () -> call.send("ops.stale"));
                return;
            }
            platform.sessions().restore(loaded.players());
            importer.run(operator, loaded.domains(), loaded.roles(), loaded.mail()).thenAccept(result ->
                    platform.schedulers().io("写导入报告", () -> {
                        if (result.isOk()) {
                            RecordImport.Checked done = result.value();
                            call.send("admin.import_done", arg("count", done.accepted().size()), arg("skipped", done.skipped().size()),
                                    arg("path", transfer.report(file, done, loaded.unreadable())));
                        } else {
                            call.messages().fail(call.sender(), call.platform().failures(result.error()));
                        }
                    }));
        } catch (IOException | StoreException e) {
            call.send("admin.import_json_failed", arg("reason", String.valueOf(e.getMessage())));
        }
    }
}
