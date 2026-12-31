package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;

public final class AdminPage extends Page {
    private final AdminHealthPage health = new AdminHealthPage();
    private final AdminFinancePage finance = new AdminFinancePage();
    private final AdminBackupsPage backups = new AdminBackupsPage();
    private boolean reloading;
    private boolean bypassing;

    @Override public String id() { return "admin"; }

    @Override protected boolean refreshOnTick(View view) { return bypassing || view.isBypassing(); }

    static Component status(View.AdminHealth health) {
        return text("ui.admin.status", arg("state", text("ui.admin.state." + health.state().toLowerCase(Locale.ROOT))),
                arg("queue", health.queue()), arg("ms", health.commitMillis()));
    }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui.admin.title"), Icons.ADMIN);
        if (!view.isAdmin()) { return screen.info(text("ui.need.permission")).build(); }
        var snapshot = view.snapshot();
        screen.info("ui.admin.total", Component.text(snapshot.size()));
        var runtime = view.adminHealth();
        var denied = AdminReportPage.denied(view, false);
        var summary = new ArrayList<Component>();
        String material = "GRAY_DYE";
        if (runtime != null && denied == null) {
            summary.add(status(runtime));
            if (runtime.backupFailed()) { summary.add(text("ui.admin.backup_failed")); }
            if (!runtime.disabled().isEmpty()) { summary.add(text("ui.admin.disabled", arg("list", String.join(", ", runtime.disabled())))); }
            if (runtime.warnings() + runtime.fallback() + runtime.offline() > 0) {
                summary.add(text("ui.admin.alerts", arg("warnings", runtime.warnings()), arg("fallback", runtime.fallback()), arg("offline", runtime.offline())));
            }
            material = switch (runtime.state()) {
                case "RUNNING" -> summary.size() == 1 ? "LIME_DYE" : "YELLOW_DYE";
                case "DEGRADED" -> "YELLOW_DYE";
                default -> "RED_DYE";
            };
        }
        summary.forEach(screen::info);
        var state = screen.button("runtime", Icon.of(material)).blocked(denied)
                .opens(() -> new AdminDetailsPage(text("ui.admin.runtime"), summary));
        summary.forEach(state::line);
        screen.button("all", Icons.HOME).desc().line("ui.domains.found", Component.text(snapshot.size()))
                .opens(() -> new DomainsPage(DomainsPage.Filter.ALL));
        screen.button("frozen", Icons.FROZEN).line("ui.domains.found", Component.text(snapshot.frozenCount()))
                .opens(() -> new DomainsPage(DomainsPage.Filter.FROZEN));
        screen.button("archived", Icons.ARCHIVED).line("ui.domains.found", Component.text(snapshot.size() - snapshot.networkInWorldCount()))
                .opens(() -> new DomainsPage(DomainsPage.Filter.ARCHIVED));
        var diagnose = screen.button("diagnose", Icons.SEARCH).desc().blocked(denied).on((next, _) -> health.open(next));
        if (runtime != null && denied == null) { diagnose.line(status(runtime)); }
        screen.button("finance", Icons.SALE).desc().blocked(denied).on((next, _) -> finance.open(next));
        screen.button("verify", Icons.TIME).desc().blocked(AdminReportPage.denied(view, true))
                .on((next, _) -> backups.open(next)).shortcut(view, "backups", "verify", (next, _) -> backups.latest(next));
        var servers = view.servers();
        screen.button("servers", Icons.SERVER).desc().amount(servers.size()).blocked(servers.isEmpty() ? text("ui.admin.standalone") : null)
                .opens(ServersPage::new);
        bypassing = BypassPage.summary(view, screen);
        screen.button("reload", Icons.REDO).desc().blocked(!view.has(Permissions.ADMIN) ? text("ui.need.permission")
                : reloading ? text("ui.admin.reloading") : null).danger().hint(text("ui.admin.review_reload"))
                .opens(() -> new ConfirmPage(text("ui.admin.reload"), List.of(text("ui.admin.reload.desc"), text("ui.admin.reload_warning")),
                        text("ui.admin.reload"), this::reload));
        screen.button("refresh", Icons.RESET).on((next, _) -> next.notice(text("ui.admin.refreshed")));
        return screen.build();
    }

    private void reload(View view) {
        view.back();
        view.act((platform, player) -> {
            if (!view.has(Permissions.ADMIN)) { view.fail(text("ui.need.permission")); return; }
            if (reloading) { view.fail(text("ui.admin.reloading")); return; }
            reloading = true;
            view.notice(text("ui.admin.reloading"));
            platform.reload(player, message -> finish(view, message, false), message -> finish(view, message, true));
        });
    }

    private void finish(View view, Component message, boolean failed) {
        reloading = false;
        view.act((platform, player) -> {
            if (!view.has(Permissions.ADMIN)) { return; }
            if (!platform.ui().showing(player, this)) { platform.messages().send(player, message); return; }
            var result = platform.messages().render(player, message);
            if (failed) { view.fail(result); } else { view.notice(result); }
        });
    }
}
