package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class TeamPicker extends RosterPage<UUID> {
    private final @Nullable Set<UUID> draft;
    private final Authority.@Nullable Team team;
    private final long minutes;

    TeamPicker(Set<UUID> draft) {
        this.draft = draft;
        this.team = null;
        this.minutes = 0;
        selected.addAll(draft);
    }

    TeamPicker(Authority.Team team, long minutes) {
        this.draft = null;
        this.team = team;
        this.minutes = minutes;
    }

    @Override public String id() { return "teams"; }

    static Row player(View view, UUID player, boolean online) {
        return new Row("player_" + player, Icon.head(player), Component.text(view.name(player)),
                List.of(text(online ? "ui.teams.online" : "ui.teams.offline")));
    }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text(team == null ? "ui.teams.pick" : "ui.teams.add"), Icons.MEMBERS)
                .variant("picker").list(text("ui.teams.no_players"));
        var book = view.snapshot().roles(view.player());
        if (team != null && !team.equals(book.authority().team(team.key()))) { return screen.info(text("ui.teams.error")).build(); }
        long now = view.now().toEpochMilli();
        int active = team == null ? 0 : (int) team.members().values().stream().filter(until -> until > now).count();
        int capacity = Math.max(0, view.accessLimits().members() - active);
        var count = text("ui.teams.selected", arg("count", selected.size()), arg("max", capacity));
        screen.info(count).info(text(team == null ? "ui.selection.draft" : "ui.teams.review_add"));
        if (team != null) { screen.info(Component.text(team.name())).info(Input.Number.duration(minutes)); }
        String query = searchList(view, screen);
        var online = new LinkedHashSet<>(view.online());
        var candidates = new LinkedHashSet<>(online);
        candidates.addAll(selected);
        if (!query.isEmpty()) {
            var exact = view.find(query);
            if (exact != null) { candidates.add(exact); }
            for (var name : view.names(query, 256)) {
                var found = view.find(name);
                if (found != null) { candidates.add(found); }
            }
        }
        var players = candidates.stream().filter(player -> !player.equals(view.player())
                && (team == null || team.members().getOrDefault(player, 0L) <= now)
                && FlagChoices.matches(view, query, view.name(player), player)).toList();
        choices(view, screen, capacity, players, player -> player, (next, player) -> !player.equals(next.player()),
                player -> player(view, player, online.contains(player)));
        screen.button("apply_selection", Icons.CONFIRM).primary().line(count)
                .blocked(team != null && selected.isEmpty() ? text("ui.teams.none_selected") : null)
                .on((next, _) -> {
                    if (selected.size() + active > next.accessLimits().members()) {
                        next.fail(text("ui.teams.capacity", arg("max", next.accessLimits().members())));
                    } else if (draft != null) {
                        draft.clear();
                        draft.addAll(selected);
                        next.back();
                    } else if (team != null && !selected.isEmpty()) { review(next, book, team); }
                });
        return screen.build();
    }

    private void review(View view, RoleBook book, Authority.Team target) {
        long now = view.now().toEpochMilli();
        long expires = minutes == 0 ? Long.MAX_VALUE : now + minutes * 60_000;
        var members = new HashMap<>(target.members());
        members.values().removeIf(until -> until <= now);
        selected.forEach(player -> members.put(player, expires));
        var updated = new Authority.Team(target.id(), target.name(), members);
        long grants = book.authority().bindings().stream().filter(binding -> binding.source().equals(target.key()) && binding.until() > now).count();
        var summary = new ArrayList<Component>();
        summary.add(Component.text(target.name()));
        summary.add(text("ui.teams.count", arg("count", selected.size())));
        selected.stream().limit(6).map(view::name).map(Component::text).forEach(summary::add);
        if (selected.size() > 6) { summary.add(text("ui.teams.more", arg("count", selected.size() - 6))); }
        summary.add(GrantsPage.expiry(expires));
        summary.add(text("ui.teams.impact", arg("count", grants)));
        view.open(new ConfirmPage(text("ui.teams.add"), summary, text("ui.teams.add"), confirm -> confirm.run(() ->
                confirm.services().roles().authority(confirm.actor(), book.version(), current -> current.update(updated, false)),
                _ -> confirm.backFrom(this))));
    }
}
