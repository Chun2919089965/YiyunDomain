package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class GroupMembershipPage extends Page {
    private final DomainId domain;
    private final Set<UUID> toggled = new HashSet<>();
    private Authority.@Nullable Plot original;
    private @Nullable Set<UUID> baseline;

    GroupMembershipPage(DomainId domain) { this.domain = domain; }

    @Override public String id() { return "groups"; }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui.domain.groups"), Icons.MAP).variant("membership").list(text("ui.groups.empty"));
        var snapshot = view.snapshot();
        var target = snapshot.domain(domain);
        if (target == null || !target.owner().equals(view.player())) { return screen.info(text("ui.need.owner")).build(); }
        var failures = view.services().domains().rules().checkEditable(snapshot, domain);
        if (!failures.isEmpty()) { return screen.info(view.failures(failures)).build(); }
        var book = snapshot.roles(view.player());
        var authority = book.authority();
        var plot = Authority.Plot.of(target);
        var before = authority.groupsOf(plot);
        if (original == null) { original = plot; baseline = before; }
        if (!plot.equals(original) || !before.equals(baseline)) { return screen.info(text("ui.groups.error")).build(); }
        var selected = new HashSet<>(before);
        var limits = view.accessLimits();
        long now = view.now().toEpochMilli();
        var changes = new ArrayList<Component>();
        int added = 0;
        int removed = 0;
        long affected = 0;
        screen.info(Texts.domain(target)).info(text("ui.groups.membership_hint"));
        String query = searchList(view, screen);
        for (var group : authority.groups().stream().sorted(Comparator.comparing(Authority.Estate::name)).toList()) {
            boolean changed = toggled.contains(group.id());
            boolean inside = before.contains(group.id()) != changed;
            long live = authority.bindings().stream().filter(binding -> group.id().equals(binding.group()) && binding.until() > now).count();
            boolean full = !before.contains(group.id()) && group.plots().size() >= limits.plots();
            if (changed) {
                if (inside) { selected.add(group.id()); added++; } else { selected.remove(group.id()); removed++; }
                affected += live;
                if (changes.size() < 5) {
                    changes.add(text(inside ? "ui.groups.joining" : "ui.groups.leaving", arg("name", group.name()), arg("count", live)));
                }
                if (full) { return screen.info(text("ui.groups.error")).build(); }
            }
            if (!FlagChoices.matches(view, query, group.name())) { continue; }
            screen.entry("group_" + group.id(), Icons.MAP, Component.text(group.name()))
                    .state(inside ? "selected" : "").line(text(inside ? "ui.groups.inside" : "ui.groups.outside"))
                    .line(text("ui.groups.live", arg("count", live)))
                    .blocked(full ? text("ui.groups.capacity", arg("max", limits.plots())) : null)
                    .on((next, _) -> {
                        if (!toggled.remove(group.id())) { toggled.add(group.id()); }
                        next.refresh();
                    });
        }
        if (added + removed != toggled.size()) { return screen.info(text("ui.groups.error")).build(); }
        var delta = text("ui.groups.membership_delta", arg("added", added), arg("removed", removed));
        var impact = text("ui.groups.live", arg("count", affected));
        screen.info(delta).info(impact);
        var review = new ArrayList<Component>();
        review.add(Texts.domain(target));
        review.add(delta);
        review.addAll(changes);
        if (toggled.size() > changes.size()) { review.add(text("ui.groups.more", arg("count", toggled.size() - changes.size()))); }
        review.add(impact);
        screen.button("create", Icons.CREATE).blocked(RosterSummary.full("groups", authority.groups().size(), limits.groups()))
                .opens(() -> GroupsPage.create(plot, (next, estate) -> {
                    if (estate.plots().contains(plot)) {
                        var updated = new HashSet<>(before);
                        updated.add(estate.id());
                        baseline = Set.copyOf(updated);
                    }
                    next.back();
                }));
        screen.button("apply", Icons.SAVE).primary().blocked(toggled.isEmpty() ? text("ui.groups.no_change") : null)
                .on((next, _) -> next.open(new ConfirmPage(text("ui.groups.apply"), review,
                        text("ui.groups.apply"), confirm -> confirm.run(() -> confirm.services().roles().authority(confirm.actor(),
                                book.version(), current -> current.withGroups(plot, selected)), _ -> {
                            confirm.backFrom(this);
                            confirm.notice(text("ui.saved"));
                        }))));
        return screen.build();
    }
}
