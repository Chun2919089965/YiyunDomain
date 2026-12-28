package cn.chlchun.yiyundomain.paper.admin;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

public final class ReleaseMessages {
    private ReleaseMessages() { }

    public static void announce(Messages messages, CommandSender to, ReleaseCheck updates, ReleaseCheck.Release release) {
        show(messages, to, updates, release, false);
    }

    private static void show(Messages messages, CommandSender to, ReleaseCheck updates, ReleaseCheck.Release release, boolean notes) {
        var link = ClickEvent.openUrl(release.url());
        messages.send(to, "ops.update", arg("current", updates.current()), arg("version", release.tag()),
                arg("channel", updates.status().channel()), arg("date", release.published().isEmpty() ? "—" : release.published()),
                arg("url", Component.text(release.url()).clickEvent(link)));
        if (notes && release.notes().isEmpty()) { messages.line(to, text("ops.update_no_notes")); }
        release.notes().stream().limit(notes ? 8 : 3).forEach(line ->
                messages.line(to, text("ops.update_note", arg("line", Texts.inert(Component.text(line))))));
        if (to instanceof Player) {
            messages.line(to, text("ops.update_actions",
                    arg("changelog", Messages.button("ops.update_notes_button", "/yd admin update changelog")),
                    arg("download", text("ops.update_download_button").clickEvent(link)),
                    arg("ignore", Messages.button("ops.update_ignore_button", "/yd admin update ignore " + release.tag()))));
        }
    }

    public static void status(Messages messages, CommandSender to, ReleaseCheck updates) {
        var state = updates.status();
        var policy = state.policy();
        messages.send(to, "ops.update_status", arg("current", updates.current()), arg("mode", policy.channel()),
                arg("channel", state.channel()), arg("enabled", text(policy.enabled() ? "ops.update_enabled" : "ops.update_disabled")),
                arg("interval", policy.intervalHours()), arg("version", state.available().map(ReleaseCheck.Release::tag).orElse("—")));
        messages.line(to, text("ops.update_times", arg("attempt", time(state.lastAttempt())), arg("success", time(state.lastSuccess())),
                arg("next", policy.enabled() ? time(state.nextAttempt()) : "—"), arg("failures", state.failures())));
        messages.line(to, text("ops.update_ignored_list", arg("versions", policy.ignore().isEmpty() ? "—" : String.join(", ", policy.ignore()))));
    }

    private static String time(@Nullable Instant instant) {
        return instant == null ? "—" : instant.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    public static void result(Messages messages, CommandSender to, ReleaseCheck updates, boolean notes) {
        var state = updates.status();
        if (state.failures() > 0) {
            messages.send(to, "ops.update_failed");
            if (!notes || state.available().isEmpty()) { return; }
        }
        if (state.available().isEmpty()) {
            messages.send(to, state.lastSuccess() == null ? "ops.update_unchecked" : "ops.current");
            return;
        }
        show(messages, to, updates, state.available().get(), notes);
    }
}
