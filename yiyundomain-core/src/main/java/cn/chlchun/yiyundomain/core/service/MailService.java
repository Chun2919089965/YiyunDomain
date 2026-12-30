/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.MailPolicy;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import org.jspecify.annotations.Nullable;

/// 收件箱与申请的处理规则。
public final class MailService {

    /// 申请留言的最大长度。
    public static final int MAX_MESSAGE = 200;

    private final DomainService service;
    private final DomainWriter writer;

    public MailService(DomainService service) {
        this.service = service;
        this.writer = service.writer();
    }

    public Mailbox mailbox() {
        return writer.mailbox();
    }

    // ———————————————————————— 发出申请 ————————————————————————

    /// 邀请玩家成为成员，由对方确认。
    public CompletableFuture<Result<DomainRequest, List<Failure>>> invite(Actor actor, DomainId id, UUID target,
                                                                          LimitProfile limits) {
        UUID requester = Objects.requireNonNull(actor.player(), "邀请人必须是玩家");
        return service.at(id, actor, new DomainAction.Invite(id, target, limits), DomainRequest.class, () -> open(actor, id, DomainRequest.Kind.INVITE, requester, target, null, "", (snapshot, domain) -> {
            List<Failure> failures = new ArrayList<>(DomainService.authorize(snapshot, actor, domain, Management.INVITE));
            if (failures.isEmpty()) {
                failures.addAll(service.rules().checkMember(snapshot, id, target, limits));
                failures.addAll(notMemberYet(snapshot, domain, target));
                failures.addAll(service.delegate(snapshot, actor, domain, target, null));
            }
            return failures;
        }, (domain, _) -> Map.of(target, Notice.of("yiyundomain.notice.invite").domain(domain)
                .player("player", requester))));
    }

    /// 申请加入领地。
    public CompletableFuture<Result<DomainRequest, List<Failure>>> join(Actor actor, DomainId id, String message) {
        UUID requester = Objects.requireNonNull(actor.player(), "申请人必须是玩家");
        return service.at(id, actor, new DomainAction.Join(id, message), DomainRequest.class, () -> open(actor, id, DomainRequest.Kind.JOIN, requester, null, null, message, (snapshot, domain) -> {
            List<Failure> failures = new ArrayList<>(service.rules().checkEditable(snapshot, id));
            failures.addAll(notMemberYet(snapshot, domain, requester));
            return failures;
        }, (domain, snapshot) -> toManagers(snapshot, domain, Notice.of(message.isEmpty()
                ? "yiyundomain.notice.join" : "yiyundomain.notice.join_message").domain(domain)
                .player("player", requester).text("message", message))));
    }

    /// 申请一项权限。
    public CompletableFuture<Result<DomainRequest, List<Failure>>> permission(Actor actor, DomainId id, FlagKey flag) {
        UUID requester = Objects.requireNonNull(actor.player(), "申请人必须是玩家");
        return service.at(id, actor, new DomainAction.AskPermission(id, flag), DomainRequest.class, () -> open(actor, id, DomainRequest.Kind.PERMISSION, requester, null, flag, "", (snapshot, domain) -> {
            List<Failure> failures = new ArrayList<>(service.rules().checkEditable(snapshot, id));
            int flagId = snapshot.flags().id(flag);
            if (flagId < 0 || snapshot.flags().kind(flagId) != FlagKind.PRIVILEGE) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.unknown_flag"));
            } else if (snapshot.flags().requestable(flag).isEmpty()) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.flag_locked"));
            } else if (snapshot.flags().requestable(flag).stream().allMatch(leaf -> snapshot.explainPrivilege(domain, requester, leaf).allowed())) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.already_allowed"));
            }
            return failures;
        }, (domain, snapshot) -> toManagers(snapshot, domain, Notice.of("yiyundomain.notice.permission")
                .domain(domain).player("player", requester).flag(flag))));
    }

    private static List<Failure> notMemberYet(DomainSnapshot snapshot, Domain domain, UUID player) {
        if (domain.owner().equals(player)) {
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.owner_as_member"));
        }
        return snapshot.member(domain.id(), player) == null ? List.of()
                : List.of(new Failure.InvalidRequest("yiyundomain.failure.already_member"));
    }

    private static Map<UUID, Notice> toManagers(DomainSnapshot snapshot, Domain domain, Notice notice) {
        Map<UUID, Notice> notices = new LinkedHashMap<>();
        for (Domain level = domain; level != null; level = level.settings().inheritMembers() && level.parentId() != null
                ? snapshot.domain(level.parentId()) : null) {
            notices.put(level.owner(), notice);
            for (Member member : snapshot.members(level.id())) {
                if (cn.chlchun.yiyundomain.core.permission.ManagementAccess.allows(snapshot, domain, member.player(), Management.REQUEST)) {
                    notices.put(member.player(), notice);
                }
            }
        }
        return notices;
    }

    private CompletableFuture<Result<DomainRequest, List<Failure>>> open(Actor actor, DomainId id,
            DomainRequest.Kind kind, UUID requester, @Nullable UUID target, @Nullable FlagKey flag, String message,
            BiFunction<DomainSnapshot, Domain, List<Failure>> check,
            BiFunction<Domain, DomainSnapshot, Map<UUID, Notice>> notices) {
        return writer.submit((snapshot, now) -> {
            Domain domain = snapshot.domain(id);
            if (domain == null) {
                return Result.err(List.of(new Failure.NotFound(id)));
            }
            List<Failure> failures = new ArrayList<>(check.apply(snapshot, domain));
            if (message.length() > MAX_MESSAGE) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.message_too_long"));
            }
            for (DomainRequest other : mailbox().requests()) {
                // 同一个人对同一块领地、同一类申请只能有一条待处理；邀请按被邀请的人区分。
                if (other.kind() != kind || !other.domain().equals(id) || !Objects.equals(other.target(), target)
                        || (kind != DomainRequest.Kind.INVITE && !other.requester().equals(requester))) {
                    continue;
                }
                if (other.isPending()) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.duplicate_request"));
                } else if (other.status() == DomainRequest.Status.DENIED && other.resolvedAt() != null
                        && now.isBefore(other.resolvedAt().plus(service.policies().mail().deniedCooldown()))
                        && (kind != DomainRequest.Kind.PERMISSION || Objects.equals(other.flag(), flag))) {
                    failures.add(new Failure.InvalidRequest("yiyundomain.failure.request_cooldown"));
                }
            }
            if (!failures.isEmpty()) {
                return Result.err(failures.stream().distinct().toList());
            }
            DomainRequest request = new DomainRequest(UuidV7.next(), kind, id, requester, target, flag, message,
                    DomainRequest.Status.PENDING, now, now.plus(service.policies().mail().requestLifetime()), null, null);
            SideEffects.Builder effects = SideEffects.builder().request(request);
            notices.apply(domain, snapshot).forEach((player, notice) ->
                    effects.send(InboxEntry.of(player, notice, now).forRequest(request.id())));
            return Result.ok(new DomainWriter.Plan<>(ChangeSet.builder().build(),
                    new HistoryEntry(id, actor, "request." + kind.name().toLowerCase(Locale.ROOT), now), _ -> request)
                    .with(effects.build()));
        });
    }

    // ———————————————————————— 处理申请 ————————————————————————

    /// 批准申请或接受邀请。
    ///
    /// @param role     加入申请：批准后是什么身份；为空时用新成员的身份
    /// @param everyone 权限申请：允许所有访客，而不只是这个人
    /// @param limits   领地主人的限额档案，用来检查成员上限
    public CompletableFuture<Result<Domain, List<Failure>>> approve(Actor actor, UUID requestId,
                                                                    @Nullable RoleId role, boolean everyone,
                                                                    LimitProfile limits) {
        DomainId id = domainOf(requestId);
        return service.at(id, actor, new DomainAction.Approve(id, requestId, role, everyone, limits), Domain.class, () -> resolve(actor, requestId, DomainRequest.Status.APPROVED, (snapshot, record, request, now) -> {
            UUID player = request.target() == null ? request.requester() : request.target();
            List<Failure> failures = new ArrayList<>(service.rules().checkEditable(snapshot, id));
            Member member = record.members().get(player);
            boolean joins = member == null && !everyone;
            if (joins) {
                failures.addAll(service.rules().checkMember(snapshot, id, player, limits).stream()
                        .filter(Failure.LimitExceeded.class::isInstance).toList());
            }
            if (record.domain().owner().equals(player)) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.owner_as_member"));
            }
            if (request.kind() == DomainRequest.Kind.PERMISSION) {
                if (role != null || player.equals(actor.player())) { failures.add(new Failure.NoPermission(id, true)); }
                if (!everyone && member != null && cn.chlchun.yiyundomain.core.permission.ManagementAccess.protectedMember(
                        snapshot.roles(record.domain().owner()), record.domain(), member)) {
                    failures.addAll(DomainService.authorize(snapshot, actor, record.domain(), cn.chlchun.yiyundomain.core.permission.Role.OWNER));
                }
                failures.addAll(DomainService.authorize(snapshot, actor, record.domain(), everyone ? Management.RULE_GUEST : Management.RULE_MEMBER));
            } else if (request.target() != null) {
                if (role != null || everyone) { failures.add(new Failure.NoPermission(id, true)); }
                Actor inviter = Actor.player(request.requester(), "inviter");
                failures.addAll(DomainService.authorize(snapshot, inviter, record.domain(), Management.INVITE));
                failures.addAll(service.delegate(snapshot, inviter, record.domain(), player, null));
            } else {
                if (everyone) { failures.add(new Failure.NoPermission(id, true)); }
                failures.addAll(service.delegate(snapshot, actor, record.domain(), player, role));
            }
            failures.addAll(DomainService.roleFailures(snapshot, record.domain(), role));
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            if (request.kind() == DomainRequest.Kind.PERMISSION) {
                List<FlagKey> editable = snapshot.flags().requestable(Objects.requireNonNull(request.flag()));
                if (editable.isEmpty()) {
                    return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.flag_locked")));
                }
                Member granted = member == null ? Member.of(id, player, now) : member;
                RuleSet updated = everyone ? record.domain().guestRules() : granted.overrides();
                for (FlagKey leaf : editable) {
                    updated = updated.with(leaf, TriState.ALLOW);
                }
                if (everyone) {
                    Domain domain = record.domain();
                    return Result.ok(record.withDomain(domain.withRules(domain.envRules(), updated, now)));
                }
                return Result.ok(DomainService.touch(record.withMember(granted.withOverrides(updated)), now));
            }
            return Result.ok(member != null ? record
                    : DomainService.touch(record.withMember(Member.of(id, player, now).withRole(service.granted(snapshot, record.domain(), role))), now));
        }));
    }

    /// 拒绝申请或邀请。
    public CompletableFuture<Result<Domain, List<Failure>>> deny(Actor actor, UUID requestId) {
        DomainId id = domainOf(requestId);
        return service.at(id, actor, new DomainAction.Deny(id, requestId), Domain.class, () -> resolve(actor, requestId, DomainRequest.Status.DENIED, (_, record, _, _) -> Result.ok(record)));
    }

    /// 申请人撤回自己的申请。
    public CompletableFuture<Result<Domain, List<Failure>>> withdraw(Actor actor, UUID requestId) {
        DomainId id = domainOf(requestId);
        return service.at(id, actor, new DomainAction.WithdrawRequest(id, requestId), Domain.class, () -> resolve(actor, requestId, DomainRequest.Status.WITHDRAWN, (_, record, _, _) -> Result.ok(record)));
    }

    /// 申请所属的领地；申请不存在时返回不存在的领地，由后面的检查报告。
    private DomainId domainOf(UUID request) {
        DomainRequest found = mailbox().request(request);
        return found == null ? new DomainId(new UUID(0, 0)) : found.domain();
    }

    @FunctionalInterface
    private interface Resolution {
        Result<DomainRecord, List<Failure>> apply(DomainSnapshot snapshot, DomainRecord record, DomainRequest request,
                                                  Instant now);
    }

    private CompletableFuture<Result<Domain, List<Failure>>> resolve(Actor actor, UUID requestId,
                                                                     DomainRequest.Status status, Resolution change) {
        return writer.submit((snapshot, now) -> {
            DomainRequest request = mailbox().request(requestId);
            DomainRecord record = request == null ? null : snapshot.record(request.domain());
            if (request == null || record == null || !request.isPending() || !request.expiresAt().isAfter(now)) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.request_closed")));
            }
            List<Failure> denied;
            if (status == DomainRequest.Status.WITHDRAWN) {
                denied = request.requester().equals(actor.player()) ? List.of()
                        : List.of(new Failure.NoPermission(request.domain(), false));
            } else if (request.target() != null) {
                denied = request.target().equals(actor.player()) ? List.of()
                        : List.of(new Failure.NoPermission(request.domain(), false));
            } else {
                denied = DomainService.authorize(snapshot, actor, record.domain(), Management.REQUEST);
            }
            if (!denied.isEmpty()) {
                return Result.err(denied);
            }
            Result<DomainRecord, List<Failure>> outcome = change.apply(snapshot, record, request, now);
            if (!outcome.isOk()) {
                return Result.err(outcome.error());
            }
            SideEffects.Builder effects = SideEffects.builder()
                    .request(request.resolved(status, actor.player(), now));
            if (status != DomainRequest.Status.WITHDRAWN) {
                String key = "yiyundomain.notice." + request.kind().name().toLowerCase(Locale.ROOT)
                        + (status == DomainRequest.Status.APPROVED ? "_approved" : "_denied");
                Notice notice = Notice.of(key).domain(record.domain());
                notice = request.target() == null ? notice : notice.player("player", request.target());
                notice = request.flag() == null ? notice : notice.flag(request.flag());
                effects.send(InboxEntry.of(request.requester(), notice, now));
            }
            ChangeSet changes = outcome.value() == record ? ChangeSet.builder().build()
                    : ChangeSet.upsert(outcome.value());
            return DomainService.plan(changes, actor, request.domain(),
                    "request." + status.name().toLowerCase(Locale.ROOT), now).map(plan -> plan.with(effects.build()));
        });
    }

    // ———————————————————————— 收件箱 ————————————————————————

    /// 发送一条通知。
    public CompletableFuture<?> send(Collection<UUID> players, Notice notice) {
        return update((effects, now) -> players.forEach(player -> effects.send(InboxEntry.of(player, notice, now))));
    }

    /// 把条目标为已读。需要处理的申请不受影响，会一直显示到有人处理。
    public CompletableFuture<?> markRead(UUID player) {
        return update((effects, _) -> mailbox().inbox(player).stream().filter(entry -> !entry.read())
                .forEach(entry -> effects.send(entry.asRead())));
    }

    /// 删除已经处理完的条目。
    public CompletableFuture<?> clear(UUID player) {
        return update((effects, now) -> mailbox().inbox(player).stream()
                .filter(entry -> entry.request() == null ? entry.offer() == null || !isOpenOffer(entry, now)
                        : !mailbox().needsAttention(entry))
                .forEach(effects::remove));
    }

    private boolean isOpenOffer(InboxEntry entry, Instant now) {
        DomainRecord record = entry.offer() == null ? null : writer.snapshot().record(entry.offer());
        return record != null && record.invited(entry.player(), now);
    }

    /// 作废到期的申请，清理保留期之外的条目。
    public CompletableFuture<?> sweep(Instant at) {
        MailPolicy policy = service.policies().mail();
        return update((effects, now) -> {
            DomainSnapshot snapshot = writer.snapshot();
            Instant cutoff = now.minus(policy.retention());
            Instant unreadCutoff = policy.unreadRetention().isZero() ? null : now.minus(policy.unreadRetention());
            Set<UUID> removed = new HashSet<>();
            for (DomainRequest request : mailbox().requests()) {
                Domain domain = snapshot.domain(request.domain());
                // 其他服刚创建的领地可能还没有同步过来，留一段时间再当作已经删除。
                if ((domain == null && request.createdAt().isBefore(now.minus(Duration.ofHours(1)))) || (!request.isPending() && request.resolvedAt() != null
                        && request.resolvedAt().isBefore(cutoff))) {
                    effects.removeRequest(request.id());
                    removed.add(request.id());
                } else if (domain != null && snapshot.isLocal(domain) && request.isPending()
                        && !request.expiresAt().isAfter(now)) {
                    effects.request(request.resolved(DomainRequest.Status.EXPIRED, null, now));
                    effects.send(InboxEntry.of(request.requester(), Notice.of("yiyundomain.notice.request_expired")
                            .domain(domain), now));
                }
            }
            for (List<InboxEntry> entries : mailbox().all()) {
                for (InboxEntry entry : entries) {
                    boolean orphaned = entry.request() != null && removed.contains(entry.request());
                    boolean stale = entry.read() && entry.createdAt().isBefore(cutoff) && !mailbox().needsAttention(entry)
                            && !isOpenOffer(entry, now);
                    boolean expiredNotice = unreadCutoff != null && !entry.read() && entry.request() == null && entry.offer() == null
                            && entry.createdAt().isBefore(unreadCutoff);
                    if (orphaned || stale || expiredNotice) {
                        effects.remove(entry);
                    }
                }
            }
        });
    }

    private CompletableFuture<?> update(BiConsumer<SideEffects.Builder, Instant> change) {
        return writer.submit((_, now) -> {
            SideEffects.Builder effects = SideEffects.builder();
            change.accept(effects, now);
            return Result.ok(new DomainWriter.Plan<>(ChangeSet.builder().build(),
                    HistoryEntry.none(now), _ -> true).with(effects.build()));
        });
    }
}
