/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/// 玩家离开了一块领地，包括传送走。下线和领地被删除时不触发。
public final class PlayerLeaveDomainEvent extends PlayerDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public PlayerLeaveDomainEvent(Player player, DomainView domain) {
        super(player, domain);
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
