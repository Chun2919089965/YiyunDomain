/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.Optional;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jspecify.annotations.Nullable;

/// 其他服务器做的修改已经在本服生效，包括离线期间积累、现在才补上的。在写线程上触发。
public final class RemoteDomainChangedEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final @Nullable DomainView previous;
    private final @Nullable DomainView current;

    public RemoteDomainChangedEvent(@Nullable DomainView previous, @Nullable DomainView current) {
        super(true);
        if (previous == null && current == null) {
            throw new IllegalArgumentException("修改前后不能都为空");
        }
        this.previous = previous;
        this.current = current;
    }

    /// 修改之前的样子；新建的为空。
    public Optional<DomainView> previous() {
        return Optional.ofNullable(previous);
    }

    /// 现在的样子；已经删除的为空。
    public Optional<DomainView> current() {
        return Optional.ofNullable(current);
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }
}
