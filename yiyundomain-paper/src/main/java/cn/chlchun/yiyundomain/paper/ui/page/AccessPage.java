package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import org.jspecify.annotations.Nullable;

final class AccessPage extends Page {
    private final @Nullable DomainId domain;
    AccessPage() { this(null); }
    AccessPage(@Nullable DomainId domain) { this.domain = domain; }
    @Override public String id() { return "access"; }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui.access.title"), Icons.ROLES);
        if (domain != null) {
            screen.variant("domain");
            var target = view.snapshot().domain(domain);
            if (target == null || !target.owner().equals(view.player())) { return screen.info(text("ui.need.owner")).build(); }
            screen.info(Texts.domain(target));
        }
        screen.info(text("ui.access.hint"));
        screen.button("grant", Icons.ADD).primary().desc().opens(() -> new GrantPage(domain));
        screen.button("grants", Icons.RULES).desc().opens(() -> new GrantsPage(domain));
        screen.button("members", Icons.MEMBERS).desc().opens(() -> domain == null ? GrantsPage.members() : new MembersPage(domain));
        RosterSummary.shortcuts(view, screen);
        screen.button("roles", Icons.ROLES).desc().opens(RolesPage::new);
        screen.button("auto", Icons.SERVER).desc().blocked(view.accessSettings().identities().isEmpty() ? text("ui.grant.no_auto") : null)
                .opens(GrantPage::automatic);
        screen.button("templates", Icons.TEMPLATE).desc().opens(TemplatesPage::new);
        screen.button("inspect", Icons.SEARCH).desc().opens(() -> domain == null ? GrantsPage.inspect() : GrantsPage.picker(domain, null, null));
        return screen.build();
    }
}
