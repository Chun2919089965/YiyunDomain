package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.DomainActor;
import cn.chlchun.yiyundomain.api.DomainEdit;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.api.DomainGroups.Group;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.function.BiConsumer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

public final class GroupsPage extends RosterPage<Authority.Plot> {
    private final Authority.@Nullable Estate current;
    private final @Nullable GroupsPage destination;
    private final @Nullable BiConsumer<View, Authority.Estate> created;
    private final boolean forGrant;

    public GroupsPage() {
        this(null, null, null, false);
    }

    static GroupsPage create(Authority.@Nullable Plot initial, BiConsumer<View, Authority.Estate> created) {
        var page = new GroupsPage(null, null, created, false);
        if (initial != null) { page.selected.add(initial); }
        return page;
    }

    static GroupsPage forGrant(BiConsumer<View, Authority.Estate> created) {
        return new GroupsPage(null, null, created, true);
    }

    static GroupsPage create() {
        return create(null, (next, estate) -> next.replace(new GroupsPage(estate, null, null, false)));
    }

    static Page preview(View view, String variant) {
        if (variant.equals("overview")) { return new GroupsPage(); }
        if (variant.equals("create")) { return create(); }
        if (variant.equals("picker")) { return new GroupsPage(null, create(), null, false); }
        if (variant.equals("detail")) { return detail("groups", row(view, view.snapshot().ownedBy(view.player()).getFirst())); }
        return new GroupsPage(view.snapshot().roles(view.player()).authority().groups().getFirst(), null, null, false);
    }

    private GroupsPage(Authority.@Nullable Estate group, @Nullable GroupsPage destination,
                       @Nullable BiConsumer<View, Authority.Estate> created, boolean forGrant) {
        this.forGrant = forGrant;
        this.current = group;
        this.created = created;
        this.destination = destination;
        if (group != null) { selected.addAll(group.plots()); }
        if (destination != null) { selected.addAll(destination.selected); }
    }

    public static void open(YiyunDomainPlatform platform, Player player) {
        platform.ui().open(player, new GroupsPage());
    }

    @Override
    public String id() { return "groups"; }

    private static DomainActor actor(View view) { return DomainActor.player(view.player(), view.playerName()); }

    @Override
    public Screen render(View view) {
        Group group = current == null ? null : current.describe(view.player());
        var book = view.snapshot().roles(view.player());
        var limits = view.accessLimits();
        int used = book.authority().groups().size();
        var usage = RosterSummary.usage("groups", used, limits.groups());
        var full = RosterSummary.full("groups", used, limits.groups());
        var count = text("ui.groups.selected", arg("count", selected.size()), arg("max", limits.plots()));
        if (destination != null) {
            var screen = Screen.of(this, text("ui.groups.pick"), Icons.MAP).variant("picker").list(text("ui.groups.no_domains"));
            screen.info(count).info(text("ui.selection.draft"));
            choices(view, screen, limits.plots());
            screen.button("apply_selection", Icons.CONFIRM).primary().line(count).on((next, _) -> {
                if (!checkPlots(next, Set.of(), next.accessLimits().plots())) { return; }
                destination.selected.clear();
                destination.selected.addAll(selected);
                next.back();
            });
            return screen.build();
        }
        if (created != null) {
            var screen = Screen.of(this, text("ui.groups.create"), Icons.MAP).variant("create");
            screen.info(usage).info(text("ui.groups.optional"));
            if (forGrant) { screen.info(text("ui.grant.follow")); }
            screen.input("name", Icons.EDIT, "", 64).desc();
            if (!form().text("name").isBlank()) { screen.fact(text("ui.groups.preview_name", arg("name", form().text("name")))); }
            if (view.hasButton(id(), "pick") && view.hasButton(id(), "apply_selection")) {
                var pick = screen.button("pick", Icons.MAP).line(count).opens(() -> new GroupsPage(null, this, null, false));
                selected.stream().limit(5).map(plot -> view.snapshot().domain(plot.id())).filter(java.util.Objects::nonNull)
                        .map(Texts::domain).forEach(pick::line);
            } else {
                screen.list(text("ui.groups.no_domains"));
                choices(view, screen, limits.plots());
            }
            screen.info(count);
            var submit = screen.button("submit", Icons.CONFIRM).primary().line(count).blocked(full);
            if (!view.dialog()) { submit.blocked(problem(book.authority(), form().text("name"), null, limits.plots())); }
            submit.on((next, _) -> {
                String name = form().text("name").strip();
                var problem = problem(book.authority(), name, null, limits.plots());
                if (problem != null) { next.fail(problem); return; }
                if (!checkPlots(next, Set.of(), next.accessLimits().plots())) { return; }
                var estate = new Authority.Estate(UUID.randomUUID(), name, 1, selected);
                next.run(() -> next.services().roles().authority(next.actor(), book.version(), authority -> authority.update(estate, false)),
                        saved -> {
                            created.accept(next, saved.authority().group(estate.id()));
                            next.celebrate(text("ui.groups.created", arg("name", name)));
                        });
            });
            return screen.build();
        }
        var groups = book.authority().groups().stream().map(entry -> entry.describe(view.player()))
                .sorted(java.util.Comparator.comparing(Group::name)).toList();
        var screen = Screen.of(this, text(group == null ? "ui.groups.title" : "ui.groups.manage"), Icons.HOME)
                .list(text(group == null ? "ui.groups.empty" : "ui.groups.no_domains")).variant(group == null ? "overview" : "edit");
        if (group == null) {
            String query = searchList(view, screen);
            screen.info(usage).info(text("ui.groups.intro"));
            for (Group entry : groups) {
                if (!FlagChoices.matches(view, query, entry.name())) { continue; }
                screen.entry("group_" + entry.id(), Icons.HOME, Component.text(entry.name()))
                        .line(text("ui.groups.count", arg("count", entry.domains().size())))
                        .on((next, _) -> next.open(new GroupsPage(book.authority().group(entry.id()), null, null, false)));
            }
            screen.button("create", Icons.CREATE).primary().line(usage).blocked(full).opens(GroupsPage::create);
        } else {
            if (!groups.contains(group)) { return screen.info(text("ui.gone.text")).build(); }
            screen.input("name", Icons.EDIT, group.name(), 64).desc();
            var estate = book.authority().group(group.id());
            long live = book.authority().bindings().stream().filter(binding -> group.id().equals(binding.group())
                    && binding.until() > view.now().toEpochMilli()).count();
            var impact = text("ui.groups.live", arg("count", live));
            screen.info(Component.text(group.name())).info(impact);
            screen.button("grant", Icons.RULES).desc().blocked(selected.equals(estate.plots()) ? null : text("ui.groups.unsaved"))
                    .opens(() -> GrantPage.group(estate));
            screen.info(text("ui.groups.hint"));
            int capacity = Math.max(limits.plots(), group.domains().size());
            long added = selected.stream().filter(plot -> !estate.plots().contains(plot)).count();
            long removed = estate.plots().stream().filter(plot -> !selected.contains(plot)).count();
            var delta = text("ui.groups.delta", arg("added", added), arg("removed", removed));
            screen.info(text("ui.groups.selected", arg("count", selected.size()), arg("max", capacity))).info(delta);
            choices(view, screen, capacity);
            screen.button("save", Icons.CONFIRM).primary().line(delta).on((next, _) -> {
                String name = form().text("name").strip();
                var problem = problem(book.authority(), name, group.id(), capacity);
                if (problem != null) { next.fail(problem); return; }
                if (!checkPlots(next, estate.plots(), capacity)) { return; }
                var plots = Set.copyOf(selected);
                var summary = List.of(Component.text(name), impact, delta);
                next.open(new ConfirmPage(text("ui.groups.save"), summary, text("ui.groups.save"), confirm -> confirm.run(() ->
                        confirm.services().roles().authority(confirm.actor(), book.version(), authority -> authority.update(
                                new Authority.Estate(group.id(), name, group.version() + 1, plots), false)), _ -> confirm.backFrom(this))));
            });
            screen.button("delete", Icons.DELETE).danger().on((next, _) -> next.open(new ConfirmPage(text("ui.groups.delete"),
                    List.of(Component.text(group.name()), impact, text("ui.groups.keep")), text("ui.groups.delete"),
                    confirm -> confirm.run(() -> confirm.services().roles().authority(confirm.actor(), book.version(),
                            authority -> authority.update(estate, true)), _ -> confirm.backFrom(this)))));
            if (!group.domains().isEmpty() && selected.equals(estate.plots())) {
                screen.input("member", Icons.MEMBERS, "", 32);
                screen.button("invite", Icons.ADD).on((next, _) -> member(next, group, false));
                screen.button("remove", Icons.REMOVE).danger().on((next, _) -> member(next, group, true));
                screen.button("templates", Icons.TEMPLATE).on((next, _) -> next.open(new ApplyTemplate(group)));
            }
        }
        return screen.build();
    }

    private void choices(View view, Screen.Builder screen, int capacity) {
        String query = searchList(view, screen);
        var candidates = view.snapshot().ownedBy(view.player()).stream()
                .filter(domain -> FlagChoices.matches(view, query, domain.name(), domain.id(), view.server(domain.server()))).toList();
        choices(view, screen, capacity, candidates, Authority.Plot::of,
                (next, domain) -> editable(next, Authority.Plot.of(domain)), domain -> row(view, domain));
    }

    private static Row row(View view, Domain domain) {
        return new Row("domain_" + domain.id(), Icons.of(domain), Texts.domain(domain),
                List.of(Component.text(view.server(domain.server())), Cards.place(view, domain)));
    }

    private static boolean editable(View view, Authority.Plot plot) {
        var snapshot = view.snapshot();
        var domain = snapshot.domain(plot.id());
        return domain != null && domain.owner().equals(view.player()) && Authority.Plot.of(domain).equals(plot)
                && view.services().domains().rules().checkEditable(snapshot, plot.id()).isEmpty();
    }

    private boolean checkPlots(View view, Set<Authority.Plot> before, int capacity) {
        if (selected.size() > capacity) { view.fail(text("ui.groups.capacity", arg("max", capacity))); return false; }
        for (var plot : selected) {
            var domain = view.snapshot().domain(plot.id());
            if (domain == null || !domain.owner().equals(view.player()) || !Authority.Plot.of(domain).equals(plot)) {
                view.fail(text("ui.groups.error"));
                return false;
            }
        }
        if (selected.stream().anyMatch(plot -> !before.contains(plot) && !editable(view, plot))
                || before.stream().anyMatch(plot -> !selected.contains(plot) && !editable(view, plot))) {
            view.fail(text("ui.grant.locked"));
            return false;
        }
        return true;
    }

    private @Nullable Component problem(Authority authority, String name, @Nullable UUID except, int capacity) {
        if (name.isBlank()) { return text("ui.groups.blank"); }
        if (!Authority.Estate.validName(name)) { return text("ui.groups.name.desc"); }
        if (authority.groupNameTaken(name, except)) { return text("ui.groups.duplicate", arg("name", name)); }
        return selected.size() > capacity ? text("ui.groups.capacity", arg("max", capacity)) : null;
    }

    private void member(View view, Group group, boolean remove) {
        UUID player = view.find(form().text("member").strip());
        if (player == null) { view.fail(text("command.no_player", arg("name", form().text("member")))); return; }
        var title = text("ui.groups.target", arg("action", text(remove ? "ui.groups.remove" : "ui.groups.invite")), arg("player", view.name(player)));
        batch(view, group, player, remove, List.of(), title);
    }

    private static void batch(View view, Group group, @Nullable UUID player, boolean remove, List<DomainEdit.Rule> rules, Component title) {
        var edits = new LinkedHashMap<DomainId, DomainEdit.Patch>();
        for (DomainId id : group.domains()) {
            Domain domain = view.snapshot().domain(id);
            if (domain != null && domain.owner().equals(view.player()) && domain.state().isInWorld()
                    && !view.snapshot().isLeased(id)) {
                edits.put(id, new DomainEdit.Patch(domain.version(), null, remove ? null : player, rules, remove ? player : null));
            }
        }
        view.open(new ConfirmPage(text("ui.groups.batch"), List.of(Component.text(group.name()), title,
                text("ui.groups.preview", arg("count", edits.size()), arg("total", group.domains().size()))), text("ui.groups.batch"),
                next -> next.act((platform, online) -> platform.extensions().groups().apply(actor(next), group, edits)
                        .whenComplete((results, error) -> platform.schedulers().entity(online, () -> {
                            if (error != null) { next.fail(text("ui.groups.error")); return; }
                            long done = results.values().stream().filter(Result::isOk).count();
                            next.back();
                            next.notice(text("ui.groups.result", arg("count", done), arg("total", group.domains().size())));
                        })))));
    }

    private static final class ApplyTemplate extends Page {
        private final Group group;
        private ApplyTemplate(Group group) { this.group = group; }
        @Override public String id() { return "groups"; }
        @Override public Screen render(View view) {
            var screen = Screen.of(this, text("ui.groups.templates"), Icons.TEMPLATE).list(text("ui.templates.empty"));
            String query = searchList(view, screen);
            for (var template : view.mailbox().templates(view.player())) {
                if (!FlagChoices.matches(view, query, template.name())) { continue; }
                var rules = view.snapshot().flags().registered(template.rules()).values().entrySet().stream().map(entry ->
                        new DomainEdit.Rule(entry.getKey(), entry.getValue(), false)).toList();
                if (!rules.isEmpty()) {
                    screen.entry("template_" + template.id(), Icons.TEMPLATE, Component.text(template.name()))
                            .on((next, _) -> batch(next, group, null, false, rules, Component.text(template.name())));
                }
            }
            return screen.build();
        }
    }
}
