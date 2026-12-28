package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.DomainActor;
import cn.chlchun.yiyundomain.api.DomainEdit;
import cn.chlchun.yiyundomain.api.DomainGroups;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

public final class GroupsPage extends Page {
    private final List<Group> groups;
    private final @Nullable Group current;
    private final Set<DomainId> selected = new HashSet<>();

    public GroupsPage(List<Group> groups) {
        this.groups = List.copyOf(groups);
        this.current = null;
    }

    private GroupsPage(Group group) {
        this.groups = List.of();
        this.current = group;
        selected.addAll(group.domains());
    }

    public static void open(YiyunDomainPlatform platform, Player player) {
        platform.extensions().groups().ownedBy(player.getUniqueId()).whenComplete((groups, error) ->
                platform.schedulers().entity(player, () -> {
                    if (error != null) { platform.messages().fail(player, text("ui.groups.error")); }
                    else { platform.ui().open(player, new GroupsPage(groups)); }
                }));
    }

    @Override
    public String id() { return "groups"; }

    private static DomainActor actor(View view) { return DomainActor.player(view.player(), view.playerName()); }

    @Override
    public Screen render(View view) {
        Group group = current;
        var screen = Screen.of(this, text("ui.groups.title"), Icons.HOME).list(text("ui.groups.empty"));
        screen.input("name", Icons.EDIT, group == null ? "" : group.name(), 64);
        if (group == null) {
            for (Group entry : groups) {
                screen.entry("group_" + entry.id(), Icons.HOME, Component.text(entry.name()))
                        .line(text("ui.groups.count", arg("count", entry.domains().size())))
                        .on((next, _) -> next.open(new GroupsPage(entry)));
            }
            screen.button("create", Icons.CREATE).on((next, _) -> save(next, api -> api.create(actor(next), form().text("name"), Set.of())));
        } else {
            var owned = view.snapshot().ownedBy(view.player());
            screen.info(text("ui.groups.count", arg("count", selected.size())));
            screen.info(text("ui.groups.hint"));
            screen.rows(owned, (rows, domain) -> rows.entry("domain_" + domain.id(), Icons.of(domain), Texts.domain(domain))
                    .line(Component.text(view.server(domain.server()))).state(selected.contains(domain.id()) ? "selected" : "")
                    .line(text(selected.contains(domain.id()) ? "ui.groups.inside" : "ui.groups.outside"))
                    .on((next, _) -> {
                        if (!selected.remove(domain.id())) { selected.add(domain.id()); }
                        next.refresh();
                    }));
            screen.button("save", Icons.CONFIRM).primary().on((next, _) -> save(next, api ->
                    api.update(actor(next), group, form().text("name"), selected)));
            screen.button("delete", Icons.DELETE).danger().on((next, _) -> next.open(new ConfirmPage(text("ui.groups.delete"),
                    List.of(Component.text(group.name()), text("ui.groups.keep")), text("ui.groups.delete"),
                    confirmed -> save(confirmed, api -> api.delete(actor(confirmed), group)))));
            if (!group.domains().isEmpty()) {
                screen.input("member", Icons.MEMBERS, "", 32);
                screen.button("invite", Icons.ADD).on((next, _) -> member(next, group, false));
                screen.button("remove", Icons.REMOVE).danger().on((next, _) -> member(next, group, true));
                screen.button("templates", Icons.TEMPLATE).on((next, _) -> next.open(new ApplyTemplate(group)));
            }
        }
        return screen.build();
    }

    private static void save(View view, Function<DomainGroups, CompletionStage<?>> operation) {
        view.act((platform, player) -> {
            try {
                operation.apply(platform.extensions().groups()).whenComplete((result, error) ->
                        platform.schedulers().entity(player, () -> {
                            if (error != null || Boolean.FALSE.equals(result)) { view.fail(text("ui.groups.error")); }
                            else { open(platform, player); }
                        }));
            } catch (IllegalArgumentException error) { view.fail(text("ui.groups.error")); }
        });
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
