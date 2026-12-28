/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;

/// 群组里的服务器：是否在线、有多少领地、最后一次心跳。
final class ServersPage extends Page {

    @Override
    public String id() {
        return "servers";
    }

    @Override
    public Screen render(View view) {
        Screen.Builder screen = Screen.of(this, text("ui.servers.title"), Icons.SERVER).list(text("ui.servers.empty"));
        Map<ServerId, Long> counts = view.snapshot().records().stream()
                .collect(Collectors.groupingBy(record -> record.domain().server(), Collectors.counting()));
        List<Peer> servers = view.servers();
        screen.info("ui.servers.online", text("format.ratio", arg("value", servers.stream().filter(Peer::online).count()), arg("max", servers.size())));
        for (Peer server : servers) {
            Screen.Builder.Item item = screen.entry("server_" + server.id().value(), server.online() ? Icons.SERVER : Icons.FROZEN,
                            Component.text(server.displayName()))
                    .argument("server", server.displayName()).argument("server_id", server.id().value())
                    .argument("online", server.online()).argument("domain_count", counts.getOrDefault(server.id(), 0L))
                    .line("ui.card.state", text(!server.online() ? "ui.servers.offline" : server.self() ? "ui.servers.self"
                            : server.connected() ? "ui.servers.up" : "ui.servers.degraded"))
                    .line("ui.servers.domains", Component.text(counts.getOrDefault(server.id(), 0L)));
            if (server.online() && server.players() >= 0) {
                item.line("ui.servers.players", Component.text(server.players()));
            }
            if (!server.self()) {
                item.line("ui.servers.heartbeat", server.lastSeen() == null ? text("ui.servers.stopped")
                        : Texts.relative(server.lastSeen(), view.now()));
            }
            item.state(server.online() ? "" : "warning").opens(() -> new DomainsPage(DomainsPage.Filter.ALL).on(server.id()));
        }
        screen.button("all", Icons.HOME).line("ui.domains.found", Component.text(view.snapshot().size()))
                .opens(() -> new DomainsPage(DomainsPage.Filter.ALL));
        return screen.build();
    }
}
