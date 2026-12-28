/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerEvent;

/// 玩家跨越领地的边界。在玩家所在的线程上同步触发，可以访问玩家和附近的世界。
public abstract class PlayerDomainEvent extends PlayerEvent {

    private final DomainView domain;

    protected PlayerDomainEvent(Player player, DomainView domain) {
        super(player);
        this.domain = domain;
    }

    public final DomainView domain() {
        return domain;
    }
}
