package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainMemberships;
import cn.chlchun.yiyundomain.api.DomainRoles;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

record People(YiyunDomainPlatform platform) implements DomainMemberships, DomainRoles {
    private Actor actor(UUID player) { return Actor.player(player, platform.names().name(player)); }

    static Member member(cn.chlchun.yiyundomain.core.model.Member member) {
        return new Member(member.player(), Optional.ofNullable(member.role()).map(RoleId::value), member.manager(), member.joinedAt(),
                Optional.ofNullable(member.expiresAt()), member.overrides().values());
    }

    @Override
    public List<Member> list(DomainId domain) {
        return platform.snapshot().members(domain).stream().map(People::member).toList();
    }

    @Override
    public Optional<Member> find(DomainId domain, UUID player) {
        return Optional.ofNullable(platform.snapshot().member(domain, player)).map(People::member);
    }

    @Override
    public boolean isMember(UUID player, DomainId domain) { return platform.snapshot().member(domain, player) != null; }

    @Override
    public Optional<Relation> relation(DomainId domain, UUID player) {
        var snapshot = platform.snapshot();
        var record = snapshot.record(domain);
        if (record == null) {
            return Optional.empty();
        }
        var member = record.resident(player);
        return Optional.of(new Relation(record.domain().owner().equals(player), record.rental() != null && player.equals(record.rental().tenant()),
                member != null, member != null && member.manager(),
                cn.chlchun.yiyundomain.core.permission.Role.of(snapshot, record.domain(), player).name()));
    }

    @Override
    public CompletionStage<Result<UUID, List<Failure>>> request(UUID player, DomainId domain, String message) {
        return platform.services().mail().join(actor(player), domain, message)
                .thenApply(result -> result.map(DomainRequest::id)).minimalCompletionStage();
    }

    @Override
    public Optional<Request> requestById(UUID request) {
        return Optional.ofNullable(platform.writer().mailbox().request(request)).map(People::describe);
    }

    static Request describe(DomainRequest request) {
        return new Request(request.id(), RequestKind.valueOf(request.kind().name()), request.domain(), request.requester(),
                Optional.ofNullable(request.target()), Optional.ofNullable(request.flag()), request.message(),
                RequestStatus.valueOf(request.status().name()), request.createdAt(), request.expiresAt(),
                Optional.ofNullable(request.resolvedBy()), Optional.ofNullable(request.resolvedAt()));
    }

    @Override
    public List<Request> pending(DomainId domain) {
        return platform.writer().mailbox().requests().stream().filter(request -> request.isPending() && request.domain().equals(domain))
                .sorted(Comparator.comparing(DomainRequest::createdAt).thenComparing(DomainRequest::id)).map(People::describe).toList();
    }

    @Override
    public CompletionStage<Result<UUID, List<Failure>>> requestPermission(UUID actor, DomainId domain, FlagKey flag) {
        return platform.services().mail().permission(actor(actor), domain, flag)
                .thenApply(result -> result.map(DomainRequest::id)).minimalCompletionStage();
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> withdraw(UUID actor, UUID request) {
        return Modifications.view(platform.services().mail().withdraw(actor(actor), request));
    }

    @Override
    public CompletionStage<Result<UUID, List<Failure>>> invite(UUID actor, DomainId domain, UUID player) {
        var found = platform.snapshot().domain(domain);
        if (found == null) {
            return CompletableFuture.completedStage(Result.err(List.of(new Failure.NotFound(domain))));
        }
        return platform.services().mail().invite(actor(actor), domain, player, platform.limits(found))
                .thenApply(result -> result.map(DomainRequest::id)).minimalCompletionStage();
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> resolve(UUID actor, UUID request, boolean approve) {
        var service = platform.services().mail();
        if (!approve) {
            return Modifications.view(service.deny(actor(actor), request));
        }
        var pending = service.mailbox().request(request);
        var domain = pending == null ? null : platform.snapshot().domain(pending.domain());
        if (domain == null) {
            return CompletableFuture.completedStage(Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.request_closed"))));
        }
        return Modifications.view(service.approve(actor(actor), request, null, false, platform.limits(domain)));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> manager(UUID actor, DomainId domain, UUID member, boolean manager) {
        return Modifications.view(platform.service().setMemberManager(actor(actor), domain, member, manager));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> assign(UUID actor, DomainId domain, UUID member, String role) {
        return Modifications.view(platform.service().setMemberRole(actor(actor), domain, member, new RoleId(role)));
    }

    static Role role(MemberRole role) { return new Role(role.id().value(), role.name(), role.icon(), role.rules().values()); }
    private static List<Role> roles(RoleBook book) { return book.roles().stream().map(People::role).toList(); }

    private static CompletionStage<Result<List<Role>, List<Failure>>> book(CompletableFuture<Result<RoleBook, List<Failure>>> stage) {
        return stage.thenApply(result -> result.map(People::roles)).minimalCompletionStage();
    }

    @Override
    public List<Role> list(UUID owner) { return roles(platform.snapshot().roles(owner)); }

    @Override
    public CompletionStage<Result<Role, List<Failure>>> create(UUID owner, UUID world, String name, String icon) {
        return platform.services().roles().create(actor(owner), name, icon, RuleSet.EMPTY, platform.limits(owner, world).maxRoles())
                .thenApply(result -> result.map(People::role)).minimalCompletionStage();
    }

    @Override
    public CompletionStage<Result<List<Role>, List<Failure>>> rename(UUID owner, String role, String name) {
        return book(platform.services().roles().rename(actor(owner), new RoleId(role), name));
    }

    @Override
    public CompletionStage<Result<List<Role>, List<Failure>>> icon(UUID owner, String role, String icon) {
        return book(platform.services().roles().setIcon(actor(owner), new RoleId(role), icon));
    }

    @Override
    public CompletionStage<Result<List<Role>, List<Failure>>> setRule(UUID owner, String role, FlagKey flag, TriState value) {
        return book(platform.services().roles().setRules(actor(owner), new RoleId(role), List.of(flag), value));
    }

    @Override
    public CompletionStage<Result<List<Role>, List<Failure>>> delete(UUID owner, String role) {
        return book(platform.services().roles().delete(actor(owner), new RoleId(role)));
    }

    @Override
    public CompletionStage<Result<List<Role>, List<Failure>>> newcomer(UUID owner, String role) {
        return book(platform.services().roles().setNewcomer(actor(owner), new RoleId(role)));
    }
}
