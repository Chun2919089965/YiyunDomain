/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.storage.StorageDiagnostics;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;

/// 管理员入口。
public final class AdminPage extends Page {
    private static final int BATCH = 3;
    private List<Component> details = List.of();
    private int offset;
    private boolean more;
    private boolean busy;
    private long nextScan;
    private String lastScan = "";

    @Override
    public String id() {
        return "admin";
    }

    @Override
    public Screen render(View view) {
        DomainSnapshot snapshot = view.snapshot();
        Screen.Builder screen = Screen.of(this, text("ui.admin.title"), Icons.ADMIN);
        if (!view.isAdmin()) {
            return screen.info(text("ui.need.permission")).build();
        }
        screen.info("ui.admin.total", Component.text(snapshot.size()));
        var health = view.adminHealth();
        if (health != null && view.has(health.network() ? Permissions.ADMIN_NETWORK : Permissions.ADMIN)
                && view.hasText(id(), "ui.admin.status")) {
            screen.info(text("ui.admin.status", arg("state", text("ui.admin.state." + health.state().toLowerCase(java.util.Locale.ROOT))),
                    arg("queue", health.queue()), arg("ms", health.commitMillis())));
            if (health.backupFailed()) { screen.info(text("ui.admin.backup_failed")); }
            if (!health.disabled().isEmpty()) { screen.info(text("ui.admin.disabled", arg("list", String.join(", ", health.disabled())))); }
            if (health.warnings() + health.fallback() + health.offline() > 0) {
                screen.info(text("ui.admin.alerts", arg("warnings", health.warnings()), arg("fallback", health.fallback()), arg("offline", health.offline())));
            }
            details.forEach(screen::info);
            screen.button("diagnose", Icons.SEARCH).on((next, _) -> load(next, "diagnose", 0));
            screen.button("finance", Icons.SALE).on((next, _) -> load(next, "finance", 0));
            if (health.sqlite() && view.has(Permissions.ADMIN)) {
                screen.button("verify", Icons.TIME).on((next, _) -> load(next, "verify", 0));
            }
            if (offset > 0) { screen.button("newer", Icons.UNDO).on((next, _) -> load(next, "finance", offset - BATCH)); }
            if (more) { screen.button("older", Icons.REDO).on((next, _) -> load(next, "finance", offset + BATCH)); }
        }
        screen.button("all", Icons.HOME).desc().line("ui.domains.found", Component.text(snapshot.size()))
                .opens(() -> new DomainsPage(DomainsPage.Filter.ALL));
        screen.button("frozen", Icons.FROZEN).line("ui.domains.found", Component.text(snapshot.frozenCount()))
                .opens(() -> new DomainsPage(DomainsPage.Filter.FROZEN));
        screen.button("archived", Icons.ARCHIVED).line("ui.domains.found", Component.text(snapshot.size() - snapshot.networkInWorldCount()))
                .opens(() -> new DomainsPage(DomainsPage.Filter.ARCHIVED));
        if (!view.servers().isEmpty()) {
            screen.button("servers", Icons.SERVER).desc().amount(view.servers().size()).opens(ServersPage::new);
        }
        screen.button("bypass", Icons.WAND).desc().state(view.isBypassing()).opens(BypassPage::new);
        screen.button("reload", Icons.REDO).desc().blocked(view.has(Permissions.ADMIN) ? null : text("ui.need.permission")).on((v, _) -> v.act((platform, player) -> platform.reload(player, v::notice, v::fail)));
        return screen.build();
    }

    private record Report(List<Component> lines, boolean more) { }

    private void load(View view, String task, int start) {
        if (busy || task.equals(lastScan) && System.nanoTime() - nextScan < 0) { return; }
        view.act((platform, player) -> {
            String permission = platform.network().isEnabled() ? Permissions.ADMIN_NETWORK : Permissions.ADMIN;
            if (!view.has(permission) || task.equals("verify") && !view.has(Permissions.ADMIN)) {
                view.fail(text("ui.need.permission")); return;
            }
            busy = true;
            if (!task.equals("finance")) {
                lastScan = task;
                nextScan = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
            }
            var worlds = task.equals("diagnose")
                    ? org.bukkit.Bukkit.getWorlds().stream().map(org.bukkit.World::getUID).collect(java.util.stream.Collectors.toSet())
                    : java.util.Set.<java.util.UUID>of();
            platform.schedulers().query(() -> report(platform, task, start, worlds)).whenComplete((result, error) ->
                    platform.schedulers().entity(player, () -> {
                        busy = false;
                        if (!platform.ui().showing(player, this)) { return; }
                        if (!view.has(permission) || task.equals("verify") && !view.has(Permissions.ADMIN)) {
                            view.fail(text("ui.need.permission")); return;
                        }
                        if (error != null) {
                            platform.plugin().getSLF4JLogger().warn("读取管理面板失败: {}", task, error);
                            view.fail(text("ui.admin.failed")); return;
                        }
                        details = result.lines();
                        more = result.more();
                        offset = start;
                        view.refresh();
                    }));
        });
    }

    private static Report report(YiyunDomainPlatform platform, String task, int start, java.util.Set<java.util.UUID> worlds)
            throws java.io.IOException, cn.chlchun.yiyundomain.core.service.DomainStore.StoreException {
        var lines = new ArrayList<Component>();
        if (task.equals("verify")) {
            var archives = platform.backups().list();
            if (archives.isEmpty()) { lines.add(text("ui.admin.no_backup")); }
            else {
                String name = archives.getFirst();
                platform.backups().inspect(name, false);
                lines.add(text("ui.admin.verified", arg("file", name)));
            }
            return new Report(lines, false);
        }
        var diagnostics = new StorageDiagnostics(platform.database());
        if (task.equals("finance")) {
            var finance = diagnostics.finance(start, BATCH + 1);
            lines.add(text("ui.admin.pending", arg("database", finance.dialect().name()), arg("count", finance.pending()),
                    arg("outbox", finance.unpublished()), arg("locks", platform.journal().pending().size())));
            var escrow = finance.escrow();
            lines.add(text("ui.admin.escrow", arg("count", escrow.contracts()), arg("amount", escrow.deposits().amount().toPlainString())));
            var payments = finance.lines();
            payments.stream().limit(BATCH).forEach(payment -> {
                lines.add(text("ui.admin.payment", arg("kind", payment.kind()), arg("amount", payment.amount().amount().toPlainString()),
                        arg("fee", payment.fee().amount().toPlainString()), arg("state", payment.state().name())));
                lines.add(Component.text(payment.operation() + " / " + payment.line()));
            });
            lines.add(text("ui.admin.review"));
            return new Report(lines, payments.size() > BATCH);
        }
        var status = diagnostics.status();
        lines.add(text("ui.admin.pending", arg("database", status.dialect().name()), arg("count", status.pending()),
                arg("outbox", status.unpublished()), arg("locks", platform.journal().pending().size())));
        var check = diagnostics.check();
        var snapshot = platform.snapshot();
        long unloaded = snapshot.localRecords().stream().filter(record -> !worlds.contains(record.domain().world())).count();
        lines.add(text("ui.admin.integrity", arg("domains", status.domains()), arg("unloaded", unloaded), arg("teleports", check.teleportWarnings())));
        lines.add(text(check.hasErrors() ? "ui.admin.invalid" : "ui.admin.valid"));
        return new Report(lines, false);
    }
}
