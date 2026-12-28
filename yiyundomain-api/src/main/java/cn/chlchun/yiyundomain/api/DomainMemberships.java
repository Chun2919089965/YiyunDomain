/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/// 成员、管理者、邀请、加入和权限申请。
public interface DomainMemberships {

    /// 替玩家申请加入一块领地，进入主人和管理者的收件箱。遵守和 `/yd request join` 相同的防刷和有效期规则。
    ///
    /// @param message 附言，可以为空字符串
    /// @return 申请的编号
    CompletionStage<Result<UUID, List<Failure>>> request(UUID player, DomainId domain, String message);

    boolean isMember(UUID player, DomainId domain);

    record Member(UUID player, Optional<String> role, boolean manager, Instant joinedAt, Optional<Instant> expiresAt,
                  Map<FlagKey, TriState> overrides) {
        public Member { overrides = Map.copyOf(overrides); }
    }

    record Relation(boolean owner, boolean tenant, boolean member, boolean manager, String effectiveRole) {}

    enum RequestKind { INVITE, JOIN, PERMISSION }
    enum RequestStatus { PENDING, APPROVED, DENIED, EXPIRED, WITHDRAWN }
    record Request(UUID id, RequestKind kind, DomainId domain, UUID requester, Optional<UUID> target,
                   Optional<FlagKey> flag, String message, RequestStatus status, Instant createdAt, Instant expiresAt,
                   Optional<UUID> resolvedBy, Optional<Instant> resolvedAt) {}

    Optional<Request> requestById(UUID request);
    List<Request> pending(DomainId domain);
    CompletionStage<Result<UUID, List<Failure>>> requestPermission(UUID actor, DomainId domain, FlagKey flag);
    CompletionStage<Result<DomainView, List<Failure>>> withdraw(UUID actor, UUID request);

    List<Member> list(DomainId domain);
    Optional<Member> find(DomainId domain, UUID player);
    Optional<Relation> relation(DomainId domain, UUID player);
    CompletionStage<Result<UUID, List<Failure>>> invite(UUID actor, DomainId domain, UUID player);
    CompletionStage<Result<DomainView, List<Failure>>> resolve(UUID actor, UUID request, boolean approve);
    CompletionStage<Result<DomainView, List<Failure>>> manager(UUID actor, DomainId domain, UUID member, boolean manager);
    CompletionStage<Result<DomainView, List<Failure>>> assign(UUID actor, DomainId domain, UUID member, String role);
}
