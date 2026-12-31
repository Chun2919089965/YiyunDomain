package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Callable;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

abstract class AdminReportPage<Report> extends Page {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    protected @Nullable Report result;
    private @Nullable Instant updated;
    private @Nullable Component progress;
    private boolean failed;

    static @Nullable Component denied(View view, boolean backups) {
        var runtime = view.adminHealth();
        if (!view.isAdmin() || runtime == null || !view.has(runtime.network() ? Permissions.ADMIN_NETWORK : Permissions.ADMIN)
                || backups && !view.has(Permissions.ADMIN)) { return text("ui.need.permission"); }
        return backups && !runtime.sqlite() ? text("ui.admin.sqlite_only") : null;
    }

    static Component time(Instant instant) { return Component.text(TIME.format(instant)); }

    final void open(View view) {
        view.open(this);
        if (progress == null && (failed || updated == null || !view.now().isBefore(updated.plusSeconds(3)))) { refresh(view); }
    }

    protected abstract void refresh(View view);
    protected final boolean loading() { return progress != null; }
    protected final boolean failed() { return failed; }
    protected abstract void contents(View view, Screen.Builder screen);
    protected abstract Component completion(View view, Report report);

    @Override public final Screen render(View view) {
        var screen = Screen.of(this, text("ui." + id() + ".title"), Icons.ADMIN);
        var denied = denied(view, this instanceof AdminBackupsPage);
        if (denied != null) { return screen.info(denied).build(); }
        Component state = progress != null ? progress : failed ? text("ui.report.failed") : updated == null
                ? text("ui.report.idle") : text("ui.report.updated", arg("time", time(updated)));
        screen.info(state);
        if (updated != null && (progress != null || failed)) { screen.info(text("ui.report.previous", arg("time", time(updated)))); }
        screen.button("refresh", progress != null ? Icon.of("LIGHT_BLUE_DYE") : failed ? Icon.of("RED_DYE") : Icons.REDO)
                .line(state).blocked(progress).on((next, _) -> refresh(next));
        contents(view, screen);
        return screen.build();
    }

    protected final void load(View view, String task, long cooldown, Function<YiyunDomainPlatform, Callable<Report>> query) {
        view.act((platform, player) -> {
            if (!platform.ui().showing(player, this)) { return; }
            var reason = denied(view, this instanceof AdminBackupsPage);
            if (reason != null) { view.fail(reason); return; }
            var work = query.apply(platform);
            var session = platform.sessions().of(player);
            if (progress != null || !session.beginAdminQuery(id())) { view.fail(text("ui.report.busy")); return; }
            String key = "admin-report-" + task;
            if (!session.tryUse(key, cooldown)) {
                session.endAdminQuery(id());
                view.fail(text("ui.report.cooldown", arg("seconds", Math.max(1, (session.remaining(key, cooldown) + 999) / 1000))));
                return;
            }
            progress = text("ui.report." + task);
            failed = false;
            if (view.dialog()) { view.refresh(); } else { view.notice(progress); }
            platform.schedulers().query(work).whenComplete((report, error) -> platform.schedulers().entity(player, () -> {
                session.endAdminQuery(id());
                progress = null;
                if (error != null) { platform.plugin().getSLF4JLogger().warn("管理面板查询失败: {}", task, error); }
                if (!platform.ui().showing(player, this)) { return; }
                var blocked = denied(view, this instanceof AdminBackupsPage);
                if (blocked != null) { result = null; updated = null; view.fail(blocked); return; }
                if (error != null) { failed = true; view.fail(text("ui.report.failed")); return; }
                result = report;
                updated = view.now();
                view.notice(completion(view, report));
            }));
        });
    }
}
