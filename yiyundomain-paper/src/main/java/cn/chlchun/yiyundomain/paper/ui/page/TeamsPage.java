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
import java.util.Map;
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
        String key = view.snapshot().roles(view.player()).authority().teams().getFirst().key();
        return new TeamsPage(key, variant.equals("bindings"));
    }

    TeamsPage() { this(null, false); }
    private TeamsPage(@Nullable String source, boolean bindings) { this.source = source; this.bindings = bindings; }
    @Override public String id() { return "teams"; }

    @Override public Screen render(View view) {
        var book = view.snapshot().roles(view.player());
        var screen = Screen.of(this, text("ui.teams.title"), Icons.MEMBERS).list(text(source == null ? "ui.teams.empty" : bindings ? "ui.teams.no_domains" : "ui.teams.no_members"))
                .variant(source == null ? "overview" : bindings ? "bindings" : "members");
        long now = view.now().toEpochMilli();
        if (source == null) {
            int used = book.authority().teams().size();
            int limit = view.accessLimits().teams();
            var usage = RosterSummary.usage("teams", used, limit);
            screen.info(usage).info(text("ui.teams.intro"));
            screen.button("create", Icons.ADD).primary().line(usage).blocked(RosterSummary.full("teams", used, limit)).opens(TeamsPage::create);
            for (var team : book.authority().teams()) {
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
            screen.input("name", Icons.EDIT, team.name(), 32).desc();
            screen.button("rename", Icons.SAVE).on((next, _) -> {
                String name = form().text("name").strip();
                if (valid(next, book.authority(), name, team.id())) {
                    save(next, book, current -> current.update(new Authority.Team(team.id(), name, team.members()), false));
                }
            });
            screen.button("grant", Icons.RULES).desc().blocked(view.accessLimits().teamGrants() ? null : text("ui.teams.no_grants")).opens(() -> GrantPage.source(team.key()));
            screen.button("bindings", Icons.ROLES).desc().opens(() -> new TeamsPage(source, true));
            duration(view, screen);
            screen.button("add", Icons.ADD).on((next, _) -> next.open(new PlayerPicker(text("ui.teams.add"), _ -> true, (picker, player) -> {
                if (active >= next.accessLimits().members() && team.members().getOrDefault(player, 0L) <= now) {
                    picker.back();
                    next.fail(text("ui.teams.capacity", arg("max", next.accessLimits().members())));
                    return;
                }
                long minutes = form().number("minutes");
                long until = minutes == 0 ? Long.MAX_VALUE : picker.now().toEpochMilli() + minutes * 60000;
                picker.back();
                membership(next, book, team, player, until, grants, impact);
            })));
            team.members().forEach((player, until) -> {
                if (until <= now) { return; }
                screen.entry("player_" + player, Icon.head(player), Component.text(view.name(player)))
                    .line(until == Long.MAX_VALUE ? text("ui.teams.permanent") : Component.text(java.time.Instant.ofEpochMilli(until).toString()))
                    .hint(text("ui.teams.remove")).on((next, _) -> membership(next, book, team, player, 0, grants, impact));
            });
            screen.button("delete", Icons.DELETE).danger().on((next, _) -> next.open(new ConfirmPage(text("ui.teams.delete"),
                    List.of(Component.text(team.name()), impact, text("ui.teams.warning")), text("ui.teams.delete"), confirm -> confirm.run(() ->
                    confirm.services().roles().authority(confirm.actor(), book.version(), current -> current.update(team, true)),
                    _ -> { confirm.back(); confirm.back(); }))));
        }
        return screen.build();
    }

    private static void duration(View view, Screen.Builder screen) {
        var limits = view.accessLimits();
        int minimum = limits.permanent() ? 0 : 1;
        screen.number("minutes", Icons.TIME, minimum, minimum, limits.minutes(), 1)
                .about(text(limits.permanent() ? "ui.teams.minutes.desc" : "ui.teams.limited", arg("max", limits.minutes())));
    }

    private static boolean valid(View view, Authority authority, String name, @Nullable UUID except) {
        if (name.isBlank()) { view.fail(text("ui.teams.blank")); }
        else if (!Authority.Team.validName(name)) { view.fail(text("ui.teams.name.desc")); }
        else if (authority.teamNameTaken(name, except)) { view.fail(text("ui.teams.duplicate", arg("name", name))); }
        else { return true; }
        return false;
    }

    private static Page create() {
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
            var screen = Screen.of(this, text("ui.teams.create"), Icons.MEMBERS).variant("create").list(text("ui.teams.optional"));
            screen.info(RosterSummary.usage("teams", used, limits.teams())).info(text("ui.teams.optional"))
                    .info(text("ui.teams.roster", arg("count", selected.size()), arg("max", limits.members())));
            screen.input("name", Icons.EDIT, "", 32).desc();
            duration(view, screen);
            screen.button("pick", Icons.ADD).blocked(selected.size() >= limits.members()
                    ? text("ui.teams.capacity", arg("max", limits.members())) : null)
                    .opens(() -> new PlayerPicker(text("ui.teams.pick"), player -> !selected.contains(player), (next, player) -> {
                        selected.add(player);
                        next.back();
                    }));
            for (var player : selected) {
                screen.entry("player_" + player, Icon.head(player), Component.text(view.name(player)))
                        .hint(text("ui.teams.remove")).on((next, _) -> {
                            selected.remove(player);
                            next.refresh();
                        });
            }
            screen.button("submit", Icons.CONFIRM).primary().blocked(RosterSummary.full("teams", used, limits.teams())).on((next, _) -> {
                String name = form().text("name").strip();
                if (!valid(next, book.authority(), name, null)) { return; }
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
        if (grants == 0) { save(view, book, change); return; }
        var action = text(until == 0 ? "ui.teams.kick" : "ui.teams.add");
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
