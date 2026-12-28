/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.domain.DomainView;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/// 玩家进入了一块领地。从父领地走进子领地时，先触发离开父领地，再触发进入子领地。
///
/// 只读：想阻止玩家进入，用 `movement.enter` 权限。
public final class PlayerEnterDomainEvent extends PlayerDomainEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public PlayerEnterDomainEvent(Player player, DomainView domain) {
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
