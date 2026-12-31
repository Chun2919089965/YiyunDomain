/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Services;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.MainConfig;
import cn.chlchun.yiyundomain.paper.text.Messages;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 不依赖服务端的 [View]：数据来自 [Samples]，操作什么也不做。
class FakeView implements View {

    final UUID player;
    final Samples samples;
    final boolean admin;
    final @Nullable BigDecimal balance;
    final Services services;
    @Nullable Draft draft;
    @Nullable MainConfig config;
    UiTexts translations;

    FakeView(UUID player, Samples samples, boolean admin, @Nullable BigDecimal balance, Services services) {
        this.player = player;
        this.samples = samples;
        this.admin = admin;
        this.balance = balance;
        this.services = services;
    }

    @Override
    public UUID player() {
        return player;
    }

    @Override
    public String playerName() {
        return samples.name(player);
    }

    @Override
    public DomainSnapshot snapshot() {
        return samples.snapshot();
    }

    @Override
    public Mailbox mailbox() {
        return samples.mailbox();
    }

    @Override
    public Services services() {
        return services;
    }

    @Override
    public Instant now() {
        return Fixtures.NOW;
    }

    @Override
    public boolean has(String permission) {
        return admin || !permission.startsWith(Permissions.ADMIN);
    }

    @Override
    public AdminHealth adminHealth() {
        return new AdminHealth("RUNNING", false, true, false, 0, 0, 0, 0, java.util.List.of(), 0);
    }

    @Override
    public boolean isAdmin() {
        return admin;
    }

    @Override
    public boolean administers(Domain domain) {
        return admin;
    }

    @Override
    public List<Peer> servers() {
        return Samples.servers(now());
    }

    @Override
    public String server(ServerId server) {
        return server.value();
    }

    /// 名叫 garden 的示例领地当作在其他服务器上。
    @Override
    public boolean isRemote(Domain domain) {
        return domain.name().equals("garden");
    }

    @Override
    public @Nullable Component remote(Domain domain) {
        return isRemote(domain) ? Messages.text("network.remote.online", Messages.arg("server", domain.server().value())) : null;
    }

    @Override
    public Instant lastSeen(UUID id) {
        return now();
    }

    @Override
    public Actor actor() {
        return Actor.player(player, playerName());
    }

    @Override
    public boolean isBypassing() {
        return false;
    }

    @Override
    public Preferences preferences() {
        return Preferences.DEFAULT;
    }

    @Override
    public MainConfig config() {
        return Objects.requireNonNull(config);
    }

    @Override
    public String name(UUID id) {
        return samples.name(id);
    }

    @Override
    public Component money(BigDecimal amount) {
        return Component.text(amount.toPlainString());
    }

    @Override
    public @Nullable BigDecimal balance() {
        return balance;
    }

    @Override
    public LimitProfile limits() {
        return LimitProfile.UNLIMITED;
    }

    @Override
    public LimitProfile limits(Domain domain) {
        return LimitProfile.UNLIMITED;
    }

    @Override
    public String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(translations.renderer().render(component, Locale.US));
    }

    @Override
    public @Nullable String world(UUID world) {
        return "world";
    }

    @Override
    public Component wand() {
        return Component.translatable("item.minecraft.golden_hoe");
    }

    @Override
    public Spot here() {
        return new Spot(Fixtures.WORLD, 0, 64, 0, 0);
    }

    @Override
    public List<UUID> online() {
        return List.of(Samples.OWNER, Samples.FRIEND, Samples.TENANT);
    }

    @Override
    public @Nullable UUID find(String name) {
        return null;
    }

    @Override
    public List<String> names(String prefix, int limit) {
        return List.of();
    }

    @Override
    public @Nullable Draft draft() {
        return draft;
    }

    @Override
    public void extend(String page, @Nullable DomainId domain, Screen.Builder screen) {
    }

    @Override
    public void open(Page page) {
    }

    @Override
    public void replace(Page page) {
    }

    @Override
    public void back() {
    }

    @Override
    public void backFrom(Page page) {
        back();
    }

    @Override
    public void refresh() {
    }

    @Override
    public void prompt(Component label, String initial, int maxLength, Consumer<String> answer) {
    }

    @Override
    public void close() {
    }

    @Override
    public void leave() {
    }

    @Override
    public void celebrate(Component message) {
        notice(message);
    }

    @Override
    public void notice(Component message) {
    }

    @Override
    public void fail(Component message) {
    }

    @Override
    public <T> void run(Supplier<CompletableFuture<Result<T, List<Failure>>>> change, Consumer<T> success) {
    }

    @Override
    public void act(BiConsumer<YiyunDomainPlatform, Player> action) {
    }
}
