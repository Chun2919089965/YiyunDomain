/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.transfer.ImportReport;
import cn.chlchun.yiyundomain.paper.transfer.ImportCoordinator;
import cn.chlchun.yiyundomain.paper.transfer.ImportCoordinator.Source;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.nio.file.Path;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;

final class ImportCommands {

    private ImportCommands() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> root(DomainCommands commands) {
        var root = Commands.literal("import");
        for (Source source : Source.values()) {
            for (String command : List.of(source.command(), source.alias)) {
                root.then(Commands.literal(command)
                        .executes(commands.run((call, _) -> execute(call, source, false)))
                        .then(Commands.literal("confirm").executes(commands.run((call, _) -> execute(call, source, true)))));
            }
        }
        return root
                .then(Commands.literal("list").executes(commands.run((call, _) -> {
                    var batches = call.platform().imports().batches();
                    call.send(batches.isEmpty() ? "import.no_batches" : "import.batches");
                    batches.forEach((batch, count) -> call.messages().line(call.sender(), text("import.batch",
                            arg("batch", batch), arg("count", count)).clickEvent(
                                    ClickEvent.suggestCommand("/yd admin import undo " + batch))));
                })))
                .then(Commands.literal("undo").then(Commands.argument("batch", StringArgumentType.word())
                        .suggests(commands.suggest((platform, _) -> List.copyOf(platform.imports().batches().keySet())))
                        .executes(commands.run((call, context) -> {
                            String batch = StringArgumentType.getString(context, "batch");
                            int count = call.platform().imports().batches().getOrDefault(batch, 0);
                            call.messages().send(call.sender(), text("import.undo_confirm", arg("batch", batch), arg("count", count))
                                    .append(Component.space()).append(text("button.confirm")
                                            .clickEvent(ClickEvent.runCommand("/yd admin import undo " + batch + " confirm"))));
                        }))
                        .then(Commands.literal("confirm").executes(commands.run((call, context) -> {
                            if (!AdminCommands.requireNetworkAdmin(call)) { return; }
                            var undo = call.platform().imports().undo(call.actor(), StringArgumentType.getString(context, "batch"));
                            if (undo == null) { call.send("import.busy"); return; }
                            call.platform().respond(call.sender(), undo, undone ->
                                    call.send("import.undone", arg("count", undone.removed()), arg("kept", undone.kept())));
                        })))));
    }

    private static void execute(DomainCommands.Call call, Source source, boolean confirm) {
        if (!AdminCommands.requireNetworkAdmin(call)) { return; }
        if (confirm && call.platform().plugin().getServer().getPluginManager().isPluginEnabled(source.plugin)) {
            call.send("import.still_running", arg("source", source.plugin));
            return;
        }
        call.send("import.reading", arg("source", source.plugin));
        call.platform().imports().execute(source, call.actor(), confirm, new Reply(call, source));
    }

    /// 把导入的进展告诉执行命令的人。
    private record Reply(DomainCommands.Call call, Source source) implements ImportCoordinator.Listener {

        private void reply(Runnable task) {
            if (call.sender() instanceof Player player) {
                call.platform().schedulers().entity(player, task);
            } else {
                task.run();
            }
        }

        @Override
        public void missing(Path directory) {
            reply(() -> call.send("import.missing", arg("path", directory.toString()), arg("source", source.plugin)));
        }

        @Override
        public void stale() { reply(() -> call.send("import.stale", arg("command", source.command()))); }

        @Override
        public void busy() {
            reply(() -> call.send("import.busy"));
        }

        @Override
        public void failed(String reason) {
            reply(() -> call.send("import.failed", arg("reason", reason)));
        }

        @Override
        public void previewed(ImportReport result, Path report) {
            reply(() -> {
                call.send("import.preview");
                summary(result, report);
                call.line("import.scope");
                if (result.domains() > 0) {
                    String command = "/yd admin import " + source.command() + " confirm";
                    call.messages().line(call.sender(), text("import.confirm", arg("command", command)).append(Component.space())
                            .append(text("button.confirm").clickEvent(ClickEvent.runCommand(command))));
                }
            });
        }

        @Override
        public void imported(ImportReport result, Path report, String batch) {
            reply(() -> {
                call.send("import.done", arg("batch", batch));
                summary(result, report);
            });
        }

        private void summary(ImportReport result, Path report) {
            call.messages().line(call.sender(), text("import.summary", ImportCoordinator.counts(result)));
            call.messages().line(call.sender(), text("import.report", arg("path", report.toString())));
        }
    }
}
