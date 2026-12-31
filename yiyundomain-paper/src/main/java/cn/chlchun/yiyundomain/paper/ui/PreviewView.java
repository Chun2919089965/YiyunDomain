/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 用示例数据显示页面，操作都不生效。
final class PreviewView extends LiveView {

    private final Samples samples;
    private String page = "";
    private boolean start;
    private @Nullable RegionDraft work;

    PreviewView(YiyunDomainPlatform platform, Player player, Consumer<LiveView.Move> navigator, boolean dialog) {
        super(platform, player, navigator, dialog);
        samples = new Samples(player.getUniqueId(), player.getName(), player.getWorld().getUID(), platform.snapshot().flags(), Instant.now());
    }

    Page page(Pages.Entry entry, String variant) {
        page = entry.id();
        start = page.equals("create") && variant.equals("start");
        if (page.equals("create") && variant.equals("pending")) {
            var selection = samples.draft(page);
            work = new RegionDraft(selection.world(), null, 0, DomainShape.of(selection.draft()), null);
            work.start(RegionDraft.Operation.ADD, 0);
        }
        return Pages.preview(entry, samples.subject(entry.id()), variant, this);
    }

    @Override public void extend(String page, @Nullable DomainId domain, Screen.Builder screen) { }

    @Override
    public DomainSnapshot snapshot() {
        return samples.snapshot();
    }

    @Override public @Nullable RegionDraft regions() { return work; }
    @Override public cn.chlchun.yiyundomain.core.model.Draft.Parent binding() { return null; }

    @Override
    public Mailbox mailbox() {
        return samples.mailbox();
    }

    @Override
    public boolean administers(Domain domain) {
        return isAdmin();
    }

    @Override
    public List<Peer> servers() {
        return Samples.servers(Instant.now());
    }

    @Override
    public boolean isRemote(Domain domain) {
        return false;
    }

    @Override
    public @Nullable Component remote(Domain domain) {
        return null;
    }

    @Override
    public String name(UUID player) {
        return player.equals(player()) ? playerName() : samples.name(player);
    }

    @Override
    public @Nullable BigDecimal balance() {
        return BigDecimal.valueOf(25_000);
    }

    @Override
    public @Nullable Draft draft() {
        return start ? null : new Draft(samples.draft(page), null, List.of());
    }

    @Override
    public void prompt(Component label, String initial, int maxLength, Consumer<String> answer) {
        notice(text("ui.preview.not_applied"));
    }

    @Override
    public <T> void run(Supplier<CompletableFuture<Result<T, List<Failure>>>> change, Consumer<T> success) {
        notice(text("ui.preview.not_applied"));
    }

    @Override
    public void leave() {
        close();
    }

    @Override public void keepDraft() { close(); }

    @Override
    public void act(BiConsumer<YiyunDomainPlatform, Player> action) {
        // 有些页面在显示时就会调用（例如把通知标为已读），这里不能再刷新页面。
    }
}
