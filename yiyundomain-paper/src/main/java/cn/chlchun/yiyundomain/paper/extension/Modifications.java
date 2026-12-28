/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainActor;
import cn.chlchun.yiyundomain.api.DomainEdit;
import cn.chlchun.yiyundomain.api.DomainEditor;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.paper.AddonContext;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainAction;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.editor.Editor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.jspecify.annotations.Nullable;

/// [DomainEditor] 的实现：和命令、界面调用同一套服务。
final class Modifications implements DomainEditor {

    private final YiyunDomainPlatform platform;
    private final @Nullable AddonScope scope;

    Modifications(YiyunDomainPlatform platform) {
        this(platform, null);
    }

    Modifications(YiyunDomainPlatform platform, @Nullable AddonScope scope) {
        this.platform = platform;
        this.scope = scope;
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> mergeDomains(DomainActor actor, DomainView target, DomainView source) {
        Domain current = platform.snapshot().domain(target.id());
        var height = current == null ? null : platform.network().height(current);
        return height == null ? fail(new Failure.NotFound(target.id()))
                : view(platform.service().merge(actor(actor), new DomainAction.MergeDomains(
                        target.id(), target.version(), source.id(), source.version(), limits(target.id()), height)));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> separateDomain(DomainActor actor, DomainView base, int region, String name) {
        Domain current = platform.snapshot().domain(base.id());
        var height = current == null ? null : platform.network().height(current);
        return height == null ? fail(new Failure.NotFound(base.id()))
                : view(platform.service().separate(actor(actor), new DomainAction.SeparateDomain(
                        base.id(), base.version(), region, name, limits(base.id()), height)));
    }

    @Override
    public Limits regionLimits(UUID owner) {
        if (scope != null) { scope.requireActive(); }
        var policy = platform.service().rules().regionPolicy();
        return new Limits(policy.perDomain(), policy.perChild(), policy.perOwner(), Connectivity.valueOf(policy.connectivity().name()),
                policy.gap(), DomainRules.regionCount(platform.snapshot(), owner));
    }

    @Override
    public Preview preview(DomainActor actor, DomainView base, DomainShape proposed) {
        var snapshot = platform.snapshot();
        Domain current = snapshot.domain(base.id());
        var height = current == null ? null : platform.network().height(current);
        if (current == null || height == null || current.version() != base.version()) {
            Failure failure = current == null || height == null ? new Failure.NotFound(base.id())
                    : new Failure.Stale(base.id(), base.version(), current.version());
            return new Preview(base.id(), base.version(), proposed, BigDecimal.ZERO, List.of(failure));
        }
        var checked = platform.service().assessResize(snapshot, actor(actor), current, proposed, platform.limits(current), height);
        return new Preview(base.id(), base.version(), checked.shape(), checked.price(), checked.failures());
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> commit(DomainActor actor, Preview preview) {
        if (!preview.allowed()) { return CompletableFuture.completedStage(Result.err(preview.failures())); }
        Domain current = platform.snapshot().domain(preview.domain());
        var height = current == null ? null : platform.network().height(current);
        return height == null ? fail(new Failure.NotFound(preview.domain()))
                : view(platform.service().reshape(actor(actor), preview.domain(), preview.shape(), preview.version(),
                        limits(preview.domain()), height, preview.price()));
    }

    private Actor actor(DomainActor actor) {
        if (scope != null) { scope.requireActive(); }
        if (actor.bypassChecks() || actor.player() == null) {
            if (scope == null || !scope.has(AddonContext.Capability.ADMINISTER)) {
                throw new IllegalStateException("管理操作需要通过已授权附属的上下文执行");
            }
            return Actor.plugin(scope.name());
        }
        return Actor.player(actor.player(), actor.name());
    }

    static CompletionStage<Result<DomainView, List<Failure>>> view(CompletableFuture<Result<Domain, List<Failure>>> change) {
        // 不能让调用方直接完成或阻塞内部的 future。
        return change.<Result<DomainView, List<Failure>>>thenApply(result -> result.map(DomainView.class::cast)).minimalCompletionStage();
    }

    private static CompletionStage<Result<DomainView, List<Failure>>> fail(Failure failure) {
        return CompletableFuture.completedStage(Result.err(List.of(failure)));
    }

    private LimitProfile limits(DomainId id) {
        Domain domain = platform.snapshot().domain(id);
        return domain == null ? LimitProfile.UNLIMITED : platform.limits(domain);
    }

    @Override
    public DomainEdit edit(DomainActor actor, DomainId domain) {
        return new DomainEdit(patch -> view(platform.service().patch(actor(actor), domain, patch, limits(domain))));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> restore(DomainActor actor, DomainId id) {
        Domain domain = platform.snapshot().domain(id);
        WorldBounds height = domain == null ? null : platform.network().height(domain);
        return height == null ? fail(new Failure.NotFound(id)) : view(platform.service().restore(actor(actor), id, height));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> create(DomainActor actor, CreateRequest request) {
        return create(actor, request, null);
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> create(DomainActor actor, CreateRequest request, @Nullable BigDecimal expectedPrice) {
        Options options = request.options();
        if (!options.isDefault() && (scope == null || !scope.name().equals(options.plugin())
                || !options.chargePrice() && !scope.has(AddonContext.Capability.FREE_CREATION)
                || options.ignoreSizeLimit() && !scope.has(AddonContext.Capability.IGNORE_SIZE))) {
            return fail(new Failure.NoPermission(new DomainId(new UUID(0, 0)), true));
        }
        World world = Bukkit.getWorld(request.world());
        if (world == null) {
            throw new IllegalArgumentException("世界没有加载: " + request.world());
        }
        LimitProfile limits = platform.limits(request.owner(), request.world());
        return view(platform.service().create(actor(actor), request.name(), request.owner(), request.world(), request.shape(),
                RuleSet.EMPTY, options.ignoreSizeLimit() ? limits.withoutSize() : limits, Editor.height(world), options.chargePrice(), expectedPrice));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> resize(DomainActor actor, DomainId id, Cuboid bounds) {
        return resizeChecked(actor, id, bounds, null);
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> resize(DomainActor actor, DomainId id, Cuboid bounds, long expectedVersion) {
        return resizeChecked(actor, id, bounds, expectedVersion);
    }

    private CompletionStage<Result<DomainView, List<Failure>>> resizeChecked(DomainActor actor, DomainId id, Cuboid bounds,
                                                                            @Nullable Long expectedVersion) {
        Domain domain = platform.snapshot().domain(id);
        WorldBounds height = domain == null ? null : platform.network().height(domain);
        return height == null ? fail(new Failure.NotFound(id))
                : view(platform.service().resize(actor(actor), id, bounds, expectedVersion, limits(id), height));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> rename(DomainActor actor, DomainId id, String name) {
        return view(platform.service().rename(actor(actor), id, name));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> decorate(DomainActor actor, DomainId id, Decoration decoration) {
        return view(platform.service().decorate(actor(actor), id, null, decoration.displayName(), old -> new Appearance(
                decoration.icon(), decoration.description(), decoration.enterMessage(), decoration.leaveMessage(), old.map())));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> setInheritance(DomainActor actor, DomainId id, Inheritance inheritance) {
        return view(platform.service().setSettings(actor(actor), id, new DomainSettings(inheritance.members(), inheritance.rules())));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> delete(DomainActor actor, DomainId id) {
        return view(platform.service().delete(actor(actor), id));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> transfer(DomainActor actor, DomainId id, UUID owner, boolean keepMembers) {
        return view(platform.services().sales().assign(actor(actor), id, owner, keepMembers));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> setTeleport(DomainActor actor, DomainId id, @Nullable Spot spot) {
        return view(platform.service().setTeleport(actor(actor), id,
                spot == null ? null : new Position(spot.x(), spot.y(), spot.z(), spot.yaw(), spot.pitch())));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> setRule(DomainActor actor, DomainId id, Subject subject, FlagKey flag,
                                                                      TriState value) {
        return setRules(actor, id, subject, List.of(flag), value);
    }

    private static RuleSubject target(Subject subject) {
        return switch (subject) {
            case Subject.Guest _ -> new RuleSubject.Guest();
            case Subject.Environment _ -> new RuleSubject.Environment();
            case Subject.Member(UUID player) -> new RuleSubject.OfMember(player);
        };
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> setRules(DomainActor actor, DomainId id, Subject subject,
                                                                       List<FlagKey> flags, TriState value) {
        var targets = List.copyOf(flags);
        var table = platform.snapshot().flags();
        targets.forEach(table::requireId);
        return view(platform.service().setRules(actor(actor), id, target(subject), targets, value));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> replaceRules(DomainActor actor, DomainId id, Subject subject,
                                                                           Map<FlagKey, TriState> rules) {
        var replacement = RuleSet.of(Map.copyOf(rules));
        var table = platform.snapshot().flags();
        replacement.values().keySet().forEach(table::requireId);
        return view(platform.service().applyRules(actor(actor), id, target(subject), replacement));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> addMember(DomainActor actor, DomainId id, UUID player,
                                                                        @Nullable Instant expiresAt) {
        return view(platform.service().addMember(actor(actor), id, player, expiresAt, limits(id)));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> removeMember(DomainActor actor, DomainId id, UUID player) {
        return view(platform.service().removeMember(actor(actor), id, player));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> setFrozen(DomainActor actor, DomainId id, boolean frozen) {
        return view(frozen ? platform.service().freeze(actor(actor), id)
                : platform.service().unfreeze(actor(actor), id));
    }

    @Override
    public CompletionStage<Result<DomainView, List<Failure>>> archive(DomainActor actor, DomainId id) {
        return view(platform.service().archive(actor(actor), id));
    }
}
