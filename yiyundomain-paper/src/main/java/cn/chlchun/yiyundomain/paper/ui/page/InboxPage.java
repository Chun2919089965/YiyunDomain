/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 收件箱。打开时把通知标为已读，这一次仍然标出哪些是新的。
public final class InboxPage extends Page {

    private @Nullable Set<UUID> fresh;
    private final boolean pendingOnly;

    public InboxPage() { this(false); }

    InboxPage(boolean pendingOnly) { this.pendingOnly = pendingOnly; }

    @Override
    public String id() {
        return "inbox";
    }

    @Override
    public Screen render(View view) {
        List<InboxEntry> entries = view.mailbox().inbox(view.player()).stream()
                .filter(entry -> !pendingOnly || view.mailbox().needsAttention(entry))
                .sorted(Comparator.comparing((InboxEntry entry) -> !isPending(view, entry))
                        .thenComparing(Comparator.comparing(InboxEntry::createdAt).reversed())).toList();
        if (fresh == null) {
            fresh = entries.stream().filter(entry -> !entry.read()).map(InboxEntry::id).collect(Collectors.toSet());
            if (!pendingOnly && !fresh.isEmpty()) {
                view.act((platform, player) -> platform.services().mail().markRead(player.getUniqueId()));
            }
        }
        Screen.Builder screen = Screen.of(this, text(pendingOnly ? "ui.inbox.pending_title" : "ui.inbox.title"), Icons.INBOX)
                .list(text(pendingOnly ? "ui.inbox.pending_empty" : "ui.inbox.empty"));
        screen.info("ui.inbox.count", Component.text(entries.size()));
        for (InboxEntry entry : entries) {
            DomainRequest request = entry.request() == null ? null : view.mailbox().request(entry.request());
            boolean pending = isPending(view, entry);
            Screen.Builder.Item item = screen.entry("mail_" + entry.id(), pending ? Icons.SEND : Icons.INBOX, title(view, entry))
                    .argument("is_pending", pending).argument("is_unread", fresh.contains(entry.id()))
                    .argument("created_at", Texts.relative(entry.createdAt(), view.now()))
                    .argument("message", Texts.notice(view::name, view::money, entry.notice(), view.now()))
                    .state(pending ? "pending" : fresh.contains(entry.id()) ? "unread" : "")
                    .line(Texts.notice(view::name, view::money, entry.notice(), view.now()))
                    .line("ui.inbox.time", Texts.relative(entry.createdAt(), view.now()));
            if (request != null) {
                item.line("ui.inbox.status", RequestPage.status(view, request));
                item.opens(() -> new RequestPage(request.id()));
            } else if (entry.offer() != null) {
                item.opens(() -> new OfferPage(Objects.requireNonNull(entry.offer())));
            } else {
                DomainId domain = domain(entry);
                if (domain != null && view.snapshot().domain(domain) != null) {
                    item.opens(() -> new ManagePage(domain));
                }
            }
        }
        if (pendingOnly) { return screen.build(); }
        screen.button("clear", Icons.DELETE).desc().danger().blocked(entries.isEmpty() ? text("ui.inbox.empty") : null).on((v, _) ->
                v.act((platform, player) -> platform.services().mail().clear(player.getUniqueId())
                        .thenRun(() -> platform.schedulers().entity(player, v::refresh))));
        return screen.build();
    }

    /// 通知的第一句短标题：是哪一类事情。
    private static Component title(View view, InboxEntry entry) {
        String key = entry.notice().key();
        return key.startsWith("yiyundomain.notice.") ? text("ui.inbox.kind." + kind(key.substring("yiyundomain.notice.".length())))
                : Texts.notice(view::name, view::money, entry.notice(), view.now());
    }

    static String kind(String notice) {
        if (notice.startsWith("rent") || notice.startsWith("lease") || notice.startsWith("tenant")
                || notice.equals("reclaimed") || notice.equals("move_out") || notice.equals("landlord_changed")
                || notice.equals("deposit_return") || notice.equals("autorenew_due")) {
            return "rent";
        }
        if (notice.startsWith("upkeep")) {
            return "upkeep";
        }
        if (notice.startsWith("inactive")) {
            return "inactive";
        }
        if (notice.startsWith("invite") || notice.startsWith("join") || notice.startsWith("permission") || notice.startsWith("request")) {
            return "request";
        }
        return notice.equals("admin_change") || notice.equals("assigned") || notice.equals("taken") ? "admin" : "sale";
    }

    private static boolean isPending(View view, InboxEntry entry) {
        DomainRequest request = entry.request() == null ? null : view.mailbox().request(entry.request());
        if (request != null) {
            return request.isPending();
        }
        DomainRecord record = entry.offer() == null ? null : view.snapshot().record(entry.offer());
        return record != null && record.invited(view.player(), view.now());
    }

    private static @Nullable DomainId domain(InboxEntry entry) {
        String typed = entry.notice().arguments().get("domain");
        return typed == null || !typed.startsWith("domain:") ? null : new DomainId(UUID.fromString(typed.split(":", 3)[1]));
    }
}
