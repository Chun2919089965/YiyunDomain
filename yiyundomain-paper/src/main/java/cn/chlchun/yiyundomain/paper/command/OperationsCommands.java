package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.command.DomainCommands.string;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;
import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.core.service.DomainStore.PaymentState;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.admin.ReleaseMessages;
import cn.chlchun.yiyundomain.paper.command.DomainCommands.Call;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.ConfigUpgrade;
import cn.chlchun.yiyundomain.paper.config.Settings;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.storage.StorageDiagnostics;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;

final class OperationsCommands {
    private record Preview(String actor, String request, Instant expires, ConfigUpgrade plan) { }
    private final AtomicReference<Preview> preview = new AtomicReference<>();
    private final DomainCommands commands;

    OperationsCommands(DomainCommands commands) { this.commands = commands; }

    void addTo(LiteralArgumentBuilder<CommandSourceStack> admin) {
        var language = literal("lang").requires(DomainCommands.permission(Permissions.ADMIN));
        language.then(literal("list").executes(commands.run((call, _) -> call.send("lang.available",
                arg("languages", String.join(", ", call.messages().languages()))))));
        for (String operation : List.of("check", "reload", "diff")) {
            language.then(literal(operation).executes(commands.run((call, _) -> languages(call, operation))));
        }
        for (String operation : List.of("info", "preview", "search")) {
            language.then(literal(operation).then(argument("query", StringArgumentType.greedyString()).executes(commands.run(
                    (call, context) -> inspect(call, operation, string(context, "query"))))));
        }
        language.then(literal("export").then(argument("locale", StringArgumentType.word()).executes(commands.run((call, context) ->
                exportLanguage(call, string(context, "locale"))))));
        admin.then(language);
        admin.then(literal("interaction").requires(DomainCommands.permission(Permissions.ADMIN))
                .then(literal("inspect").then(argument("query", StringArgumentType.greedyString()).executes(commands.run((call, context) -> {
                    var settings = call.platform().settings();
                    var protection = settings.advanced().protection();
                    if (!protection.isEnabled("interaction") || protection.observeOnly()) {
                        lines(call, List.of("注意：交互保护已关闭或仅观察，映射不代表实际拦截。"));
                    }
                    lines(call, settings.interactions().inspect(string(context, "query").strip(), settings.flags()));
                })))));
        admin.then(literal("audit").executes(commands.run((call, _) -> audit(call, "")))
                .then(argument("query", StringArgumentType.greedyString()).executes(commands.run((call, context) -> audit(call, string(context, "query"))))));
        var update = literal("update").requires(DomainCommands.permission(Permissions.ADMIN));
        update.then(literal("check").executes(commands.run((call, _) -> run(call, "update.check", () -> {
            call.platform().checkUpdates(call.sender());
            return () -> ReleaseMessages.result(call.messages(), call.sender(), call.platform().updates(), false);
        }))));
        update.then(literal("status").executes(commands.run((call, _) ->
                ReleaseMessages.status(call.messages(), call.sender(), call.platform().updates()))));
        update.then(literal("changelog").executes(commands.run((call, _) ->
                ReleaseMessages.result(call.messages(), call.sender(), call.platform().updates(), true))));
        for (boolean ignore : List.of(true, false)) {
            update.then(literal(ignore ? "ignore" : "unignore").executes(commands.run((call, _) -> ignoreVersion(call, ignore, "")))
                    .then(argument("version", StringArgumentType.word()).executes(commands.run((call, context) ->
                            ignoreVersion(call, ignore, string(context, "version"))))));
        }
        admin.then(update);
        for (String name : List.of("doctor", "report", "integrations")) {
            admin.then(literal(name).executes(commands.run((call, _) -> diagnose(call, name))));
        }
        admin.then(literal("integrity").then(literal("check")
                .executes(commands.run((call, _) -> AdminCommands.diagnose(call, 0, true)))
                .then(literal("full").executes(commands.run((call, _) -> diagnose(call, "doctor"))))));
        admin.then(literal("finance")
                .then(literal("incidents").executes(commands.run((call, _) -> incidents(call, ""))))
                .then(literal("ack").requires(source -> source.getSender() instanceof ConsoleCommandSender)
                        .then(argument("incident", StringArgumentType.greedyString()).executes(commands.run((call, context) ->
                                incidents(call, string(context, "incident"))))))
                .then(literal("status").executes(commands.run((call, _) -> AdminCommands.diagnose(call, 0, false))))
                .then(literal("pending").executes(commands.run((call, _) -> AdminCommands.diagnose(call, 1, false))))
                .then(literal("review").requires(source -> source.getSender() instanceof ConsoleCommandSender)
                        .executes(commands.run((call, _) -> call.send("ops.review")))
                        .then(argument("record", StringArgumentType.greedyString()).executes(commands.run((call, context) ->
                                review(call, string(context, "record")))))));
        var backup = literal("backup").requires(DomainCommands.permission(Permissions.ADMIN));
        for (String action : List.of("list", "create")) {
            backup.then(literal(action).executes(commands.run((call, _) -> archive(call, action, ""))));
        }
        for (String action : List.of("info", "verify", "stage")) {
            var branch = literal(action);
            if (action.equals("stage")) { branch.requires(source -> source.getSender() instanceof ConsoleCommandSender); }
            backup.then(branch.then(argument("file", StringArgumentType.word()).executes(commands.run((call, context) ->
                    archive(call, action, string(context, "file"))))));
        }
        admin.then(backup);
        admin.then(literal("config").requires(DomainCommands.permission(Permissions.ADMIN))
                .then(literal("restore").requires(source -> source.getSender() instanceof ConsoleCommandSender)
                        .then(argument("backup", StringArgumentType.word())
                                .executes(commands.run((call, context) -> config(call, "preview", string(context, "backup"))))
                                .then(literal("confirm").executes(commands.run((call, context) -> config(call, "confirm", string(context, "backup")))))))
                .then(literal("explain").then(argument("query", StringArgumentType.greedyString()).executes(commands.run(
                        (call, context) -> explain(call, string(context, "query"))))))
                .then(literal("check").executes(commands.run((call, _) -> config(call, "check"))))
                .then(literal("diff").executes(commands.run((call, _) -> config(call, "diff"))))
                .then(literal("upgrade")
                        .then(literal("preview").executes(commands.run((call, _) -> config(call, "preview"))))
                        .then(literal("confirm").executes(commands.run((call, _) -> config(call, "confirm"))))));
        admin.then(literal("permission").requires(DomainCommands.permission(Permissions.ADMIN))
                .then(literal("view").executes(commands.runPlayer((call, player) -> {
                    var domain = call.domain("");
                    if (domain != null) { call.platform().ui().open(player, new cn.chlchun.yiyundomain.paper.ui.page.SimulationPage(domain.id(), player.getUniqueId())); }
                })))
                .then(literal("simulate").then(commands.playerArgument().then(argument("flag", StringArgumentType.greedyString())
                        .executes(commands.runPlayerContext((call, player, context) -> simulate(call, player,
                                string(context, "player"), string(context, "flag"))))))));
    }

    private static void ignoreVersion(Call call, boolean ignore, String version) {
        var plugin = call.platform().plugin();
        run(call, ignore ? "update.ignore" : "update.unignore", () -> {
            var files = new ConfigFiles(plugin.getDataPath(), plugin.getClass().getClassLoader());
            var changed = call.platform().updates().changeIgnore(files, ignore, version);
            return () -> changed.ifPresentOrElse(tag -> call.send(ignore ? "ops.update_ignored" : "ops.update_restored", arg("version", tag)),
                    () -> call.send(ignore ? "ops.update_changed" : "ops.update_not_ignored"));
        });
    }

    private static void languages(Call call, String operation) {
        var platform = call.platform();
        run(call, "lang." + operation, () -> {
            var files = new ConfigFiles(platform.plugin().getDataPath(), platform.plugin().getClass().getClassLoader());
            var loaded = Messages.prepare(platform.settings().language(), files, null);
            if (operation.equals("reload")) { call.messages().apply(loaded); platform.refreshTexts(files, "lang/"); }
            List<String> results = new ArrayList<>(files.warnings());
            if (operation.equals("diff")) {
                var standard = loaded.catalogs().get(Locale.US);
                for (var locale : loaded.catalogs().keySet()) {
                    var values = loaded.catalogs().get(locale);
                    standard.keySet().stream().filter(key -> !values.containsKey(key)).sorted().forEach(key -> results.add(locale + " - " + key));
                    values.forEach((key, entry) -> {
                        if (!standard.containsKey(key)) { results.add(locale + " + " + key); }
                    });
                    if (!locale.equals(Locale.US) && !locale.equals(Locale.SIMPLIFIED_CHINESE)) { continue; }
                    for (String module : files.bundled("lang/index.txt")) {
                        String file = "lang/" + locale + "/" + module + ".yml";
                        var original = files.loadBundled(file).node("messages");
                        original.childrenMap().forEach((key, value) -> {
                            var actual = values.get(key.toString());
                            if (actual != null && !actual.template().equals(value.getString())) { results.add(file + " ~ " + key); }
                        });
                    }
                }
            }
            return () -> {
                call.send(operation.equals("reload") ? "lang.reloaded" : "lang.checked", arg("count", results.size()));
                lines(call, results);
            };
        });
    }

    private static void inspect(Call call, String operation, String query) {
        var messages = call.messages();
        var snapshot = messages.snapshot();
        Locale locale = call.sender() instanceof Player player ? messages.locale(player) : snapshot.console();
        var entries = snapshot.entries(locale);
        if (operation.equals("search")) {
            String term = query.toLowerCase(Locale.ROOT);
            var matches = entries.entrySet().stream().filter(entry -> entry.getKey().contains(term)
                            || entry.getValue().template().toLowerCase(Locale.ROOT).contains(term))
                    .map(entry -> entry.getValue().file() + " · " + entry.getKey() + " = " + entry.getValue().template()).sorted().toList();
            call.send("lang.matches", arg("count", matches.size()));
            lines(call, matches);
            return;
        }
        var entry = entries.get(query);
        if (entry == null) { call.send("lang.unknown", arg("key", query)); return; }
        if (operation.equals("preview")) {
            call.sender().sendMessage(messages.render(call.sender(), text(query)));
        } else {
            call.send("lang.info", arg("key", query), arg("file", entry.file()), arg("template", entry.template()));
        }
    }

    private static void exportLanguage(Call call, String locale) {
        if (!List.of("zh_CN", "en_US").contains(locale)) { call.send("lang.unknown", arg("key", locale)); return; }
        var plugin = call.platform().plugin();
        run(call, "lang.export", () -> {
            var target = plugin.getDataPath().resolve("data/exports");
            if (Files.isSymbolicLink(target)) { throw new ConfigException("exports", "", "不能是符号链接"); }
            Files.createDirectories(target);
            var directory = Files.createTempDirectory(target, "language-");
            var files = new ConfigFiles(directory, plugin.getClass().getClassLoader());
            for (String name : files.bundled("lang/index.txt")) { files.ensure("lang/" + locale + "/" + name + ".yml"); }
            return () -> call.send("lang.exported", arg("path", plugin.getDataPath().relativize(directory)));
        });
    }

    private static void audit(Call call, String query) {
        if (!AdminCommands.requireNetworkAdmin(call)) { return; }
        run(call, "audit.read", () -> {
            String[] parts = query.strip().split("\\s+", 2);
            LocalDate date = parts[0].isEmpty() ? call.platform().journal().today() : LocalDate.parse(parts[0]);
            var records = call.platform().journal().recent(date, parts.length == 1 ? "" : parts[1]);
            return () -> {
                if (records.isEmpty()) { call.send("ops.empty"); }
                lines(call, records);
            };
        });
    }

    private static void incidents(Call call, String input) {
        if (!AdminCommands.requireNetworkAdmin(call)) { return; }
        var platform = call.platform();
        run(call, input.isEmpty() ? "finance.incidents" : "finance.ack", () -> {
            if (input.isEmpty()) {
                var pending = platform.journal().pending();
                return () -> {
                    if (pending.isEmpty()) { call.send("ops.empty"); }
                    lines(call, pending);
                };
            }
            String[] parts = input.split("\\s+");
            if (parts.length != 3 || !parts[1].equals("confirm") || !platform.writer().settlementPaused()
                    || new StorageDiagnostics(platform.database()).requiresReview(Instant.now())) {
                return () -> call.send("ops.review");
            }
            platform.journal().acknowledge(UUID.fromString(parts[0]), parts[2]);
            return () -> call.send("ops.reviewed");
        });
    }

    private static void simulate(Call call, Player player, String name, String flag) {
        var target = call.target(name);
        if (target == null) { return; }
        var key = Settings.parseFlag(flag);
        var snapshot = call.snapshot();
        if (key == null || snapshot.flags().id(key) < 0) { call.send("command.no_flag", arg("name", flag)); return; }
        var position = player.getLocation();
        var world = player.getWorld().getUID();
        boolean environment = snapshot.flags().kind(snapshot.flags().id(key)) == FlagKind.ENVIRONMENT;
        var decision = environment
                ? snapshot.explainEnvironment(world, position.getBlockX(), position.getBlockY(), position.getBlockZ(), key)
                : snapshot.explainPrivilege(world, position.getBlockX(), position.getBlockY(), position.getBlockZ(), target, key);
        call.send("ops.simulate", arg("flag", key.asString()), arg("result", text(decision.allowed() ? "value.allow" : "value.deny")),
                arg("reason", Texts.reason(snapshot, decision)), arg("role", Objects.toString(decision.role(), "-")),
                arg("domain", Objects.toString(decision.domain(), "-")),
                arg("bypass", text(!environment && call.platform().sessions().bypass(target, snapshot, world,
                        position.getBlockX(), position.getBlockY(), position.getBlockZ(), snapshot.flags().id(key), false) ? "value.yes" : "value.no")));
        decision.sources().forEach(source -> player.sendMessage(net.kyori.adventure.text.Component.text(source)));
    }

    @FunctionalInterface
    private interface Work { Runnable perform() throws Exception; }

    private static String actor(Call call) {
        return call.sender() instanceof Player player ? player.getUniqueId().toString() : call.sender().getName();
    }

    private static void run(Call call, String action, Work work) {
        String owner = actor(call);
        var logger = call.platform().plugin().getSLF4JLogger();
        call.platform().schedulers().io(action, () -> {
            try {
                Runnable result = work.perform();
                call.platform().journal().record(owner, action, "processed");
                logger.info("audit actor={} action={} completed", owner, action);
                AdminCommands.respond(call, result);
            } catch (Exception failure) {
                call.platform().journal().record(owner, action, "failed." + failure.getClass().getSimpleName());
                if (action.equals("update.check") && (failure instanceof IOException || failure instanceof InterruptedException)) {
                    logger.debug("audit actor={} action={} failed", owner, action, failure);
                } else {
                    logger.warn("audit actor={} action={} failed", owner, action, failure);
                }
                String reason = failure instanceof ConfigException ? failure.getMessage() : failure.getClass().getSimpleName();
                AdminCommands.respond(call, () -> {
                    if (action.equals("update.check")) { ReleaseMessages.failure(call.messages(), call.sender(), call.platform().updates().status()); }
                    else { call.send("ops.failed", arg("error", reason)); }
                });
                if (failure instanceof InterruptedException) { Thread.currentThread().interrupt(); }
            }
        });
    }

    static void previewReload(Call call) {
        var platform = call.platform();
        run(call, "config.reload.preview", () -> {
            var files = new ConfigFiles(platform.plugin().getDataPath(), platform.plugin().getClass().getClassLoader());
            var rows = files.preview(platform.settings(), platform.configuration(), platform.snapshot(), platform.sessions()::tier);
            return () -> lines(call, rows);
        });
    }

    private static void explain(Call call, String query) {
        String[] args = query.strip().split("\\s+", 3);
        var owner = args.length > 1 ? call.target(args[1]) : null;
        if (owner == null && args.length > 1) { return; }
        lines(call, call.platform().configuration().explain(args[0], owner == null ? null : call.platform().tier(owner),
                args.length > 2 ? args[2] : ""));
    }

    private void config(Call call, String operation) {
        config(call, operation, "");
    }

    private void config(Call call, String operation, String backup) {
        String request = backup.isEmpty() ? "upgrade" : "restore " + backup;
        String owner = actor(call);
        var platform = call.platform();
        run(call, "config." + operation, () -> {
            ConfigFiles files = new ConfigFiles(platform.plugin().getDataPath(), platform.plugin().getClass().getClassLoader());
            var plan = backup.isEmpty() ? files.upgrade(true) : files.restore(backup);
            var warnings = files.check(platform.snapshot().flags(), plan);
            if (operation.equals("check")) {
                return () -> {
                    call.send("ops.checked", arg("count", warnings.size()));
                    lines(call, warnings);
                };
            }
            if (operation.equals("confirm")) {
                Preview current = preview.get();
                if (current == null || !current.request().equals(request) || !current.actor().equals(owner) || !current.expires().isAfter(Instant.now())
                        || !current.plan().matches(plan) || !preview.compareAndSet(current, null)) { return () -> call.send("ops.stale"); }
                int count = plan.apply().size();
                return () -> call.send("ops.upgraded", arg("count", count));
            }
            var pending = new Preview(owner, request, Instant.now().plusSeconds(600), plan);
            preview.set(pending);
            platform.schedulers().asyncLater(Duration.ofMinutes(10), () -> preview.compareAndSet(pending, null));
            var summary = plan.summary();
            return () -> {
                call.send("ops.preview", arg("count", summary.size()));
                lines(call, summary);
                if (!summary.isEmpty()) {
                    call.messages().line(call.sender(), cn.chlchun.yiyundomain.paper.text.Messages.button("button.confirm",
                            "/yd admin config " + request + " confirm"));
                }
            };
        });
    }

    private static void archive(Call call, String action, String name) {
        if (!AdminCommands.requireNetworkAdmin(call)) { return; }
        var platform = call.platform();
        run(call, "backup." + action, () -> {
            var service = platform.backups();
            if (action.equals("list")) {
                List<String> names = service.list();
                return () -> {
                    if (names.isEmpty()) { call.send("ops.empty"); }
                    lines(call, names);
                };
            }
            boolean stage = action.equals("stage");
            String details = action.equals("create") ? service.create(platform.settings().backup(), LocalDate.now(), false)
                    : service.inspect(name, stage);
            return () -> call.send(stage ? "ops.staged" : "ops.archive", arg("details", details));
        });
    }

    private static void review(Call call, String raw) {
        if (!AdminCommands.requireNetworkAdmin(call)) { return; }
        String[] values = raw.split("\\s+", 6);
        if (values.length != 6 || !values[4].equals("confirm")) { call.send("ops.review"); return; }
        String owner = actor(call);
        run(call, "finance.review", () -> {
            var diagnostics = new StorageDiagnostics(call.platform().database());
            boolean recorded = diagnostics.review(UUID.fromString(values[0]), Integer.parseInt(values[1]),
                    PaymentState.valueOf(values[2]), Instant.parse(values[3]), owner, values[5], Instant.now());
            return () -> call.send(recorded ? "ops.reviewed" : "ops.stale");
        });
    }

    private static void lines(Call call, List<String> rows) {
        int limit = call.sender() instanceof ConsoleCommandSender ? Integer.MAX_VALUE : 50;
        rows.stream().limit(limit).forEach(row -> call.messages().line(call.sender(), Component.text(row)));
        if (rows.size() > limit) { call.messages().line(call.sender(), Component.text("另有 " + (rows.size() - limit) + " 项，请在控制台查看完整结果。")); }
    }

    private static void diagnose(Call call, String mode) {
        if (!AdminCommands.requireNetworkAdmin(call)) { return; }
        var platform = call.platform();
        var report = new ArrayList<String>();
        var plugins = Bukkit.getPluginManager();
        for (String name : List.of("Vault", "CraftEngine", "PlaceholderAPI", "MiniPlaceholders", "BlueMap", "squaremap",
                "dynmap", "Pl3xMap", "Dominion", "Residence")) {
            var plugin = plugins.getPlugin(name);
            report.add(name + "=" + (plugin == null ? "absent" : (!plugin.isEnabled() ? "disabled " : "enabled ")
                    + plugin.getPluginMeta().getVersion().replaceAll("[^a-zA-Z0-9._+-]", "_")));
        }
        report.add("economy.available=" + platform.economyAvailable());
        if (mode.equals("integrations")) { lines(call, report); return; }
        report.add("build=" + platform.plugin().getPluginMeta().getVersion());
        report.add("health=" + platform.health());
        report.add("minecraft=" + Bukkit.getMinecraftVersion() + " java=" + Runtime.version().feature());
        var worlds = Bukkit.getWorlds().stream().map(org.bukkit.World::getUID).collect(java.util.stream.Collectors.toSet());
        run(call, mode, () -> {
            var database = new StorageDiagnostics(platform.database());
            var status = database.status();
            var check = database.check();
            var snapshot = platform.snapshot();
            report.add("database=" + status.dialect() + " schema=" + platform.database().schemaVersion());
            report.add("domains=" + status.domains() + " members=" + status.members() + " history=" + status.history());
            report.add("payments.pending=" + status.pending() + " outbox=" + status.unpublished());
            report.add("operations.locked=" + platform.journal().pending().size());
            report.add("readOnly=" + platform.writer().settlementPaused() + " observeOnly=" + platform.settings().advanced().protection().observeOnly());
            report.add("writeQueue=" + platform.writer().queueLength() + " lastCommitMs=" + platform.writer().lastCommit().toMillis());
            report.add("config.warnings=" + platform.warnings().size() + " flags=" + snapshot.flags().size());
            report.add("integrity=" + check);
            report.add("snapshot.domains=" + snapshot.records().size() + " flags.unregistered="
                    + database.flags().keys().stream().filter(key -> snapshot.flags().id(key) < 0).count());
            report.add("unloadedWorld.domains=" + snapshot.records().stream().filter(record -> snapshot.isLocal(record.domain())
                    && !worlds.contains(record.domain().world())).count());
            var node = platform.network().node();
            report.add("network=" + (node == null ? "standalone" : node.transportName() + " connected=" + node.isConnected()));
            report.add("archives=" + platform.backups().list().size());
            if (!mode.equals("report")) { return () -> lines(call, report); }
            var directory = platform.plugin().getDataPath().resolve("data/reports");
            if (Files.isSymbolicLink(directory)) { throw new java.io.IOException("invalid directory"); }
            Files.createDirectories(directory);
            var file = directory.resolve("diagnostic-" + UUID.randomUUID() + ".txt");
            Files.write(file, report, StandardOpenOption.CREATE_NEW);
            return () -> call.send("ops.report", arg("file", platform.plugin().getDataPath().relativize(file)));
        });
    }
}
