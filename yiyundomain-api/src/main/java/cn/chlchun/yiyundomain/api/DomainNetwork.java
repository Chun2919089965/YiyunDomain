/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

/// 群组服信息。没有加入群组服时，所有领地都属于本服。
public interface DomainNetwork {

    record Server(String id, String displayName, boolean online, boolean connected, boolean self, int players,
                  Optional<Instant> lastSeen) {}

    record Request(UUID id, String sender, String channel, int version, String payload) {}

    List<Server> servers();

    Optional<String> worldName(UUID world);

    Registration respond(String channel, Function<Request, CompletionStage<String>> handler);

    CompletionStage<String> request(String server, String channel, int version, String payload);

    boolean isEnabled();

    /// 本服的标识。
    String server();

    /// 领地是否属于本服。附属只应该在归属服上处理领地对应的方块和实体。
    ///
    /// @return 领地不存在时为 `false`
    boolean isHome(DomainId domain);

    /// 领地所在的服务器。
    Optional<String> serverOf(DomainId domain);

    /// 一台服务器是否在线。
    boolean isOnline(String server);
}
