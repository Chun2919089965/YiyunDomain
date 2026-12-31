package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import cn.chlchun.yiyundomain.storage.StorageDiagnostics;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;

final class AdminHealthPage extends AdminReportPage<AdminHealthPage.Scan> {
    record Scan(StorageDiagnostics.Status status, StorageDiagnostics.Check check, long unloaded, int locks) { }
    private enum Level {
        OK("LIME_DYE"), WARNING("YELLOW_DYE"), ERROR("RED_DYE"), UNKNOWN("GRAY_DYE"), BUSY("LIGHT_BLUE_DYE");

        final Icon icon;
        Level(String material) { icon = Icon.of(material); }
        Component label() { return text("ui.health." + name().toLowerCase(java.util.Locale.ROOT)); }
        boolean issue() { return this == WARNING || this == ERROR; }
    }
    private record Card(String key, Level level, List<Component> lines) {
        Card(String key, Level level, Component... lines) { this(key, level, List.of(lines)); }
        Component title() { return text("ui.admin_health." + key); }
    }

    @Override public String id() { return "admin_health"; }

    @Override protected void refresh(View view) {
        load(view, "diagnose", 3000, platform -> {
            var worlds = Bukkit.getWorlds().stream().map(World::getUID).collect(Collectors.toSet());
            return () -> {
                var diagnostics = new StorageDiagnostics(platform.database());
                var status = diagnostics.status();
                var check = diagnostics.check();
                long unloaded = platform.snapshot().localRecords().stream().filter(record -> !worlds.contains(record.domain().world())).count();
                return new Scan(status, check, unloaded, platform.journal().pending().size());
            };
        });
    }

    private static Level warning(boolean condition) { return condition ? Level.WARNING : Level.OK; }

    private List<Card> cards(View view) {
        var runtime = view.adminHealth();
        var cards = new ArrayList<Card>();
        Level service = switch (runtime.state()) {
            case "RUNNING" -> warning(runtime.warnings() + runtime.fallback() + runtime.offline() > 0);
            case "DEGRADED" -> Level.WARNING;
            default -> Level.ERROR;
        };
        cards.add(new Card("service", service, AdminPage.status(runtime), text("ui.admin.alerts", arg("warnings", runtime.warnings()),
                arg("fallback", runtime.fallback()), arg("offline", runtime.offline()))));
        cards.add(new Card("queue", warning(view.queueWarning(runtime)), text("ui.health.queue", arg("count", runtime.queue()), arg("ms", runtime.commitMillis()))));
        cards.add(new Card("protection", runtime.state().equals("OBSERVE_ONLY") ? Level.ERROR : warning(!runtime.disabled().isEmpty()),
                text(runtime.state().equals("OBSERVE_ONLY") ? "ui.admin.state.observe_only" : "ui.health.enforcing"),
                runtime.disabled().isEmpty() ? text("ui.health.modules") : text("ui.admin.disabled", arg("list", String.join(", ", runtime.disabled())))));
        cards.add(new Card("backup", !runtime.sqlite() ? Level.UNKNOWN : runtime.backupFailed() ? Level.ERROR : view.automaticBackups() ? Level.OK : Level.UNKNOWN,
                text(!runtime.sqlite() ? "ui.admin.sqlite_only" : runtime.backupFailed() ? "ui.admin.backup_failed" : view.automaticBackups()
                        ? "ui.health.backup_enabled" : "ui.health.backup_off")));
        if (result == null) {
            for (String key : List.of("database", "domains", "worlds", "teleports", "payments")) {
                cards.add(new Card(key, Level.UNKNOWN, text("ui.report.idle")));
            }
            return cards;
        }
        var status = result.status();
        var check = result.check();
        cards.add(new Card("database", check.cursorErrors() > 0 || check.foreignKeyErrors() > 0 ? Level.ERROR : Level.OK,
                text("ui.health.database", arg("type", status.dialect().name()), arg("history", status.history())),
                text("ui.health.cursors", arg("count", check.cursorErrors())), check.foreignKeyErrors() < 0 ? text("ui.health.no_fk")
                        : text("ui.health.foreign", arg("count", check.foreignKeyErrors()))));
        boolean domainErrors = check.hierarchyErrors() > 0 || check.invalidListings() > 0 || check.invalidGrants() > 0;
        cards.add(new Card("domains", domainErrors ? Level.ERROR : Level.OK,
                text("ui.health.records", arg("domains", status.domains()), arg("members", status.members())),
                text("ui.health.errors", arg("hierarchy", check.hierarchyErrors()), arg("listings", check.invalidListings()), arg("grants", check.invalidGrants())),
                text(domainErrors ? "ui.admin.invalid" : "ui.admin.valid")));
        cards.add(new Card("worlds", warning(result.unloaded() > 0), text("ui.health.unloaded", arg("count", result.unloaded()))));
        cards.add(new Card("teleports", warning(check.teleportWarnings() > 0), text("ui.health.teleports", arg("count", check.teleportWarnings()))));
        cards.add(new Card("payments", result.locks() > 0 ? Level.ERROR : warning(status.pending() + status.unpublished() > 0),
                text("ui.admin.pending", arg("database", status.dialect().name()), arg("count", status.pending()),
                        arg("outbox", status.unpublished()), arg("locks", result.locks()))));
        return cards;
    }

    @Override protected Component completion(View view, Scan report) {
        var cards = cards(view);
        long warnings = cards.stream().filter(card -> card.level() == Level.WARNING).count();
        long errors = cards.stream().filter(card -> card.level() == Level.ERROR).count();
        return warnings + errors == 0 ? text("ui.health.clean") : text("ui.health.alert", arg("warnings", warnings), arg("errors", errors));
    }

    @Override protected void contents(View view, Screen.Builder screen) {
        var issues = new ArrayList<Component>();
        for (var card : cards(view)) {
            var level = loading() ? Level.BUSY : card.level();
            var item = screen.button(card.key(), level.icon).line(level.label());
            if (!loading()) { card.lines().forEach(item::line); }
            item.blocked(loading() ? text("ui.report.busy") : null).opens(() -> new AdminDetailsPage(card.title(), card.lines()))
                    .shortcut(view, "details", "scan", (next, _) -> refresh(next));
            if (card.level().issue()) {
                issues.add(card.title().append(Component.space()).append(card.level().label()));
                issues.addAll(card.lines());
            }
        }
        if (result != null && !loading() && !failed()) { screen.info(completion(view, result)); }
        screen.button("issues", Icons.HELP).blocked(loading() ? text("ui.report.busy") : result == null ? text("ui.report.idle") : null)
                .opens(() -> new AdminDetailsPage(text("ui.admin_health.issues"), issues));
    }
}
