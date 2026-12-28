/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.session;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/// 来过服务器的玩家的名称，常驻内存：命令补全和显示离线玩家时不需要查询数据库或 Mojang。
public final class PlayerNames {

    private final Map<UUID, String> names;
    private volatile Object revision = new Object();

    public Object revision() {
        return revision;
    }
    private final Map<String, UUID> byName = new ConcurrentHashMap<>();

    public PlayerNames(Map<UUID, String> stored) {
        this.names = new ConcurrentHashMap<>(stored);
        stored.forEach((id, name) -> byName.put(name.toLowerCase(Locale.ROOT), id));
    }

    /// 名字已知的玩家。
    public boolean isKnown(UUID player) {
        return names.containsKey(player);
    }

    void seen(UUID player, String name) {
        String previous = names.put(player, name);
        if (!name.equals(previous)) {
            revision = new Object();
        }
        if (previous != null && !previous.equalsIgnoreCase(name)) {
            byName.remove(previous.toLowerCase(Locale.ROOT), player);
        }
        byName.put(name.toLowerCase(Locale.ROOT), player);
    }

    public String name(UUID player) {
        String known = names.get(player);
        return known == null ? player.toString() : known;
    }

    public @Nullable UUID find(String name) {
        return byName.get(name.toLowerCase(Locale.ROOT));
    }

    public List<String> startingWith(String prefix, int limit) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        Collection<String> all = names.values();
        return all.stream().filter(name -> name.toLowerCase(Locale.ROOT).startsWith(lower)).sorted().limit(limit).toList();
    }
}
