package cn.chlchun.yiyundomain.paper.command;

import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.permission.ManagementAccess;
import cn.chlchun.yiyundomain.paper.command.DomainCommands.Call;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.util.Locale;
import java.util.Map;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

final class AccessCommands {
    private AccessCommands() { }

    static void execute(Call call, Player player, String command, String input) {
        String[] args = input.trim().split("\\s+");
        try {
            switch (command) {
                case "bypass" -> bypass(call, player, args);
                case "trace" -> trace(call, player, args);
                case "team", "access" -> edit(call, player, command, args);
                default -> throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
            call.send("access.help." + command);
        }
    }

    private static void bypass(Call call, Player player, String[] args) {
        var sessions = call.platform().sessions();
        if (args[0].equals("off")) {
            sessions.disableBypass(player);
            call.send("bypass.disabled");
            return;
        }
        var policy = call.platform().access();
        var preset = policy.resolve(args[0]);
        int minutes = args.length > 1 ? Integer.parseInt(args[1]) : preset.minutes();
        String scope = args.length > 2 ? args[2] : preset.scope();
        if (!policy.enabled() || args.length > 3 || minutes < 1 || minutes > policy.maximum() || !preset.scopes().contains(scope)) {
            throw new IllegalArgumentException();
        }
        if (preset.confirm()) {
            call.platform().ui().open(player, new cn.chlchun.yiyundomain.paper.ui.page.ConfirmPage(
                    Component.text(preset.display().name()), java.util.List.of(Component.text(scope + " · " + minutes + "m"),
                    Component.text(String.join(", ", preset.categories()))), Component.text(preset.display().name()), view -> {
                        if (sessions.configure(player, args[0], preset, minutes, scope)) { view.notice(text("bypass.enabled")); }
                        else { view.fail(text("access.help.bypass")); }
                    }));
            return;
        }
        if (!sessions.configure(player, args[0], preset, minutes, scope)) { throw new IllegalArgumentException(); }
        call.send("bypass.enabled");
        player.sendMessage(Component.text(preset.display().name()));
    }

    private static void trace(Call call, Player player, String[] args) {
        var trace = call.platform().guard().trace();
        if (args[0].equals("show") || args[0].equals("stop")) {
            var results = trace.results(player.getUniqueId(), args[0].equals("stop"));
            if (results.isEmpty()) { call.send("admin.inspect_empty"); }
            results.forEach(line -> player.sendMessage(Component.text(line)));
            return;
        }
        boolean environment = args[0].equals("environment");
        if (!environment && !args[0].equals("player") && !args[0].equals("domain")) { throw new IllegalArgumentException(); }
        UUID target = args[0].equals("player") ? call.target(args[1]) : null;
        var domain = args[0].equals("domain") ? call.domain(args[1]) : null;
        if (!environment && target == null && domain == null) { return; }
        int index = environment ? 1 : 2;
        if (!trace.start(player.getUniqueId(), target, domain == null ? null : domain.id(), environment,
                args.length > index ? Integer.parseInt(args[index]) : 30)) { throw new IllegalArgumentException(); }
        call.send("access.tracing");
    }

    private static RoleId role(RoleBook book, String name) {
        return book.roles().stream().filter(role -> role.id().value().equalsIgnoreCase(name) || role.name().equalsIgnoreCase(name))
                .findFirst().orElseThrow(IllegalArgumentException::new).id();
    }

    private static void edit(Call call, Player player, String command, String[] args) {
        var snapshot = call.snapshot();
        var book = snapshot.roles(player.getUniqueId());
        var current = book.authority();
        Authority changed;
        if (command.equals("access") && Set.of("menu", "grant", "grants").contains(args[0])) {
            call.platform().ui().open(player, Pages.of(args[0].equals("menu") ? "access" : args[0]));
            return;
        }
        if (args[0].equals("list")) {
            if (command.equals("team")) {
                call.platform().ui().open(player, Pages.of("teams"));
            } else {
                for (var role : book.roles()) {
                    player.sendMessage(Component.text(role.id() + " · " + role.name() + " · " + current.powers().getOrDefault(role.id().value(), Map.of())));
                }
                call.platform().access().identities().forEach(source -> player.sendMessage(Component.text(call.platform().access().label(source))));
            }
            return;
        }
        if (command.equals("team")) {
            if (args[0].equals("create") && args.length == 1) { call.send("team.blank"); return; }
            var team = current.team(args[1]);
            if (args[0].equals("create")) {
                if (args.length != 2 || !Authority.Team.validName(args[1])) { call.send("team.invalid"); return; }
                if (current.teamNameTaken(args[1], null)) { call.send("team.duplicate", arg("name", args[1])); return; }
                int max = call.platform().accessLimits(player.getUniqueId()).teams();
                if (current.teams().size() >= max) { call.send("team.full", arg("used", current.teams().size()), arg("max", max)); return; }
                changed = current.update(new Authority.Team(UUID.randomUUID(), args[1], Map.of()), false);
                call.reply(call.platform().services().roles().authority(call.actor(), book.version(), _ -> changed), "team.created", arg("name", args[1]));
                return;
            } else {
                if (team == null) { throw new IllegalArgumentException(); }
                switch (args[0]) {
                    case "rename" -> {
                        if (args.length != 3 || !Authority.Team.validName(args[2])) { call.send("team.invalid"); return; }
                        if (current.teamNameTaken(args[2], team.id())) { call.send("team.duplicate", arg("name", args[2])); return; }
                        changed = current.update(new Authority.Team(team.id(), args[2], team.members()), false);
                    }
                    case "delete" -> {
                        if (args.length != 3 || !args[2].equals("confirm")) { throw new IllegalArgumentException(); }
                        changed = current.update(team, true);
                    }
                    case "add", "remove" -> {
                        UUID target = call.target(args[2]);
                        if (target == null) { return; }
                        long minutes = args.length > 3 ? Long.parseLong(args[3]) : 0;
                        if (minutes < 0 || minutes > 43200 || args.length > 3 && minutes == 0) { throw new IllegalArgumentException(); }
                        long until = args[0].equals("remove") ? 0 : minutes == 0 ? Long.MAX_VALUE : System.currentTimeMillis() + minutes * 60000;
                        changed = current.update(team.member(target, until), false);
                    }
                    case "bind", "unbind" -> {
                        var domain = call.domain(args[2]);
                        if (domain == null) { return; }
                        changed = current.bind(domain, team.key(), args[0].equals("bind") ? role(book, args[3]) : null);
                    }
                    default -> throw new IllegalArgumentException();
                }
            }
        } else {
            switch (args[0]) {
                case "bind", "unbind" -> {
                    var domain = call.domain(args[2]);
                    if (domain == null) { return; }
                    if (args[1].startsWith("team:") || args[0].equals("bind") && !call.platform().access().identities().contains(args[1])) {
                        throw new IllegalArgumentException();
                    }
                    changed = current.bind(domain, args[1], args[0].equals("bind") ? role(book, args[3]) : null);
                }
                case "delegate" -> {
                    if (!Set.of("on", "off").contains(args[2])) { throw new IllegalArgumentException(); }
                    changed = current.delegate(role(book, args[1]), args[2].equals("on"));
                }
                case "role" -> changed = current.power(role(book, args[1]).value(), Management.parse(args[2]),
                        TriState.valueOf(args[3].toUpperCase(Locale.ROOT)));
                case "member", "check" -> {
                    var domain = call.domain(args[1]);
                    UUID target = call.target(args[2]);
                    if (domain == null || target == null) { return; }
                    if (!domain.owner().equals(player.getUniqueId())) { call.send("ui.need.owner"); return; }
                    var operation = Management.parse(args[3]);
                    if (args[0].equals("check")) {
                        player.sendMessage(Component.text(operation.key() + " · " + ManagementAccess.explain(snapshot, domain, target, operation)));
                        return;
                    }
                    var member = snapshot.member(domain.id(), target);
                    if (member == null) { call.send("failure.not_member"); return; }
                    changed = current.power(Authority.personal(domain, member), operation, TriState.valueOf(args[4].toUpperCase(Locale.ROOT)));
                }
                default -> throw new IllegalArgumentException();
            }
        }
        call.reply(call.platform().services().roles().authority(call.actor(), book.version(), _ -> changed), "access.saved");
    }
}
