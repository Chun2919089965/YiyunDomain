package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.Authority.Binding;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class GrantPage extends Page {
    private enum Stage { WHO, AUTO, WHERE, WHAT, FLAG, WHEN }
    private record Scope(Authority.@Nullable Estate group, List<Domain> domains) {
        static Scope single(Domain target) { return new Scope(null, List.of(target)); }
        Component label() {
            if (group != null) { return text("ui.grant.live", arg("name", group.name()), arg("count", group.plots().size())); }
            return domains.size() == 1 ? Texts.domain(domains.getFirst()) : text("ui.grant.all", arg("count", domains.size()));
        }
        List<Binding> bindings(String source, @Nullable RoleId role, @Nullable FlagKey flag, long until) {
            if (group != null) { return List.of(new Binding(null, 0, group.id(), source, role, flag, until)); }
            return domains.stream().map(domain -> Binding.at(domain, source, role, flag, until)).toList();
        }
    }

    private @Nullable GrantPage firstStep;
    private final Stage stage;
    private final @Nullable String source;
    private final @Nullable Scope scope;
    private final @Nullable RoleId role;
    private final @Nullable FlagKey flag;
    private final @Nullable DomainId preferred;

    GrantPage() { this(null); }
    GrantPage(@Nullable DomainId preferred) { this(Stage.WHO, null, null, null, null, preferred); }
    static GrantPage preview(Pages.Subject sample, String variant, View view) {
        Stage stage = Stage.valueOf(variant.toUpperCase(java.util.Locale.ROOT));
        if (stage == Stage.WHO) { return new GrantPage(); }
        if (stage == Stage.AUTO) { return automatic(); }
        String player = "player:" + sample.player();
        if (stage == Stage.WHERE) { return source(player); }
        Scope scope = Scope.single(Objects.requireNonNull(view.snapshot().domain(sample.domain())));
        return new GrantPage(stage, player, scope, stage == Stage.WHEN ? sample.role() : null, null, null);
    }

    static GrantPage automatic() { return new GrantPage(Stage.AUTO, null, null, null, null, null); }
    static GrantPage source(String source) { return new GrantPage(Stage.WHERE, source, null, null, null, null); }
    static GrantPage group(Authority.Estate group) { return new GrantPage(Stage.WHO, null, new Scope(group, List.of()), null, null, null); }
    private GrantPage(Stage stage, @Nullable String source, @Nullable Scope scope, @Nullable RoleId role,
                      @Nullable FlagKey flag, @Nullable DomainId preferred) {
        this.stage = stage;
        this.source = source;
        this.scope = scope;
        this.role = role;
        this.flag = flag;
        this.preferred = preferred;
    }
    @Override public String id() { return "grant"; }

    @Override public Screen render(View view) {
        var book = view.snapshot().roles(view.player());
        var title = text("ui.grant." + stage.name().toLowerCase(java.util.Locale.ROOT));
        var screen = Screen.of(this, title, Icons.ADD).list(text("ui.grant.empty"))
                .variant(stage.name().toLowerCase(java.util.Locale.ROOT));
        if (scope != null) {
            if (scope.group != null && !book.authority().groups().contains(scope.group)) { return screen.info(text("ui.gone.text")).build(); }
            screen.info(scope.label());
        }
        if (source != null) {
            if (!GrantsPage.available(view, book.authority(), source)) { return screen.info(text("ui.gone.text")).build(); }
            screen.info(GrantsPage.audience(view, book.authority(), source));
        }
        String query = stage == Stage.WHEN ? "" : searchList(view, screen);
        screen.info(text("ui.grant.progress", arg("step", switch (stage) {
            case WHO, AUTO -> 1;
            case WHERE -> 2;
            case WHAT, FLAG -> 3;
            case WHEN -> 4;
        }), arg("stage", title)));
        switch (stage) {
            case WHO -> {
                if (view.accessLimits().teamGrants()) { screen.info(text("ui.grant.example")); }
                if (FlagChoices.matches(view, query, text("ui.grant.player"))) {
                    screen.entry("player", Icons.MEMBERS, text("ui.grant.player")).line(text("ui.grant.direct"))
                        .opens(() -> new PlayerPicker(title, _ -> true, (next, player) -> next.replace(who("player:" + player))));
                }
                if (!query.isEmpty()) {
                    var players = java.util.stream.Stream.concat(view.online().stream(), view.names(query, 45).stream()
                            .map(view::find).filter(Objects::nonNull)).distinct().filter(player -> !player.equals(view.player())
                            && FlagChoices.matches(view, query, view.name(player))).limit(45);
                    players.forEach(player -> screen.entry("player_" + player, cn.chlchun.yiyundomain.paper.ui.Icon.head(player), Component.text(view.name(player)))
                            .line(text("ui.grant.direct")).opens(() -> who("player:" + player)));
                }
                for (var team : book.authority().teams()) {
                    if (!view.accessLimits().teamGrants() || !FlagChoices.matches(view, query, team.name(), team.key())) { continue; }
                    screen.entry("team_" + team.id(), Icons.MEMBERS, GrantsPage.audience(view, book.authority(), team.key()))
                            .line(text("ui.grant.roster")).opens(() -> who(team.key()));
                }
                if (FlagChoices.matches(view, query, text("ui.grant.auto"))) {
                    screen.entry("auto", Icons.SERVER, text("ui.grant.auto"))
                            .blocked(!view.accessLimits().identities() || view.accessSettings().identities().isEmpty() ? text("ui.grant.no_auto") : null)
                            .opens(() -> advance(new GrantPage(Stage.AUTO, null, scope, null, null, preferred)));
                }
                if (view.accessLimits().teamGrants()) {
                    screen.button("teams", Icons.ADD).blocked(RosterSummary.full("teams", book.authority().teams().size(), view.accessLimits().teams()))
                            .opens(() -> new TeamsPage.Create((next, team) -> next.replace(who(team.key()))));
                }
            }
            case AUTO -> {
                int index = 0;
                var sources = view.accessSettings().sources();
                for (String identity : sources.keySet().stream().sorted(java.util.Comparator.<String>comparingInt(key -> sources.get(key).order())
                        .thenComparing(key -> key)).toList()) {
                    var item = sources.get(identity);
                    if (!FlagChoices.matches(view, query, identity, view.accessSettings().label(identity))) { continue; }
                    var row = screen.entry("identity_" + index++, item.icon().isEmpty() ? Icons.SERVER : cn.chlchun.yiyundomain.paper.ui.Icon.of(item.icon()),
                            GrantsPage.audience(view, book.authority(), identity));
                    item.description().forEach(line -> row.line(Component.text(line)));
                    row.line(text("ui.grant.dynamic")).opens(() -> who(identity));
                }
            }
            case WHERE -> where(view, book, screen, query);
            case WHAT -> {
                screen.info(text("ui.grant.safe"));
                for (var item : book.roles()) {
                    if (!FlagChoices.matches(view, query, item.id().value(), Roles.name(item))) { continue; }
                    var row = screen.entry("role_" + item.id().value(), Roles.icon(item), Roles.name(item))
                            .opens(() -> advance(new GrantPage(Stage.WHEN, source, scope, item.id(), null, null)));
                    Roles.describe(view, item, row);
                }
                if (query.isEmpty()) {
                    screen.entry("flag", Icons.RULES, text("ui.grant.flag")).opens(() -> advance(new GrantPage(Stage.FLAG, source, scope, null, null, null)));
                    screen.entry("create", Icons.ADD, text("ui.grant.create")).opens(CreateRolePage::new);
                } else {
                    flags(view, screen, query);
                }
            }
            case FLAG -> flags(view, screen, query);
            case WHEN -> {
                if (role != null && book.find(role) == null) { return screen.info(text("ui.gone.text")).build(); }
                screen.info(GrantsPage.permission(book, role, flag));
                var settings = view.accessSettings();
                if (settings.custom()) {
                    screen.duration(Icons.TIME, 1, Math.min(settings.grantMinutes(), view.accessLimits().minutes()));
                    screen.entry("custom", Icons.EDIT, text("ui.grant.custom")).on((next, _) -> confirm(next, book, Long.parseLong(form().text("minutes"))));
                }
                for (int minutes : settings.durations()) {
                    if (minutes > view.accessLimits().minutes() || minutes == 0 && !view.accessLimits().permanent()) { continue; }
                    var label = switch (minutes) {
                        case 0, 60, 1440, 10080 -> text("ui.grant.time." + minutes);
                        default -> Texts.duration(java.time.Duration.ofMinutes(minutes));
                    };
                    screen.entry("time_" + minutes, Icons.TIME, label).on((next, _) -> confirm(next, book, minutes));
                }
            }
        }
        return screen.build();
    }

    private GrantPage advance(GrantPage next) {
        next.firstStep = firstStep == null ? next : firstStep;
        return next;
    }

    private GrantPage who(String chosen) {
        return advance(new GrantPage(scope == null ? Stage.WHERE : Stage.WHAT, chosen, scope, null, null, preferred));
    }

    private GrantPage what(Scope chosen) { return advance(new GrantPage(Stage.WHAT, source, chosen, null, null, null)); }

    private void flags(View view, Screen.Builder screen, String query) {
        FlagChoices.show(view, screen, flag, query, _ -> true,
                category -> advance(new GrantPage(Stage.FLAG, source, scope, null, category, null)),
                (key, row) -> row.opens(() -> advance(new GrantPage(Stage.WHEN, source, scope, null, key, null))));
    }

    private void where(View view, RoleBook book, Screen.Builder screen, String query) {
        var snapshot = view.snapshot();
        var rules = view.services().domains().rules();
        var domains = snapshot.ownedBy(view.player()).stream().filter(domain -> rules.checkEditable(snapshot, domain.id()).isEmpty()).toList();
        var spot = view.here();
        var current = preferred == null ? snapshot.at(spot.world(), spot.x(), spot.y(), spot.z()) : snapshot.domain(preferred);
        if (current != null && domains.contains(current) && query.isEmpty()) {
            screen.entry("here", Icons.HERE, text("ui.grant.here", arg("domain", Texts.domain(current))))
                    .opens(() -> what(Scope.single(current)));
        }
        screen.button("groups", Icons.CREATE).blocked(RosterSummary.full("groups", book.authority().groups().size(), view.accessLimits().groups()))
                .opens(() -> GroupsPage.forGrant((next, group) -> next.replace(what(new Scope(group, List.of())))));
        for (var group : book.authority().groups()) {
            if (!FlagChoices.matches(view, query, group.name())) { continue; }
            var selected = new Scope(group, List.of());
            screen.entry("group_" + group.id(), Icons.HOME, selected.label()).line(text("ui.grant.follow"))
                    .blocked(group.plots().stream().anyMatch(plot -> !rules.checkEditable(snapshot, plot.id()).isEmpty()) ? text("ui.grant.locked") : null)
                    .opens(() -> what(selected));
        }
        if (!domains.isEmpty() && query.isEmpty()) {
            screen.entry("all", Icons.MAP, text("ui.grant.all", arg("count", domains.size()))).line(text("ui.grant.snapshot"))
                    .opens(() -> what(new Scope(null, domains)));
        }
        for (Domain target : domains) {
            if (!FlagChoices.matches(view, query, target.name(), view.server(target.server()), target.id())) { continue; }
            screen.entry("domain_" + target.id(), Icons.of(target), Texts.domain(target)).line(Cards.place(view, target))
                    .opens(() -> what(Scope.single(target)));
        }
    }

    private void confirm(View view, RoleBook book, long minutes) {
        if (minutes < 0 || minutes > view.accessLimits().minutes() || minutes == 0 && !view.accessLimits().permanent()) { view.fail(text("ui.grant.minutes.desc")); return; }
        var selected = Objects.requireNonNull(scope);
        long until = minutes == 0 ? Long.MAX_VALUE : view.now().toEpochMilli() + minutes * 60000;
        var changes = selected.bindings(Objects.requireNonNull(source), role, flag, until);
        var summary = new ArrayList<Component>();
        summary.add(GrantsPage.audience(view, book.authority(), source));
        summary.add(selected.label());
        summary.add(text(selected.group == null ? "ui.grant.snapshot" : "ui.grant.follow"));
        summary.add(GrantsPage.permission(book, role, flag));
        var risks = role == null ? Roles.sensitive(Objects.requireNonNull(flag)) : Roles.sensitive(book, book.find(role), false);
        risks.stream().filter(key -> view.hasText(id(), key)).forEach(key -> summary.add(text(key)));
        summary.add(GrantsPage.expiry(until));
        summary.add(text("ui.grant.safe"));
        var replaced = changes.stream().map(Binding::key).collect(java.util.stream.Collectors.toSet());
        var previous = book.authority().bindings().stream().filter(binding -> replaced.contains(binding.key())).toList();
        if (!previous.isEmpty()) {
            summary.add(text("ui.grant.replace", arg("count", previous.size())));
            previous.stream().limit(4).forEach(binding -> summary.add(GrantsPage.permission(book, binding.role(), binding.flag())));
        }
        view.open(new ConfirmPage(text("ui.grant.confirm"), summary, text("ui.access.grant"), next -> next.run(() ->
                next.services().roles().authority(next.actor(), book.version(), current -> current.grant(changes)),
                _ -> {
                    if (firstStep != null) { next.backFrom(firstStep); }
                    next.replace(new GrantsPage());
                    next.notice(text("ui.saved"));
                })));
    }
}
