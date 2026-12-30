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
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class GrantsPage extends Page {
    private enum Mode { GRANTS, INSPECT, MEMBERS, PREVIEW }
    private final Mode mode;
    private final @Nullable DomainId filter;
    private final Authority.@Nullable Binding selected;

    GrantsPage() { this(null); }
    GrantsPage(@Nullable DomainId filter) { this(Mode.GRANTS, filter, null); }
    static GrantsPage preview(String variant, View view) {
        Mode mode = Mode.valueOf(variant.toUpperCase(java.util.Locale.ROOT));
        var binding = mode == Mode.PREVIEW ? view.snapshot().roles(view.player()).authority().bindings().getFirst() : null;
        return new GrantsPage(mode, null, binding);
    }

    static GrantsPage members() { return new GrantsPage(Mode.MEMBERS, null, null); }
    static GrantsPage inspect() { return new GrantsPage(Mode.INSPECT, null, null); }
    private GrantsPage(Mode mode, @Nullable DomainId filter, Authority.@Nullable Binding selected) {
        this.mode = mode;
        this.filter = filter;
        this.selected = selected;
    }
    @Override public String id() { return "grants"; }

    static boolean available(View view, Authority authority, String source) {
        return source.startsWith("player:") || authority.team(source) != null || view.accessSettings().identities().contains(source);
    }

    static Component audience(View view, Authority authority, String source) {
        if (source.startsWith("player:")) { return text("ui.grants.player", arg("name", view.name(UUID.fromString(source.substring(7))))); }
        var team = authority.team(source);
        if (team != null) {
            long now = view.now().toEpochMilli();
            return text("ui.grants.team", arg("name", team.name()), arg("count", team.members().values().stream().filter(end -> end > now).count()));
        }
        return view.accessSettings().identities().contains(source) ? text("ui.grants.auto", arg("name", view.accessSettings().label(source)))
                : text("ui.grants.unavailable");
    }

    static Component permission(RoleBook book, @Nullable RoleId role, @Nullable FlagKey flag) {
        return role == null ? text("ui.grants.flag", arg("flag", Texts.flag(Objects.requireNonNull(flag))))
                : text("ui.grants.role", arg("role", Roles.name(book.find(role))));
    }

    static Component expiry(long until) {
        return until == Long.MAX_VALUE ? text("ui.teams.permanent") : text("ui.grants.until", arg("time", Instant.ofEpochMilli(until).toString()));
    }

    private static Component scope(View view, Authority authority, Binding binding) {
        if (binding.group() != null) {
            var group = authority.group(binding.group());
            return text("ui.grant.live", arg("name", group.name()), arg("count", group.plots().size()));
        }
        var domain = view.snapshot().domain(Objects.requireNonNull(binding.domain()));
        return domain == null ? text("ui.gone.text") : Texts.domain(domain);
    }

    static Page picker(DomainId domain, Authority.@Nullable Binding binding, @Nullable Page review) {
        if (binding != null && binding.priority() == 0) {
            return new SimulationPage(domain, UUID.fromString(binding.source().substring(7)), binding, review);
        }
        return new PlayerPicker(text("ui.simulation.player"), _ -> true,
                (next, player) -> next.replace(new SimulationPage(domain, player, binding, review))).withSelf();
    }

    @Override public Screen render(View view) {
        var snapshot = view.snapshot();
        var book = snapshot.roles(view.player());
        var authority = book.authority();
        var title = text("ui.grants." + mode.name().toLowerCase(java.util.Locale.ROOT));
        var screen = Screen.of(this, title, Icons.RULES).list(text("ui.grants.empty")).variant(mode.name().toLowerCase(java.util.Locale.ROOT));
        var target = filter == null ? null : snapshot.domain(filter);
        if (filter != null && (target == null || !target.owner().equals(view.player()))) { return screen.info(text("ui.need.owner")).build(); }
        if (mode == Mode.GRANTS) {
            screen.info(text("ui.grants.hint"));
            if (target != null) { screen.info(Texts.domain(target)); }
            screen.button("add", Icons.ADD).opens(() -> new GrantPage(filter));
            screen.button("members", Icons.MEMBERS).opens(() -> filter == null ? members() : new MembersPage(filter));
            int index = 0;
            for (Binding binding : authority.bindings()) {
                if (target != null && !binding.applies(target, authority)) { continue; }
                screen.entry("grant_" + index++, Icons.RULES, audience(view, authority, binding.source()))
                        .line(scope(view, authority, binding)).line(permission(book, binding.role(), binding.flag()))
                        .line(binding.until() > view.now().toEpochMilli() ? expiry(binding.until()) : text("ui.grants.expired"))
                        .hint(text("ui.grants.review")).opens(() -> new GrantsPage(Mode.PREVIEW, null, binding));
            }
            return screen.build();
        }
        if (selected != null) {
            if (!authority.bindings().contains(selected)) { return screen.info(text("ui.gone.text")).build(); }
            screen.info(audience(view, authority, selected.source())).info(scope(view, authority, selected))
                    .info(permission(book, selected.role(), selected.flag())).info(text("ui.grants.choose"));
            screen.button("revoke", Icons.REMOVE).danger().on((next, _) -> revoke(next, book, selected, this));
        }
        for (Domain domain : snapshot.ownedBy(view.player())) {
            if (selected != null && !selected.applies(domain, authority) || mode != Mode.MEMBERS && snapshot.isLeased(domain.id())) { continue; }
            screen.entry("domain_" + domain.id(), Icons.of(domain), Texts.domain(domain)).line(Cards.place(view, domain))
                    .opens(() -> mode == Mode.MEMBERS ? new MembersPage(domain.id()) : picker(domain.id(), selected, this));
        }
        return screen.build();
    }

    static void revoke(View view, RoleBook book, Binding binding, Page through) {
        var lines = List.of(audience(view, book.authority(), binding.source()), scope(view, book.authority(), binding),
                permission(book, binding.role(), binding.flag()), expiry(binding.until()), text("ui.grants.keep"));
        view.open(new ConfirmPage(text("ui.grants.revoke"), lines, text("ui.grants.revoke"), next -> next.run(() ->
                next.services().roles().authority(next.actor(), book.version(), current -> current.revoke(binding)),
                _ -> next.backFrom(through))));
    }
}
