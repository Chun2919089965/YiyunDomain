package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Input;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

final class TeamsPage extends Page {
    private final @Nullable String source;
    private final boolean bindings;
    static Page preview(View view, String variant) {
        if (variant.equals("create")) { return create(); }
        if (variant.equals("overview")) { return new TeamsPage(); }
        var team = view.snapshot().roles(view.player()).authority().teams().getFirst();
        if (variant.equals("picker")) { return new TeamPicker(new LinkedHashSet<>()); }
        if (variant.equals("rename")) { return new Rename(team); }
        if (variant.equals("detail")) { return RosterPage.detail("teams", TeamPicker.player(view, view.player(), true)); }
        return new TeamsPage(team.key(), variant.equals("bindings"));
    }

    TeamsPage() { this(null, false); }
    private TeamsPage(@Nullable String source, boolean bindings) { this.source = source; this.bindings = bindings; }
    @Override public String id() { return "teams"; }

    @Override public Screen render(View view) {
        var book = view.snapshot().roles(view.player());
        var title = source == null ? text("ui.teams.title") : bindings ? text("ui.teams.bindings") : text("ui.teams.manage");
        var screen = Screen.of(this, title, Icons.MEMBERS).list(text(source == null ? "ui.teams.empty" : bindings ? "ui.teams.no_domains" : "ui.teams.no_members"))
                .variant(source == null ? "overview" : bindings ? "bindings" : "members");
        long now = view.now().toEpochMilli();
        String query = searchList(view, screen);
        if (source == null) {
            int used = book.authority().teams().size();
            int limit = view.accessLimits().teams();
            var usage = RosterSummary.usage("teams", used, limit);
            screen.info(usage).info(text("ui.teams.intro"));
            screen.button("create", Icons.ADD).primary().line(usage).blocked(RosterSummary.full("teams", used, limit)).opens(TeamsPage::create);
            for (var team : book.authority().teams()) {
                if (!FlagChoices.matches(view, query, team.name(), team.key())) { continue; }
                screen.entry("team_" + team.id(), Icons.MEMBERS, Component.text(team.name()))
                        .line(text("ui.teams.count", arg("count", team.members().values().stream().filter(until -> until > now).count()))).opens(() -> new TeamsPage(team.key(), false));
            }
        } else if (bindings) {
            var team = book.authority().team(source);
            if (team == null) { return screen.info(text("ui.gone.text")).build(); }
            var identity = Component.text(team.name());
            var audience = text("ui.teams.count", arg("count", team.members().values().stream().filter(until -> until > now).count()));
            screen.info(identity).info(audience);
            var options = new java.util.ArrayList<Input.Option>();
            options.add(new Input.Option("-", text("ui.teams.unbind")));
            book.roles().forEach(role -> options.add(new Input.Option(role.id().value(), Roles.name(role))));
            screen.choice("role", Icons.ROLES, "-", options);
            for (var domain : view.snapshot().ownedBy(view.player())) {
                if (!FlagChoices.matches(view, query, domain.name(), view.server(domain.server()), domain.id())) { continue; }
                var bound = book.authority().bindings().stream().filter(binding -> binding.applies(domain) && binding.role() != null && binding.source().equals(source))
                        .findFirst().orElse(null);
                Component previous = bound == null ? text("ui.teams.unbound") : Roles.name(book.find(bound.role()));
                var row = screen.entry("domain_" + domain.id(), Icons.of(domain), Component.text(domain.name())).line(previous);
                if (bound != null) { row.line(bound.until() > now ? GrantsPage.expiry(bound.until()) : text("ui.grants.expired")); }
                row
                        .on((next, _) -> {
                            var selected = form().text("role");
                            RoleId role = selected.equals("-") ? null : new RoleId(selected);
                            if (java.util.Objects.equals(role, bound == null ? null : bound.role())
                                    && (bound == null || bound.until() == Long.MAX_VALUE)) { return; }
                            Component updated = role == null ? text("ui.teams.unbound") : Roles.name(book.find(role));
                            Component change = text("ui.management.change", arg("from", previous), arg("to", updated));
                            next.open(new ConfirmPage(text("ui.teams.bindings"), List.of(identity, audience, Component.text(domain.name()),
                                    change, text(role == null ? "ui.grants.keep" : "ui.teams.forever")), text(role == null ? "ui.teams.unbind" : "ui.teams.bindings"),
                                    confirm -> confirm.run(() -> confirm.services().roles().authority(confirm.actor(), book.version(),
                                            current -> current.bind(domain, source, role)), _ -> confirm.back())));
                        });
            }
        } else {
            var team = book.authority().team(source);
            if (team == null) { return screen.info(text("ui.gone.text")).build(); }
            long grants = book.authority().bindings().stream().filter(binding -> binding.source().equals(source) && binding.until() > now).count();
            var impact = text("ui.teams.impact", arg("count", grants));
            screen.info(Component.text(team.name())).info(impact);
            long active = team.members().values().stream().filter(until -> until > now).count();
            screen.info(text("ui.teams.roster", arg("count", active), arg("max", view.accessLimits().members())));
            boolean modern = view.hasButton(id(), "profile");
            if (modern) {
                screen.button("profile", Icons.MEMBERS).label(Component.text(team.name())).line(impact)
                        .line(text("ui.teams.roster", arg("count", active), arg("max", view.accessLimits().members())))
                        .hint(text(view.dialog() ? "ui.teams.rename" : "ui.teams.profile_hint"))
                        .on((next, click) -> {
                            if (view.dialog() || click.isRight()) { next.open(new Rename(team)); }
                            else { next.open(new TeamsPage(source, true)); }
                        });
            } else {
                screen.input("name", Icons.EDIT, team.name(), 32).desc();
                screen.button("rename", Icons.SAVE).on((next, _) -> rename(next, book, team, form().text("name"), false));
            }
            var grant = screen.button("grant", Icons.RULES).desc().blocked(view.accessLimits().teamGrants() ? null : text("ui.teams.no_grants"))
                    .opens(() -> GrantPage.source(team.key()));
            if (view.dialog() || !modern) {
                screen.button("bindings", Icons.ROLES).desc().opens(() -> new TeamsPage(source, true));
            } else { grant.shortcut(view, "grant_team", "bind_team", (next, _) -> next.open(new TeamsPage(source, true))); }
            screen.button("records", Icon.of("minecraft:book")).line(impact).opens(() -> GrantsPage.team(team.key(), true))
                    .shortcut(view, "active_grants", "all_grants", (next, _) -> next.open(GrantsPage.team(team.key(), false)));
            if (view.dialog()) {
                screen.choice("operation", Icons.EDIT, "renew", List.of(new Input.Option("renew", text("ui.teams.renew")),
                        new Input.Option("kick", text("ui.teams.kick"))));
            }
            boolean available = duration(view, screen);
            var add = screen.button("add", Icons.ADD).blocked(available ? null : text("failure.access_limit"));
            if (available) { add.line(Input.Number.duration(form().number("minutes"))); }
            if (view.hasButton(id(), "apply_selection")) {
                add.blocked(active >= view.accessLimits().members() ? text("ui.teams.capacity", arg("max", view.accessLimits().members())) : null)
                        .opens(() -> new TeamPicker(team, form().number("minutes")));
            } else {
                add.opens(() -> new PlayerPicker(text("ui.teams.add"), player -> active < view.accessLimits().members()
                        || team.members().getOrDefault(player, 0L) > now, (picker, player) -> {
                    long minutes = form().number("minutes");
                    long until = minutes == 0 ? Long.MAX_VALUE : picker.now().toEpochMilli() + minutes * 60_000;
                    picker.back();
                    membership(picker, book, team, player, until, grants, impact);
                }));
            }
            team.members().forEach((player, until) -> {
                if (until <= now || !FlagChoices.matches(view, query, view.name(player), player)) { return; }
                screen.entry("player_" + player, Icon.head(player), Component.text(view.name(player)))
                    .line(GrantsPage.expiry(until)).state(until == Long.MAX_VALUE ? "permanent" : "timed")
                    .hint(text(view.dialog() ? "ui.teams.choose" : "ui.teams.shortcut")).on((next, click) -> {
                        boolean kick = view.dialog() ? form().text("operation").equals("kick") : click.isRight();
                        if (!kick && !available) { next.fail(text("failure.access_limit")); return; }
                        long minutes = form().number("minutes");
                        long updated = minutes == 0 ? Long.MAX_VALUE : next.now().toEpochMilli() + minutes * 60_000;
                        membership(next, book, team, player, kick ? 0 : updated, grants, impact);
                    });
            });
            screen.button("delete", Icons.DELETE).danger().on((next, _) -> next.open(new ConfirmPage(text("ui.teams.delete"),
                    List.of(Component.text(team.name()), impact, text("ui.teams.warning")), text("ui.teams.delete"), confirm -> confirm.run(() ->
                    confirm.services().roles().authority(confirm.actor(), book.version(), current -> current.update(team, true)),
                    _ -> { confirm.back(); confirm.back(); }))));
        }
        return screen.build();
    }

    private static boolean duration(View view, Screen.Builder screen) {
        var limits = view.accessLimits();
        var settings = view.accessSettings();
        int minimum = limits.permanent() && settings.permanent() ? 0 : 1;
        int maximum = Math.min(limits.minutes(), settings.grantMinutes());
        if (settings.custom()) {
            var duration = screen.duration(Icons.TIME, minimum, maximum);
            if (minimum == 0) { duration.about(text("ui.teams.zero")); }
        } else {
            var options = settings.durations().stream().filter(value -> value >= minimum && value <= maximum)
                    .map(value -> new Input.Option(value.toString(), Input.Number.duration(value))).toList();
            if (options.isEmpty()) { screen.info(text("failure.access_limit")); return false; }
            screen.choice("minutes", Icons.TIME, options.getFirst().value(), options);
        }
        return true;
    }

    private static @Nullable Component problem(Authority authority, String name, @Nullable UUID except) {
        if (name.isBlank()) { return text("ui.teams.blank"); }
        if (!Authority.Team.validName(name)) { return text("ui.teams.name.desc"); }
        return authority.teamNameTaken(name, except) ? text("ui.teams.duplicate", arg("name", name)) : null;
    }

    private static void rename(View view, RoleBook book, Authority.Team team, String name, boolean back) {
        var problem = problem(book.authority(), name, team.id());
        if (problem != null) { view.fail(problem); return; }
        var changed = new Authority.Team(team.id(), name, team.members());
        view.run(() -> view.services().roles().authority(view.actor(), book.version(), current -> current.update(changed, false)),
                _ -> { if (back) { view.back(); } else { view.refresh(); } });
    }

    private static final class Rename extends Page {
        private final Authority.Team team;
        Rename(Authority.Team team) { this.team = team; }
        @Override public String id() { return "teams"; }
        @Override public Screen render(View view) {
            var book = view.snapshot().roles(view.player());
            var screen = Screen.of(this, text("ui.teams.rename"), Icons.EDIT).variant("rename");
            if (!team.equals(book.authority().team(team.key()))) { return screen.info(text("ui.teams.error")).build(); }
            screen.input("name", Icons.EDIT, team.name(), 32).desc();
            screen.info(text("ui.management.change", arg("from", team.name()), arg("to", form().text("name"))));
            screen.button("rename", Icons.SAVE).primary().blocked(view.dialog() ? null : problem(book.authority(), form().text("name"), team.id()))
                    .on((next, _) -> rename(next, book, team, form().text("name"), true));
            return screen.build();
        }
    }

    static Page create() {
        return new Create((next, team) -> next.replace(new TeamsPage(team.key(), false)));
    }

    static final class Create extends Page {
        private final Set<UUID> selected = new LinkedHashSet<>();
        private final BiConsumer<View, Authority.Team> created;

        Create(BiConsumer<View, Authority.Team> created) { this.created = created; }

        @Override public String id() { return "teams"; }

        @Override public Screen render(View view) {
            var book = view.snapshot().roles(view.player());
            int used = book.authority().teams().size();
            var limits = view.accessLimits();
            var screen = Screen.of(this, text("ui.teams.create"), Icons.MEMBERS).variant("create");
            var roster = text("ui.teams.roster", arg("count", selected.size()), arg("max", limits.members()));
            screen.input("name", Icons.EDIT, "", 32).desc();
            boolean available = duration(view, screen);
            var time = Input.Number.duration(form().number("minutes"));
            screen.info(RosterSummary.usage("teams", used, limits.teams())).info(text("ui.teams.optional"))
                    .info(text("ui.teams.no_automatic_grants")).info(roster);
            if (!form().text("name").isBlank()) { screen.fact(text("ui.teams.preview_name", arg("name", form().text("name")))); }
            if (!selected.isEmpty()) { screen.fact(time); }
            var pick = screen.button("pick", Icons.ADD).line(roster).blocked(available || !selected.isEmpty() ? null : text("failure.access_limit"));
            selected.stream().limit(5).map(view::name).map(Component::text).forEach(pick::line);
            if (view.hasButton(id(), "apply_selection")) {
                pick.opens(() -> new TeamPicker(selected));
            } else {
                screen.list(text("ui.teams.optional"));
                String query = searchList(view, screen);
                pick.blocked(selected.size() >= limits.members() ? text("ui.teams.capacity", arg("max", limits.members())) : null)
                        .opens(() -> new PlayerPicker(text("ui.teams.pick"), player -> !selected.contains(player), (next, player) -> {
                            selected.add(player);
                            next.back();
                        }));
                for (var player : selected) {
                    if (!FlagChoices.matches(view, query, view.name(player), player)) { continue; }
                    screen.entry("player_" + player, Icon.head(player), Component.text(view.name(player)))
                            .hint(text("ui.teams.remove")).on((next, _) -> { selected.remove(player); next.refresh(); });
                }
            }
            var submit = screen.button("submit", Icons.CONFIRM).primary().line(roster).blocked(RosterSummary.full("teams", used, limits.teams()));
            if (!selected.isEmpty()) { submit.line(time).blocked(available ? null : text("failure.access_limit")); }
            if (!view.dialog()) { submit.blocked(problem(book.authority(), form().text("name"), null)); }
            submit.on((next, _) -> {
                String name = form().text("name").strip();
                var problem = problem(book.authority(), name, null);
                if (problem != null) { next.fail(problem); return; }
                if (selected.size() > limits.members()) { next.fail(text("ui.teams.capacity", arg("max", limits.members()))); return; }
                long minutes = form().number("minutes");
                long until = minutes == 0 ? Long.MAX_VALUE : next.now().toEpochMilli() + minutes * 60_000;
                var members = selected.stream().collect(Collectors.toMap(player -> player, _ -> until));
                var team = new Authority.Team(UUID.randomUUID(), name, members);
                next.run(() -> next.services().roles().authority(next.actor(), book.version(), current -> current.update(team, false)),
                        _ -> {
                            created.accept(next, team);
                            next.celebrate(text("ui.teams.created", arg("name", name)));
                        });
            });
            return screen.build();
        }
    }

    private static void membership(View view, RoleBook book, Authority.Team team, UUID player, long until, long grants, Component impact) {
        UnaryOperator<Authority> change = current -> current.update(team.member(player, until), false);
        boolean existing = team.members().containsKey(player);
        if (grants == 0 && !existing) { save(view, book, change); return; }
        var action = text(until == 0 ? "ui.teams.kick" : existing ? "ui.teams.renew" : "ui.teams.add");
        var summary = List.of(Component.text(team.name()), Component.text(view.name(player)), impact,
                until == 0 ? text("ui.grants.keep") : GrantsPage.expiry(until));
        view.open(new ConfirmPage(action, summary, action, next -> next.run(() ->
                next.services().roles().authority(next.actor(), book.version(), change), _ -> next.back())));
    }

    private static void save(View view, RoleBook book, UnaryOperator<Authority> change) {
        try {
            Authority updated = change.apply(book.authority());
            view.run(() -> view.services().roles().authority(view.actor(), book.version(), _ -> updated), _ -> view.refresh());
        } catch (IllegalArgumentException invalid) { view.fail(text("ui.teams.error")); }
    }
}
