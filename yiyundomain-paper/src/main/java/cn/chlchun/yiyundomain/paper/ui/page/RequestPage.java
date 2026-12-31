/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.permission.ManagementAccess;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 处理一条申请。
final class RequestPage extends Page {

    private final UUID request;

    RequestPage(UUID request) {
        this.request = request;
    }

    @Override
    public String id() {
        return "request";
    }

    static Component status(View view, DomainRequest request) {
        Component status = text("ui.request.status." + request.status().name().toLowerCase(Locale.ROOT));
        return request.resolvedBy() == null ? status : text("ui.request.by", arg("status", status), arg("player", view.name(request.resolvedBy())));
    }

    @Override
    public Screen render(View view) {
        DomainRequest current = view.mailbox().request(request);
        Screen.Builder screen = Screen.of(this, text("ui.request.title"), Icons.SEND);
        DomainRecord record = current == null ? null : view.snapshot().record(current.domain());
        if (current == null || record == null) {
            return screen.info(text("failure.request_closed")).build();
        }
        screen.info("ui.request.domain", Texts.domain(record.domain()));
        screen.info("ui.request.from", Component.text(view.name(current.requester())));
        screen.info("ui.request.kind", text("ui.request.kind." + current.kind().name().toLowerCase(Locale.ROOT)));
        if (current.flag() != null) {
            screen.info("ui.request.flag", BuiltinFlags.FLY.equals(current.flag()) ? text("ui.flight.permission_only") : Texts.flag(current.flag()));
        }
        if (!current.message().isEmpty()) {
            screen.info("ui.request.message", Texts.inert(Component.text(current.message())));
        }
        screen.info("ui.inbox.status", status(view, current));
        if (!current.isPending()) {
            return screen.build();
        }
        screen.info("ui.members.expires", Texts.relative(current.expiresAt(), view.now()));
        if (current.requester().equals(view.player())) {
            screen.button("withdraw", Icons.REMOVE).on((v, _) -> v.run(() -> v.services().mail().withdraw(v.actor(), request), _ -> v.refresh()));
            return screen.build();
        }
        if (current.kind() == DomainRequest.Kind.INVITE ? !view.player().equals(current.target()) : !view.can(record.domain(), Management.REQUEST)) {
            return screen.info(text("ui.need.permission")).build();
        }
        switch (current.kind()) {
            case INVITE -> screen.button("accept", Icons.CONFIRM).primary().on((v, _) -> approve(v, record, null, false));
            case JOIN -> {
                RoleBook book = view.snapshot().roles(record.domain().owner());
                MemberRole newcomer = view.services().domains().newcomer(view.snapshot(), book.owner());
                var options = AddMemberPage.options(book);
                boolean owner = book.owner().equals(view.player()) || view.actor().bypassChecks();
                if (!owner) { options.removeIf(option -> !ManagementAccess.delegable(book, new RoleId(option.value()))); }
                String defaultRole = newcomer == null || !owner && !ManagementAccess.delegable(book, newcomer.id()) ? Roles.VISITOR : newcomer.id().value();
                screen.choice("role", Icons.ROLES, defaultRole, options);
                screen.button("approve", Icons.CONFIRM).desc().primary().on((v, _) ->
                        approve(v, record, new RoleId(form().text("role")), false));
            }
            case PERMISSION -> {
                screen.button("approve_player", Icons.CONFIRM).desc().primary()
                        .blocked(DomainPage.denied(view, record, Management.RULE_MEMBER)).on((v, _) -> approve(v, record, null, false));
                screen.button("approve_everyone", Icons.MEMBERS).desc()
                        .blocked(DomainPage.denied(view, record, Management.RULE_GUEST)).on((v, _) -> approve(v, record, null, true));
            }
        }
        screen.button("deny", Icons.REMOVE).danger().on((v, _) -> v.run(() -> v.services().mail().deny(v.actor(), request),
                _ -> v.notice(text("ui.request.denied"))));
        return screen.build();
    }

    private void approve(View view, DomainRecord record, @Nullable RoleId role, boolean everyone) {
        view.run(() -> view.services().mail().approve(view.actor(), request, role, everyone, view.limits(record.domain())),
                _ -> view.notice(text("ui.request.approved")));
    }
}
