package cn.chlchun.yiyundomain.paper.admin;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.config.UpdatePolicy;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

public final class ReleaseMessages {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
            .withZone(ZoneId.systemDefault());

    private ReleaseMessages() { }

    public static void announce(Messages messages, CommandSender to, ReleaseCheck updates, ReleaseCheck.Release release) {
        show(messages, to, updates, release, false);
    }

    private static void show(Messages messages, CommandSender to, ReleaseCheck updates, ReleaseCheck.Release release, boolean notes) {
        if (to instanceof Player) {
            messages.line(to, card(updates.current(), release, notes));
            return;
        }
        messages.send(to, "ops.update", arg("current", updates.current()), arg("version", release.tag()),
                arg("channel", release.channel()), arg("date", release.published().isEmpty() ? "—" : release.published()),
                arg("url", Component.text(release.url()).clickEvent(ClickEvent.openUrl(release.url()))));
        if (!notes) { return; }
        if (release.notes().isEmpty()) { messages.line(to, text("ops.update_no_notes")); }
        release.notes().forEach(line ->
                messages.line(to, text("ops.update_note", arg("line", Texts.inert(Component.text(line))))));
    }

    static Component card(String current, ReleaseCheck.Release release, boolean expanded) {
        var lines = release.notes().stream().limit(expanded ? 8 : 3)
                .map(line -> text("ops.update_bullet", arg("line", Texts.inert(Component.text(expanded ? line : ReleaseCheck.shorten(line, 46))))))
                .toList();
        var summary = lines.isEmpty() ? text("ops.update_no_notes") : Component.join(JoinConfiguration.newlines(), lines);
        var actions = text("ops.update_actions",
                arg("changelog", Messages.button("ops.update_notes_button", "/yd admin update changelog")),
                arg("download", text("ops.update_download_button").clickEvent(ClickEvent.openUrl(release.url()))),
                arg("ignore", Messages.button("ops.update_ignore_button", "/yd admin update ignore " + release.tag())));
        return text("ops.update_card", arg("current", current), arg("version", UpdatePolicy.normalize(release.tag())),
                arg("channel", release.channel()), arg("date", release.published().isEmpty() ? "—" : release.published()),
                arg("summary", summary), arg("actions", actions));
    }

    public static void status(Messages messages, CommandSender to, ReleaseCheck updates) {
        var state = updates.status();
        var policy = state.policy();
        messages.send(to, "ops.update_status", arg("current", updates.current()), arg("mode", policy.channel()),
                arg("channel", state.channel()), arg("enabled", text(policy.enabled() ? "ops.update_enabled" : "ops.update_disabled")),
                arg("interval", policy.intervalHours()), arg("version", state.available().map(ReleaseCheck.Release::tag).orElse("—")));
        messages.line(to, text("ops.update_policy", arg("notify", text(policy.notifyAdmins() ? "ops.update_enabled" : "ops.update_disabled")),
                arg("refresh", policy.joinRefreshMinutes()), arg("remind", policy.remindHours())));
        messages.line(to, text("ops.update_local_times", arg("attempt", time(state.lastAttempt())), arg("success", time(state.lastSuccess())),
                arg("next", policy.enabled() ? time(state.nextAttempt()) : "—"), arg("failures", state.failures())));
        messages.line(to, text("ops.update_ignored_list", arg("versions", policy.ignore().isEmpty() ? "—" : String.join(", ", policy.ignore()))));
        if (state.problem() != null) { failure(messages, to, state); }
    }

    public static void failure(Messages messages, CommandSender to, ReleaseCheck.Status state) {
        messages.send(to, problem(state, "ops.update_problem"));
    }

    public static String console(Messages messages, ReleaseCheck.Status state) {
        return messages.plain(Audience.empty(), state.problem() == null ? text("ops.update_recovered") : problem(state, "ops.update_warning"));
    }

    static Component problem(ReleaseCheck.Status state, String template) {
        var problem = state.problem();
        if (problem == null) { return text("ops.update_failed"); }
        Component retry;
        if (state.policy().enabled()) { retry = text("ops.update_local_retry", arg("time", time(state.nextAttempt()))); }
        else if (problem.rateLimited()) { retry = text("ops.update_manual_limit", arg("time", time(state.nextAttempt()))); }
        else { retry = text("ops.update_manual"); }
        return text(template, arg("reason", text(problem.key(), arg("detail", problem.detail()))), arg("retry", retry));
    }

    private static String time(@Nullable Instant instant) {
        return instant == null ? "—" : TIME.format(instant);
    }

    public static void result(Messages messages, CommandSender to, ReleaseCheck updates, boolean notes) {
        var state = updates.status();
        if (state.failures() > 0) {
            failure(messages, to, state);
            if (!notes || state.available().isEmpty()) { return; }
        }
        if (state.available().isEmpty()) {
            messages.send(to, state.lastSuccess() == null ? "ops.update_unchecked" : "ops.current");
            return;
        }
        show(messages, to, updates, state.available().get(), notes);
    }
}
