/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/// 选择一名玩家：在线的直接点，不在线的输入名字。
public final class PlayerPicker extends Page.Prompt {

    private static final int MAX_MATCHES = 45;

    private final Component title;
    private final Predicate<UUID> allowed;
    private final BiConsumer<View, UUID> chosen;
    private boolean self;

    public PlayerPicker(Component title, Predicate<UUID> allowed, BiConsumer<View, UUID> chosen) {
        this.title = title;
        this.allowed = allowed;
        this.chosen = chosen;
    }

    /// 也可以选自己，例如管理员把领地转给自己。
    public PlayerPicker withSelf() {
        self = true;
        return this;
    }

    private boolean isAllowed(View view, UUID player) {
        return allowed.test(player) && (self || !player.equals(view.player()));
    }

    @Override
    public String id() {
        return "players";
    }

    @Override
    public Screen render(View view) {
        String query = form().text("query");
        Screen.Builder screen = Screen.of(this, supplied(title), Icons.MEMBERS).list(text(query.isEmpty() ? "ui.players.none" : "ui.players.empty"));
        List<UUID> players = query.isEmpty() ? Stream.concat(Stream.of(view.player()), view.online().stream()).toList()
                : view.names(query, MAX_MATCHES).stream().map(view::find).filter(Objects::nonNull).toList();
        List<UUID> shown = players.stream().filter(player -> isAllowed(view, player)).limit(MAX_MATCHES).toList();
        for (UUID player : shown) {
            screen.entry("player_" + player, Icon.head(player), Component.text(view.name(player)))
                    .argument("target", view.name(player))
                    .hint(text("ui.hint.choose")).on((v, _) -> chosen.accept(v, player));
        }
        screen.info(text(query.isEmpty() ? "ui.players.online" : "ui.players.matching", arg("query", query)));
        screen.search(view, Icons.SEARCH, 16);
        screen.button("search", Icons.SEARCH).on((v, _) -> changed(v, "query"));
        return screen.build();
    }

    @Override
    protected void changed(View view, String field) {
        firstPage();
        UUID exact = view.find(form().text("query"));
        // 输入了完整的名字就不用再点一次。
        if (exact != null && isAllowed(view, exact)) {
            chosen.accept(view, exact);
        } else {
            view.refresh();
        }
    }
}
