package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;
import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.paper.admin.FlagMaintenance.Report;
import cn.chlchun.yiyundomain.paper.command.DomainCommands.Call;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

final class FlagCommands {
    private static final int PAGE_SIZE = 12;
    private static final String CLEAN = "/yd admin flag clean ";

    private FlagCommands() { }

    static LiteralArgumentBuilder<CommandSourceStack> root(DomainCommands commands) {
        var unused = literal("unused").executes(commands.run((call, _) -> run(call, null, 1, false)))
                .then(argument("page", IntegerArgumentType.integer(1)).executes(commands.run((call, context) ->
                        run(call, null, IntegerArgumentType.getInteger(context, "page"), false))));
        var clean = argument("namespace", StringArgumentType.word())
                .suggests(commands.suggest((platform, _) -> platform.flagMaintenance().namespaces()))
                .executes(commands.run((call, context) -> run(call, DomainCommands.string(context, "namespace"), 1, false)))
                .then(argument("page", IntegerArgumentType.integer(1)).executes(commands.run((call, context) ->
                        run(call, DomainCommands.string(context, "namespace"), IntegerArgumentType.getInteger(context, "page"), false))))
                .then(literal("confirm").executes(commands.run((call, context) ->
                        run(call, DomainCommands.string(context, "namespace"), 1, true))));
        return literal("flag").then(unused).then(literal("clean")
                .requires(source -> source.getSender() instanceof Player || source.getSender() instanceof ConsoleCommandSender)
                .then(clean));
    }

    private static void run(Call call, @Nullable String namespace, int page, boolean confirm) {
        if (namespace != null && (namespace.equals(FlagKey.BUILTIN_NAMESPACE) || !namespace.matches("[a-z0-9_.-]{1,94}"))) {
            call.send("flag_cleanup.invalid");
            return;
        }
        var task = call.platform().flagMaintenance().execute(call.actor(), namespace, confirm);
        call.platform().respond(call.sender(), task, report -> display(call, report, page));
    }

    private static void display(Call call, Report report, int requested) {
        var review = report.review();
        if (review.flags().isEmpty()) { call.send("flag_cleanup.empty"); return; }
        if (report.backup() != null) {
            call.send("flag_cleanup.done", arg("count", review.flags().size()), arg("rules", review.rules()),
                    arg("files", report.files() - report.retained()), arg("path", report.backup()));
            if (report.retained() > 0) { call.line("flag_cleanup.retained", arg("count", report.retained())); }
            return;
        }
        String namespace = review.namespace();
        String command = namespace == null ? "/yd admin flag unused" : CLEAN + namespace;
        int pages = Math.ceilDiv(review.flags().size(), PAGE_SIZE);
        int page = Math.min(requested, pages);
        call.send("flag_cleanup.summary", arg("count", review.flags().size()), arg("rules", review.rules()),
                arg("files", report.files()), arg("requests", review.requests().size()), arg("page", page), arg("pages", pages));
        review.flags().entrySet().stream().skip((long) (page - 1) * PAGE_SIZE).limit(PAGE_SIZE).forEach(entry ->
                call.messages().line(call.sender(), text("flag_cleanup.item", arg("key", entry.getKey()),
                        arg("rules", entry.getValue().rules()), arg("requests", entry.getValue().requests()))
                        .clickEvent(ClickEvent.suggestCommand(CLEAN + entry.getKey().namespace()))));
        if (page < pages) {
            String next = command + " " + (page + 1);
            call.messages().line(call.sender(), text("flag_cleanup.next", arg("command", next)).clickEvent(ClickEvent.runCommand(next)));
        }
        if (report.shared()) {
            call.line("flag_cleanup.network");
        } else if (namespace == null) {
            call.line("flag_cleanup.hint");
        } else {
            call.line("flag_cleanup.scope", arg("domains", review.domains().size()), arg("roles", review.roles().size()),
                    arg("templates", review.templates().size()));
            String confirm = command + " confirm";
            call.messages().line(call.sender(), text("flag_cleanup.confirm", arg("command", confirm))
                    .clickEvent(ClickEvent.suggestCommand(confirm)));
        }
    }
}
