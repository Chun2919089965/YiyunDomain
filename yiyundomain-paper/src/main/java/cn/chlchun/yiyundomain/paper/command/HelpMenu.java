package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.Permissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

record HelpMenu(boolean player, boolean admin, boolean bypass, Predicate<String> allowed) {
    enum Section {
        START, LAND, ACCESS, TOOLS, ADMIN;

        String id() { return name().toLowerCase(Locale.ROOT); }
    }

    static HelpMenu forSender(CommandSender sender) {
        return new HelpMenu(sender instanceof Player, Permissions.isAdmin(sender), sender instanceof Player && Permissions.canBypass(sender),
                sender::hasPermission);
    }

    boolean visible(Section section) {
        return switch (section) {
            case START -> true;
            case ADMIN -> admin || bypass;
            default -> player;
        };
    }

    static void show(DomainCommands.Call call, Section section) {
        var menu = forSender(call.sender());
        var wand = section == Section.LAND && call.sender() instanceof Player player && player.hasPermission(Permissions.CREATE)
                ? call.platform().wand().name(player) : Component.empty();
        for (var line : menu.lines(section, wand)) { call.messages().line(call.sender(), line); }
    }

    List<Component> lines(Section section, Component wand) {
        if (!visible(section)) { return List.of(); }
        var lines = new ArrayList<Component>();
        lines.add(text("help.header", arg("section", text("help.section." + section.id()))));
        if (player) {
            var tabs = Arrays.stream(Section.values()).filter(this::visible).map(tab -> {
                var title = text("help.section." + tab.id());
                String command = "/yd help " + tab.id();
                return tab == section ? text("help.selected", arg("title", title)) : text("help.tab", arg("title", title))
                        .hoverEvent(Component.text(command)).clickEvent(ClickEvent.runCommand(command));
            }).toList();
            lines.add(Component.join(JoinConfiguration.spaces(), tabs));
        }
        switch (section) {
            case START -> {
                if (player) {
                    row(lines, "menu", "");
                    row(lines, "manage", "menu");
                    row(lines, "list", "list");
                    row(lines, "group", "group");
                    row(lines, "team", "team");
                    row(lines, "access", "access");
                    row(lines, "inbox", "inbox");
                } else {
                    row(lines, "version", "version");
                    if (admin) {
                        row(lines, "list_player", "list ");
                        row(lines, "admin", "help admin");
                    }
                }
            }
            case LAND -> {
                if (allowed.test(Permissions.CREATE)) {
                    lines.add(text("help.claim", arg("wand", wand)));
                    row(lines, "create", "create");
                }
                if (allowed.test(Permissions.WAND)) { row(lines, "wand", "wand"); }
                row(lines, "region", "region");
                row(lines, "resize", "resize");
                row(lines, "rename", "rename ");
                row(lines, "delete", "delete ");
                row(lines, "recycle", "recycle");
            }
            case ACCESS -> {
                row(lines, "group", "group");
                row(lines, "team", "team");
                row(lines, "new_team", "team create ");
                row(lines, "member", "member add ");
                row(lines, "grant", "access grant");
                row(lines, "grants", "access grants");
                row(lines, "access", "access");
            }
            case TOOLS -> {
                row(lines, "info", "info");
                row(lines, "border", "border");
                if (allowed.test(Permissions.TELEPORT)) { row(lines, "tp", "tp "); }
                row(lines, "settp", "settp");
                row(lines, "stats", "stats");
                row(lines, "ui", "ui");
                row(lines, "language", "language");
                row(lines, "version", "version");
            }
            case ADMIN -> {
                if (admin) {
                    row(lines, "doctor", "admin doctor");
                    row(lines, "audit", "admin audit");
                    row(lines, "list_player", "list ");
                    if (allowed.test(Permissions.ADMIN)) {
                        row(lines, "limits", "admin limits ");
                        row(lines, "explain", "admin config explain ");
                        row(lines, "preview", "admin reload preview");
                    }
                }
                if (bypass) { row(lines, "bypass", "admin bypass "); }
            }
        }
        if (player) { lines.add(text("help.footer")); }
        return List.copyOf(lines);
    }

    private void row(List<Component> lines, String key, String suffix) {
        String command = suffix.isEmpty() ? "/yd" : "/yd " + suffix;
        Component line = text("help.entry", arg("command", command.stripTrailing()), arg("description", text("help." + key)));
        if (player) {
            line = line.hoverEvent(text("help.suggest", arg("command", command.stripTrailing())))
                    .clickEvent(ClickEvent.suggestCommand(command));
        }
        lines.add(line);
    }
}
