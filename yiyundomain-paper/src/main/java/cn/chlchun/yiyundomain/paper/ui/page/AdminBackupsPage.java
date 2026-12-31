package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.time.Instant;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class AdminBackupsPage extends AdminReportPage<AdminBackupsPage.Archives> {
    record Archives(List<String> files, @Nullable String verified, @Nullable Instant checked) { }

    @Override public String id() { return "admin_backups"; }

    @Override protected void refresh(View view) {
        load(view, "archives", 750, platform -> () -> new Archives(platform.backups().list(), null, null));
    }

    void latest(View view) {
        view.open(this);
        verify(view, null);
    }

    private void verify(View view, @Nullable String selected) {
        load(view, "verify", 3000, platform -> () -> {
            var files = platform.backups().list();
            if (files.isEmpty()) { return new Archives(files, null, null); }
            String name = selected == null ? files.getFirst() : selected;
            platform.backups().inspect(name, false);
            return new Archives(files, name, Instant.now());
        });
    }

    @Override protected Component completion(View view, Archives report) {
        if (report.files().isEmpty()) { return text("ui.admin.no_backup"); }
        if (report.verified() != null) { return text("ui.admin.verified", arg("file", report.verified()), arg("time", time(report.checked()))); }
        return text("ui.backups.count", arg("count", report.files().size()));
    }

    @Override protected void contents(View view, Screen.Builder screen) {
        screen.info(text("ui.backups.read_only"));
        var latest = screen.button("latest", Icons.SEARCH).blocked(loading() ? text("ui.report.busy") : null).on((next, _) -> verify(next, null));
        screen.list(text(loading() ? "ui.report.busy" : result == null ? "ui.report.idle" : "ui.admin.no_backup"));
        if (result == null) { return; }
        var archives = result;
        if (!loading() && !failed()) { screen.info(completion(view, archives)); }
        if (archives.files().isEmpty()) { latest.line(text("ui.admin.no_backup")); return; }
        latest.line(Component.text(archives.files().getFirst()));
        if (!loading() && !failed() && archives.files().getFirst().equals(archives.verified())) { latest.line(completion(view, archives)); }
        screen.rows(archives.files(), (builder, name) -> {
            boolean verified = !loading() && !failed() && name.equals(archives.verified());
            var entry = builder.entry("archive_" + name, verified ? Icon.of("LIME_DYE") : Icons.SAVE, Component.text(name));
            if (verified) { entry.line(completion(view, archives)); }
            entry.line(text("ui.backups.read_only")).hint(text("ui.backups.verify")).blocked(loading() ? text("ui.report.busy") : null)
                    .on((next, _) -> verify(next, name));
        });
    }
}
