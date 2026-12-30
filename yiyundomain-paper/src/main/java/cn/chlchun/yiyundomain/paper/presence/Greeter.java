/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.presence;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.paper.event.PlayerDomainChangedEvent;
import cn.chlchun.yiyundomain.api.paper.event.PlayerEnterDomainEvent;
import cn.chlchun.yiyundomain.api.paper.event.PlayerLeaveDomainEvent;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.MainConfig;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 进出领地的提示。
public final class Greeter {


    private final YiyunDomainPlatform platform;

    public Greeter(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    /// 位置变化后更新当前领地。在玩家线程上调用。
    ///
    /// Folia 上命令和插件的传送不触发传送事件，所以每秒还会按玩家的实际位置调用一次。
    public void arrived(Player player, PlayerSession session, Location to) {
        Domain found = session.cursor().at(platform.snapshot(), to.getWorld().getUID(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
        arrived(player, session, to, found);
    }

    public void arrived(Player player, PlayerSession session, Location to, @Nullable Domain found) {
        session.placeholders().update(to, player.locale());
        boolean walked = session.borders().walked(to);
        DomainId domain = found == null ? null : found.id();
        DomainId left = session.currentDomain();
        if (Objects.equals(left, domain)) {
            return;
        }
        session.currentDomain(domain);
        platform.extensions().events().domainChanged(player.getUniqueId(), left, domain);
        Domain gone = left == null ? null : platform.snapshot().domain(left);
        if (gone != null && PlayerLeaveDomainEvent.getHandlerList().getRegisteredListeners().length > 0) {
            new PlayerLeaveDomainEvent(player, gone).callEvent();
        }
        if (found != null && PlayerEnterDomainEvent.getHandlerList().getRegisteredListeners().length > 0) {
            new PlayerEnterDomainEvent(player, found).callEvent();
        }
        if (PlayerDomainChangedEvent.getHandlerList().getRegisteredListeners().length > 0) {
            new PlayerDomainChangedEvent(player, Optional.ofNullable(gone), Optional.ofNullable(found)).callEvent();
        }
        // 领地在脚下被创建、修改、删除时不画线，别人的操作不该在这里冒出来。
        if (walked) {
            platform.borders().crossed(player, session, to, gone, found);
        }
        moved(player, session, left, domain);
    }

    private void moved(Player player, PlayerSession session, @Nullable DomainId from, @Nullable DomainId to) {
        MainConfig.GreetingsSection config = platform.settings().main().greetings();
        DomainSnapshot snapshot = platform.snapshot();
        Domain destination = to == null ? null : snapshot.domain(to);
        if (!config.subdomains() && destination != null && !destination.isTopLevel()) { return; }
        var style = destination == null ? config.leave() : switch (cn.chlchun.yiyundomain.core.permission.Role.of(snapshot, destination, player.getUniqueId())) {
            case OWNER -> config.own();
            case GUEST -> config.visitor();
            default -> config.member();
        };
        if (style == MainConfig.GreetingStyle.DEFAULT) { style = config.style(); }
        if (style == MainConfig.GreetingStyle.NONE || !session.preferences().greetings()) {
            return;
        }
        // 在边界上来回走时不刷屏。
        if (!session.tryUse("greet:" + (to == null ? from : to), config.cooldown())) {
            return;
        }
        Greetings.Greeting greeting = platform.greetings(player).moved(from == null ? null : snapshot.domain(from),
                to == null ? null : snapshot.domain(to), config.wilderness());
        if (greeting == null) {
            return;
        }
        if (style == MainConfig.GreetingStyle.ACTION_BAR) {
            platform.messages().actionBar(player, greeting.line());
        } else {
            player.showTitle(Title.title(platform.messages().render(player, greeting.title()), platform.messages().render(player, greeting.subtitle()),
                    Title.Times.times(Duration.ofMillis(config.fadeIn()), Duration.ofMillis(config.stay()), Duration.ofMillis(config.fadeOut()))));
        }
    }
}
