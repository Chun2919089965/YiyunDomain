/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.DomainExtensions;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.page.InboxPage;
import cn.chlchun.yiyundomain.paper.ui.page.ManagePage;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import cn.chlchun.yiyundomain.paper.ui.page.PreferencesPage;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 打开菜单、收件箱和个人设置，以及附属插件的命令。
final class MenuCommands {

    private final DomainCommands commands;

    MenuCommands(DomainCommands commands) {
        this.commands = commands;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return Commands.literal(name);
    }

    private static <T> RequiredArgumentBuilder<CommandSourceStack, T> argument(String name, ArgumentType<T> type) {
        return Commands.argument(name, type);
    }

    void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(commands.withDomain(literal("menu"), (call, _, domain) -> page(call, new ManagePage(domain.id()))))
                .then(literal("inbox").executes(commands.runPlayer((call, _) -> page(call, new InboxPage()))))
                .then(ui()).then(request())
                .then(commands.withDomain(literal("border"), (call, _, domain) -> {
                    Player player = call.player();
                    if (player != null) {
                        call.platform().editor().inspect(player, domain);
                    }
                })).then(addon());
    }

    private static void page(DomainCommands.Call call, Page page) {
        Player player = call.player();
        if (player != null) {
            call.platform().ui().open(player, page);
        }
    }

    // ———————————————————————— 界面 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> ui() {
        LiteralArgumentBuilder<CommandSourceStack> root = literal("ui").executes(commands.runPlayer((call, _) -> page(call, new PreferencesPage())));
        for (Preferences.Ui ui : Preferences.Ui.values()) {
            root.then(literal(ui.name().toLowerCase(Locale.ROOT)).executes(commands.runPlayer((call, player) -> {
                if (!call.platform().settings().main().ui().allowPlayerSwitch()) { call.send("ui.need.permission"); return; }
                call.platform().sessions().preferences(player, call.platform().sessions().of(player).preferences().withUi(ui));
                call.send("ui.preferences.chosen", arg("ui", text("ui.preferences.ui." + ui.name().toLowerCase(Locale.ROOT))));
            })));
        }
        LiteralArgumentBuilder<CommandSourceStack> preview = literal("preview").requires(DomainCommands.permission(Permissions.ADMIN));
        RequiredArgumentBuilder<CommandSourceStack, String> page = argument("page", StringArgumentType.word())
                .suggests(commands.suggest((platform, _) -> platform.ui().config().pageIds()))
                .executes(commands.run((call, context) -> preview(call, DomainCommands.string(context, "page"), null)));
        page.then(literal("chest").executes(commands.run((call, context) -> preview(call, DomainCommands.string(context, "page"), true))));
        page.then(literal("dialog").executes(commands.run((call, context) -> preview(call, DomainCommands.string(context, "page"), false)))
                .then(argument("variant", StringArgumentType.word()).suggests(commands.suggest((platform, context) ->
                        platform.ui().config().variants(DomainCommands.string(context, "page"), context.getSource().getSender() instanceof Player player
                                ? platform.messages().locale(player) : Locale.ROOT))).executes(commands.run((call, callContext) -> {
                    Player player = call.player();
                    if (player == null) { return; }
                    String id = DomainCommands.string(callContext, "page");
                    String variant = DomainCommands.string(callContext, "variant");
                    var entry = Pages.find(id);
                    if (entry == null || !call.platform().ui().config().variants(id, call.messages().locale(player)).contains(variant)) {
                        call.send("ui.no_page", arg("name", id + "/" + variant));
                    } else { call.platform().ui().preview(player, entry, false, variant); }
                }))));
        var inspect = argument("page", StringArgumentType.word()).suggests(commands.suggest((platform, _) -> platform.ui().config().pageIds()));
        for (String kind : List.of("chest", "dialog")) {
            inspect.then(literal(kind).executes(commands.run((call, context) -> {
                String id = DomainCommands.string(context, "page");
                Locale locale = call.sender() instanceof Player player ? call.messages().locale(player) : Locale.ROOT;
                var lines = call.platform().ui().config().inspect(id, locale, kind.equals("chest"));
                if (lines.isEmpty()) { call.send("ui.no_page", arg("name", id)); }
                else { lines.forEach(line -> call.messages().line(call.sender(), Component.text(line))); }
            })));
        }
        root.then(literal("inspect").requires(DomainCommands.permission(Permissions.ADMIN)).then(inspect));
        LiteralArgumentBuilder<CommandSourceStack> export = literal("export").requires(DomainCommands.permission(Permissions.ADMIN));
        RequiredArgumentBuilder<CommandSourceStack, String> exported = argument("page", StringArgumentType.word())
                .suggests(commands.suggest((_, _) -> Pages.all().stream().map(Pages.Entry::id).toList()))
                .executes(commands.run((call, context) -> export(call, DomainCommands.string(context, "page"), true, true)));
        exported.then(literal("chest").executes(commands.run((call, context) -> export(call, DomainCommands.string(context, "page"), true, false))));
        exported.then(literal("dialog").executes(commands.run((call, context) -> export(call, DomainCommands.string(context, "page"), false, true))));
        for (String name : List.of("check", "validate")) {
            root.then(literal(name).requires(DomainCommands.permission(Permissions.ADMIN)).executes(commands.run((call, _) ->
                call.platform().schedulers().io("检查界面", () -> {
                    try {
                        var plugin = call.platform().plugin();
                        var files = new cn.chlchun.yiyundomain.paper.config.ConfigFiles(plugin.getDataPath(), plugin.getClass().getClassLoader());
                        cn.chlchun.yiyundomain.paper.ui.UiConfig.load(files);
                        AdminCommands.respond(call, () -> {
                            call.send("ops.checked", arg("count", files.warnings().size()));
                            files.warnings().stream().limit(50).forEach(line -> call.messages().line(call.sender(), Component.text(line)));
                        });
                    } catch (ConfigException error) {
                        AdminCommands.respond(call, () -> call.send("admin.reload_failed", arg("reason", error.getMessage())));
                    }
                }))));
        }
        return root.then(preview.then(page)).then(export.then(exported)).then(literal("reload").requires(DomainCommands.permission(Permissions.ADMIN))
                .executes(commands.run((call, _) -> call.platform().schedulers().io("重新加载界面", () -> {
                    try {
                        call.platform().reloadUi();
                        AdminCommands.respond(call, () -> call.send("ui.reloaded"));
                    } catch (ConfigException e) {
                        AdminCommands.respond(call, () -> call.send("admin.reload_failed", arg("reason", String.valueOf(e.getMessage()))));
                    }
                }))));
    }

    private static void preview(DomainCommands.Call call, String id, @Nullable Boolean chest) {
        Player player = call.player();
        Pages.Entry entry = Pages.find(id);
        if (entry == null) {
            if (player != null && call.platform().ui().previewCustom(player, id, chest)) { return; }
            call.send("ui.no_page", arg("name", id));
        } else if (player != null) {
            call.platform().ui().preview(player, entry, chest, "");
        }
    }

    private static void export(DomainCommands.Call call, String id, boolean chest, boolean dialog) {
        if (!id.matches("[a-z0-9][a-z0-9_.-]{0,63}") || id.contains("..") || id.equals("theme")) {
            call.send("ui.no_page", arg("name", id));
            return;
        }
        call.platform().schedulers().io("写出页面布局", () -> {
            try {
                List<String> written = call.platform().exportPage(id, chest, dialog);
                AdminCommands.respond(call, () -> call.send(written.isEmpty() ? "ui.export_exists" : "ui.exported", arg("files", String.join("、", written))));
            } catch (ConfigException e) {
                AdminCommands.respond(call, () -> call.send("admin.reload_failed", arg("reason", String.valueOf(e.getMessage()))));
            }
        });
    }

    /// 只由"没有权限"提示里的按钮使用，所以没有写进帮助。
    private LiteralArgumentBuilder<CommandSourceStack> request() {
        return literal("request").then(literal("permission").then(commands.withDomain(commands.flagArgument(), (call, context, domain) -> {
            FlagKey flag = DomainCommands.flag(call, context);
            if (flag != null && call.player() != null) {
                call.platform().respond(call.sender(), call.platform().services().mail().permission(call.actor(), domain.id(), flag),
                        _ -> call.send("ui.request_sent"));
            }
        })));
    }

    // ———————————————————————— 附属 ————————————————————————

    /// 附属注册的子命令：`/yd addon <名称> …`，不带参数时列出全部。
    private LiteralArgumentBuilder<CommandSourceStack> addon() {
        return literal("addon").executes(commands.run((call, _) -> {
            call.send("command.addons", arg("count", call.platform().extensions().commands().size()));
            call.platform().extensions().commands().stream().filter(command -> allowed(call.sender(), command))
                    .forEach(command -> call.messages().line(call.sender(), text("command.addon_line", arg("name", command.name()),
                            arg("help", Component.translatable(command.help())))));
        })).then(argument(DomainCommands.REST, StringArgumentType.greedyString()).suggests(commands.suggest((platform, context) -> {
            String input = context.getInput();
            List<String> words = List.of(input.substring(input.indexOf("addon") + "addon".length()).stripLeading().split(" ", -1));
            CommandSender sender = context.getSource().getSender();
            if (words.size() <= 1) {
                return platform.extensions().commands().stream().filter(command -> allowed(sender, command))
                        .map(DomainExtensions.SubCommand::name).toList();
            }
            DomainExtensions.SubCommand command = platform.extensions().command(words.getFirst());
            return command == null || !allowed(sender, command) ? List.of()
                    : command.completer().complete(sender instanceof Player player ? player.getUniqueId() : null, words.subList(1, words.size()));
        })).executes(commands.run((call, context) -> {
            List<String> words = CommandInput.split(DomainCommands.string(context, DomainCommands.REST));
            DomainExtensions.SubCommand command = words.isEmpty() ? null : call.platform().extensions().command(words.getFirst());
            if (command == null || !allowed(call.sender(), command)) {
                call.send("command.no_addon");
                return;
            }
            command.executor().run(call.sender() instanceof Player player ? player.getUniqueId() : null, words.subList(1, words.size()),
                    message -> call.messages().send(call.sender(), Component.translatable(message)));
        })));
    }

    private static boolean allowed(CommandSender sender, DomainExtensions.SubCommand command) {
        return command.permission() == null || sender.hasPermission(command.permission());
    }
}
