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
import java.util.HashSet;
import java.util.function.BiConsumer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

public final class GroupsPage extends Page {
    private final @Nullable Group current;
    private final Set<DomainId> selected = new HashSet<>();
    private final @Nullable BiConsumer<View, Authority.Estate> created;
    private final Authority.@Nullable Plot initial;
    private final boolean forGrant;

    public GroupsPage() {
        this(null, null, null, false);
    }

    static GroupsPage create(Authority.@Nullable Plot initial, BiConsumer<View, Authority.Estate> created) {
        return new GroupsPage(null, initial, created, false);
    }

    static GroupsPage forGrant(BiConsumer<View, Authority.Estate> created) {
        return new GroupsPage(null, null, created, true);
    }

    private static GroupsPage create() {
        return create(null, (next, estate) -> next.replace(new GroupsPage(estate.describe(next.player()))));
    }

    static GroupsPage preview(View view, String variant) {
        if (variant.equals("overview")) { return new GroupsPage(); }
        if (variant.equals("create")) { return create(); }
        return new GroupsPage(view.snapshot().roles(view.player()).authority().groups().getFirst().describe(view.player()));
    }

    private GroupsPage(Group group) {
        this(group, null, null, false);
    }

    private GroupsPage(@Nullable Group group, Authority.@Nullable Plot initial,
                       @Nullable BiConsumer<View, Authority.Estate> created, boolean forGrant) {
        this.forGrant = forGrant;
        this.current = group;
        this.created = created;
        this.initial = initial;
        if (group != null) { selected.addAll(group.domains()); }
        if (initial != null) { selected.add(initial.id()); }
    }

    public static void open(YiyunDomainPlatform platform, Player player) {
        platform.ui().open(player, new GroupsPage());
    }

    @Override
    public String id() { return "groups"; }

    private static DomainActor actor(View view) { return DomainActor.player(view.player(), view.playerName()); }

    @Override
    public Screen render(View view) {
        Group group = current;
        var book = view.snapshot().roles(view.player());
        var limits = view.accessLimits();
        int used = book.authority().groups().size();
        var usage = RosterSummary.usage("groups", used, limits.groups());
        var full = RosterSummary.full("groups", used, limits.groups());
        if (created != null) {
            var screen = Screen.of(this, text("ui.groups.create"), Icons.MAP).variant("create").list(text("ui.groups.no_domains"));
            screen.info(usage).info(text("ui.groups.optional"));
            if (forGrant) { screen.info(text("ui.grant.follow")); }
            screen.input("name", Icons.EDIT, "", 64).desc();
            choices(view, screen, limits.plots());
            screen.button("submit", Icons.CONFIRM).primary().blocked(full).on((next, _) -> {
                String name = form().text("name").strip();
                if (!valid(next, book.authority(), name, null, limits.plots())) { return; }
                var plots = plots(view);
                if (plots.size() != selected.size() || initial != null && selected.contains(initial.id()) && !plots.contains(initial)) {
                    next.fail(text("ui.groups.error"));
                    return;
                }
                if (forGrant && plots.stream().anyMatch(plot -> !next.services().domains().rules().checkEditable(next.snapshot(), plot.id()).isEmpty())) {
                    next.fail(text("ui.grant.locked"));
                    return;
                }
                var estate = new Authority.Estate(UUID.randomUUID(), name, 1, plots);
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
        var screen = Screen.of(this, text("ui.groups.title"), Icons.HOME).list(text(group == null ? "ui.groups.empty" : "ui.groups.no_domains")).variant(group == null ? "overview" : "edit");
        if (group == null) {
            screen.info(usage).info(text("ui.groups.intro"));
            for (Group entry : groups) {
                screen.entry("group_" + entry.id(), Icons.HOME, Component.text(entry.name()))
                        .line(text("ui.groups.count", arg("count", entry.domains().size())))
                        .on((next, _) -> next.open(new GroupsPage(entry)));
            }
            screen.button("create", Icons.CREATE).primary().line(usage).blocked(full).opens(GroupsPage::create);
        } else {
            if (!groups.contains(group)) { return screen.info(text("ui.gone.text")).build(); }
            screen.input("name", Icons.EDIT, group.name(), 64).desc();
            var estate = book.authority().group(group.id());
            long live = book.authority().bindings().stream().filter(binding -> group.id().equals(binding.group())
                    && binding.until() > view.now().toEpochMilli()).count();
            var impact = text("ui.groups.live", arg("count", live));
            screen.info(impact);
            screen.button("grant", Icons.RULES).desc().blocked(selected.equals(group.domains()) ? null : text("ui.groups.unsaved"))
                    .opens(() -> GrantPage.group(estate));
            screen.info(text("ui.groups.hint"));
            int capacity = Math.max(limits.plots(), group.domains().size());
            choices(view, screen, capacity);
            screen.button("save", Icons.CONFIRM).primary().on((next, _) -> {
                String name = form().text("name").strip();
                if (!valid(next, book.authority(), name, group.id(), capacity)) { return; }
                var plots = plots(view);
                if (plots.size() != selected.size()) { next.fail(text("ui.groups.error")); return; }
                long added = selected.stream().filter(id -> !group.domains().contains(id)).count();
                long removed = group.domains().stream().filter(id -> !selected.contains(id)).count();
                var summary = List.of(Component.text(name), impact, text("ui.groups.delta", arg("added", added), arg("removed", removed)));
                next.open(new ConfirmPage(text("ui.groups.save"), summary, text("ui.groups.save"), confirm -> confirm.run(() ->
                        confirm.services().roles().authority(confirm.actor(), book.version(), authority -> authority.update(
                                new Authority.Estate(group.id(), name, group.version() + 1, plots), false)), _ -> confirm.backFrom(this))));
            });
            screen.button("delete", Icons.DELETE).danger().on((next, _) -> next.open(new ConfirmPage(text("ui.groups.delete"),
                    List.of(Component.text(group.name()), impact, text("ui.groups.keep")), text("ui.groups.delete"),
                    confirm -> confirm.run(() -> confirm.services().roles().authority(confirm.actor(), book.version(),
                            authority -> authority.update(estate, true)), _ -> confirm.backFrom(this)))));
            if (!group.domains().isEmpty() && selected.equals(group.domains())) {
                screen.input("member", Icons.MEMBERS, "", 32);
                screen.button("invite", Icons.ADD).on((next, _) -> member(next, group, false));
                screen.button("remove", Icons.REMOVE).danger().on((next, _) -> member(next, group, true));
                screen.button("templates", Icons.TEMPLATE).on((next, _) -> next.open(new ApplyTemplate(group)));
            }
        }
        return screen.build();
    }

    private void choices(View view, Screen.Builder screen, int capacity) {
        screen.info(text("ui.groups.selected", arg("count", selected.size()), arg("max", capacity)));
        var snapshot = view.snapshot();
        screen.rows(snapshot.ownedBy(view.player()), (rows, domain) -> {
            boolean inside = selected.contains(domain.id());
            rows.entry("domain_" + domain.id(), Icons.of(domain), Texts.domain(domain))
                    .line(Component.text(view.server(domain.server()))).state(inside ? "selected" : "")
                    .line(text(inside ? "ui.groups.inside" : "ui.groups.outside"))
                    .blocked(forGrant && !inside && !view.services().domains().rules().checkEditable(snapshot, domain.id()).isEmpty()
                            ? text("ui.grant.locked") : null)
                    .blocked(!inside && selected.size() >= capacity ? text("ui.groups.capacity", arg("max", capacity)) : null)
                    .on((next, _) -> {
                        if (!selected.remove(domain.id())) { selected.add(domain.id()); }
                        next.refresh();
                    });
        });
    }

    private Set<Authority.Plot> plots(View view) {
        return view.snapshot().ownedBy(view.player()).stream().filter(domain -> selected.contains(domain.id()))
                .map(Authority.Plot::of).collect(java.util.stream.Collectors.toSet());
    }

    private boolean valid(View view, Authority authority, String name, @Nullable UUID except, int capacity) {
        if (name.isBlank()) { view.fail(text("ui.groups.blank")); }
        else if (!Authority.Estate.validName(name)) { view.fail(text("ui.groups.name.desc")); }
        else if (authority.groupNameTaken(name, except)) { view.fail(text("ui.groups.duplicate", arg("name", name))); }
        else if (selected.size() > capacity) { view.fail(text("ui.groups.capacity", arg("max", capacity))); }
        else { return true; }
        return false;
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
            for (var template : view.mailbox().templates(view.player())) {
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
