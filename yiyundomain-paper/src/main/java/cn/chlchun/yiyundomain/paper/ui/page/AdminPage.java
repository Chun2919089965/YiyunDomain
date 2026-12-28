/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.Map;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;

/// 管理员入口。
public final class AdminPage extends Page {

    @Override
    public String id() {
        return "admin";
    }

    @Override
    public Screen render(View view) {
        DomainSnapshot snapshot = view.snapshot();
        Map<DomainState, Long> states = snapshot.records().stream()
                .collect(Collectors.groupingBy(record -> record.domain().state(), Collectors.counting()));
        Screen.Builder screen = Screen.of(this, text("ui.admin.title"), Icons.ADMIN);
        if (!view.isAdmin()) {
            return screen.info(text("ui.need.permission")).build();
        }
        screen.info("ui.admin.total", Component.text(snapshot.size()));
        screen.button("all", Icons.HOME).desc().line("ui.domains.found", Component.text(snapshot.size()))
                .opens(() -> new DomainsPage(DomainsPage.Filter.ALL));
        screen.button("frozen", Icons.FROZEN).line("ui.domains.found", Component.text(states.getOrDefault(DomainState.FROZEN, 0L)))
                .opens(() -> new DomainsPage(DomainsPage.Filter.FROZEN));
        screen.button("archived", Icons.ARCHIVED).line("ui.domains.found", Component.text(states.getOrDefault(DomainState.ARCHIVED, 0L)))
                .opens(() -> new DomainsPage(DomainsPage.Filter.ARCHIVED));
        if (!view.servers().isEmpty()) {
            screen.button("servers", Icons.SERVER).desc().amount(view.servers().size()).opens(ServersPage::new);
        }
        screen.button("bypass", Icons.WAND).desc().state(view.isBypassing()).hint(text("ui.hint.toggle"))
                .blocked(view.has(Permissions.ADMIN_BYPASS) ? null : text("ui.need.permission")).on((v, _) ->
                        v.act((platform, player) -> {
                            PlayerSession session = platform.sessions().of(player);
                            session.bypass(!session.bypass());
                            platform.journal().record(player.getUniqueId().toString(), "bypass.gui", Boolean.toString(session.bypass()));
                            platform.plugin().getSLF4JLogger().info("audit actor={} action=bypass enabled={}", player.getUniqueId(), session.bypass());
                            platform.flight().refresh(player.getUniqueId());
                            v.refresh();
                        }));
        screen.button("reload", Icons.REDO).desc().blocked(view.has(Permissions.ADMIN) ? null : text("ui.need.permission")).on((v, _) -> v.act((platform, player) -> platform.reload(player, v::notice, v::fail)));
        return screen.build();
    }
}
