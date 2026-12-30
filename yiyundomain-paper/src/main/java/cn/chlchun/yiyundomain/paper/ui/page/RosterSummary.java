package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class RosterSummary {
    private RosterSummary() { }

    static void shortcuts(View view, Screen.Builder screen) {
        var snapshot = view.snapshot();
        var authority = snapshot.roles(view.player()).authority();
        var limits = view.accessLimits();
        long now = view.now().toEpochMilli();
        long grants = authority.bindings().stream().filter(binding -> binding.source().startsWith("team:") && binding.until() > now).count();
        var grouped = authority.groups().stream().flatMap(group -> group.plots().stream()).collect(Collectors.toSet());
        long ungrouped = snapshot.ownedBy(view.player()).stream().filter(domain -> !grouped.contains(Authority.Plot.of(domain))).count();
        int groups = authority.groups().size();
        int teams = authority.teams().size();
        screen.argument("group_count", Component.text(groups)).argument("group_limit", Component.text(limits.groups()))
                .argument("team_count", Component.text(teams)).argument("team_limit", Component.text(limits.teams()))
                .argument("ungrouped_count", Component.text(ungrouped)).argument("team_grants", Component.text(grants));
        screen.button("groups", Icons.MAP).desc().line(usage("groups", groups, limits.groups()))
                .line(text("ui.groups.ungrouped", arg("count", ungrouped))).opens(GroupsPage::new)
                .shortcut(view, "groups", groups < limits.groups() ? "create_group" : null, (next, _) -> next.open(GroupsPage.create()));
        screen.button("teams", Icons.MEMBERS).desc().line(usage("teams", teams, limits.teams()))
                .line(text("ui.teams.grants", arg("count", grants))).opens(TeamsPage::new)
                .shortcut(view, "teams", teams < limits.teams() ? "create_team" : null, (next, _) -> next.open(TeamsPage.create()));
    }

    static Component usage(String page, int used, int limit) {
        return text("ui." + page + ".usage", arg("used", used), arg("max", limit), arg("remaining", Math.max(0, limit - used)));
    }

    static @Nullable Component full(String page, int used, int limit) {
        return used < limit ? null : text("ui." + page + ".full", arg("used", used), arg("max", limit));
    }
}
