/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 给玩家的收件箱发通知。离线玩家上线后会看到，在线玩家立即收到提醒。
public interface DomainInbox {

    /// @param key       翻译键
    /// @param arguments 翻译的参数，在 MiniMessage 里写作 `<名称>`
    /// @param domain    有关的领地；点击通知会打开它
    void send(Collection<UUID> players, String key, Map<String, String> arguments, @Nullable DomainId domain);
}
