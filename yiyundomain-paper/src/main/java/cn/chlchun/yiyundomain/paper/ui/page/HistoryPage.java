/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Revision;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import cn.chlchun.yiyundomain.storage.HistoryStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.jspecify.annotations.Nullable;

/// 一块领地最近的修改记录，管理员可以点一条退回到它之前。内容在打开之前就已经从数据库读出。
public final class HistoryPage extends DomainPage {

    /// 最多显示多少条。
    public static final int LIMIT = 200;

    private final List<HistoryStore.Line> lines;

    public HistoryPage(DomainId domain, List<HistoryStore.Line> lines) {
        super(domain);
        this.lines = List.copyOf(lines);
    }

    /// 在后台读取，然后打开页面。
    ///
    /// @param replace 取代当前页，用于重新读取
    static void open(View view, DomainId domain, boolean replace) {
        var target = view.snapshot().domain(domain);
        if (target == null || !view.administers(target) && !view.can(target, cn.chlchun.yiyundomain.api.Management.HISTORY)) {
            view.fail(text("ui.need.manager")); return;
        }
        view.act((platform, player) -> platform.schedulers().io("读取历史记录", () -> {
            List<HistoryStore.Line> lines = platform.history().lines(domain, LIMIT);
            platform.schedulers().entity(player, () -> {
                HistoryPage page = new HistoryPage(domain, lines);
                if (replace) {
                    view.replace(page);
                } else {
                    view.open(page);
                }
            });
        }));
    }

    @Override
    public String id() {
        return "history";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        if (!view.administers(record.domain()) && !view.can(record.domain(), cn.chlchun.yiyundomain.api.Management.HISTORY)) {
            screen.info(text("ui.need.manager")); return;
        }
        screen.list(text("ui.history.empty"));
        boolean admin = view.administers(record.domain()) && record.domain().state().isInWorld();
        int index = 0;
        for (HistoryStore.Line line : lines) {
            Screen.Builder.Item item = screen.entry("line_" + index++, Icons.TIME, Texts.action(line.action()))
                    .argument("actor", line.actor().equals("system") ? text("ui.history.system") : Component.text(line.actor()))
                    .argument("action", Texts.action(line.action())).argument("time", Texts.relative(line.at(), view.now()))
                    .argument("can_rewind", admin && line.reversible())
                    .line("ui.history.actor", text(line.actor().equals("system") ? "ui.history.system" : "ui.history.name",
                            arg("name", line.actor())))
                    .line("ui.history.time", Texts.relative(line.at(), view.now()));
            if (!line.topics().isEmpty()) {
                item.line("ui.history.changed", Component.join(JoinConfiguration.separator(text("ui.separator")),
                        line.topics().stream().sorted().map(topic -> text("topic." + topic.name().toLowerCase(Locale.ROOT))).toList()));
            }
            if (line.mode() != Actor.Mode.LOCAL) {
                item.line("ui.history.origin", text("mode." + line.mode().name().toLowerCase(Locale.ROOT),
                        arg("server", view.server(line.origin()))));
            }
            if (admin && line.reversible()) {
                item.hint(text("ui.history.rewind_hint")).on((v, _) -> rewind(v, record, line));
            }
        }
    }

    // ———————————————————————— 退回 ————————————————————————

    /// 算出那次修改之前的内容，列出会改变什么，确认后退回。
    private void rewind(View view, DomainRecord record, HistoryStore.Line line) {
        view.act((platform, player) -> {
            WorldBounds height = platform.network().height(record.domain());
            if (height == null) {
                view.fail(text("failure.world_missing"));
                return;
            }
            platform.schedulers().io("读取历史记录", () -> {
                Revision before = platform.history().before(record, line.id());
                platform.schedulers().entity(player, () -> confirm(view, record, before, height));
            });
        });
    }

    private void confirm(View view, DomainRecord record, @Nullable Revision before, WorldBounds height) {
        List<Component> changes = before == null ? List.of() : changes(view, record, before);
        if (before == null || changes.isEmpty()) {
            view.fail(text(before == null ? "failure.no_revision" : "ui.history.same"));
            return;
        }
        view.open(new ConfirmPage(text("ui.history.rewind"), changes, text("ui.history.rewind"), confirmed -> confirmed.run(() ->
                confirmed.services().domains().rewind(confirmed.actor().withBypass(), domain, record.domain().version(), before, height), _ -> {
            confirmed.back();
            confirmed.notice(text("admin.rewound", arg("domain", Texts.domain(record.domain()))));
            open(confirmed, domain, true);
        })));
    }

    /// 从现在的内容退回去，会有哪些变化。
    private static List<Component> changes(View view, DomainRecord record, Revision before) {
        Domain now = record.domain();
        List<Component> lines = new ArrayList<>();
        if (!now.name().equals(before.name())) {
            lines.add(change("topic.look", Component.text(now.name()), Component.text(before.name())));
        }
        if (!Objects.equals(now.displayName(), before.displayName()) || !now.appearance().equals(before.appearance())) {
            lines.add(text("ui.history.restored", arg("topic", text("topic.look"))));
        }
        if (!now.shape().equals(before.shape())) {
            lines.add(change("topic.bounds", Texts.size(now.shape()), Texts.size(before.shape())));
        }
        if (!Objects.equals(now.teleport(), before.teleport())) {
            lines.add(text("ui.history.restored", arg("topic", text("topic.teleport"))));
        }
        if (!now.settings().equals(before.settings())) {
            lines.add(text("ui.history.restored", arg("topic", text("topic.inheritance"))));
        }
        lines.addAll(Cards.diff(view, now.envRules(), before.envRules()));
        lines.addAll(Cards.diff(view, now.guestRules(), before.guestRules()));
        Map<UUID, Member> members = record.members();
        members.keySet().stream().filter(player -> !before.members().containsKey(player))
                .forEach(player -> lines.add(text("ui.history.member_removed", arg("player", view.name(player)))));
        before.members().forEach((player, member) -> {
            if (!members.containsKey(player)) {
                lines.add(text("ui.history.member_added", arg("player", view.name(player))));
            } else if (!member.equals(members.get(player))) {
                lines.add(text("ui.history.member_changed", arg("player", view.name(player))));
            }
        });
        return lines;
    }

    private static Component change(String topic, Component from, Component to) {
        return text("ui.rule.change", arg("flag", text(topic)), arg("from", from), arg("to", to));
    }
}
