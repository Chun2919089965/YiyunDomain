/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.economy.Treasury;
import cn.chlchun.yiyundomain.core.edit.EditLimit;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.FaceLimits;
import cn.chlchun.yiyundomain.core.edit.FaceStop;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 草稿能推到哪里、要多少钱、现在有什么问题。都是按当前快照算的预览，提交时写线程会再检查一次。
final class EditRules {

    private final YiyunDomainPlatform platform;

    EditRules(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    LimitProfile limits(Player player) {
        return platform.sessions().actor(player).skips("limit") ? LimitProfile.UNLIMITED : platform.limits(player);
    }

    LimitProfile limits(Player player, @Nullable Domain domain) {
        return platform.editor().resizeActor(player, domain).skips("limit") ? LimitProfile.UNLIMITED
                : domain == null || domain.owner().equals(player.getUniqueId()) ? platform.limits(player) : platform.limits(domain);
    }

    @Nullable World world(EditSession session) {
        return platform.plugin().getServer().getWorld(session.world());
    }

    @Nullable Domain domain(EditSession session) {
        return session.domain() == null ? null : platform.snapshot().domain(session.domain());
    }

    @Nullable FaceLimits faces(Player player, EditSession session) {
        World world = world(session);
        if (world == null) {
            return null;
        }
        DomainSnapshot snapshot = platform.snapshot();
        var state = platform.sessions().of(player).editor();
        var work = state.regions();
        if (work != null && state.requested == null && session.domain() == null) {
            Domain edited = work.domain() == null ? null : snapshot.domain(work.domain());
            if (work.domain() != null && edited == null) { return null; }
            FaceLimits faces = edited == null ? selecting(player, world, session.draft())
                    : FaceLimits.of(snapshot, edited, limits(player, edited), Editor.height(world));
            var checks = new ArrayList<EditLimit>();
            if (edited == null) { checks.addAll(extra(player, session.world(), null)); }
            if (work.resizing() != null) {
                checks.add(proposed -> work.overlapsAnother(proposed)
                        ? new FaceStop.Constraint("yiyundomain", "yiyundomain.ui.regions.invalid") : null);
            }
            return faces.with(checks);
        }
        if (state.isRegion(session)) {
            Domain owner = state.requested.regionOwner();
            return FaceLimits.of(snapshot, owner, limits(player), Editor.height(world)).with(List.of(proposed ->
                    platform.service().rules().safe(proposed, owner.depth()) ? null
                            : new FaceStop.Constraint("yiyundomain", "yiyundomain.failure.unsafe_selection")));
        }
        if (session.domain() == null) {
            return selecting(player, world, session.draft()).with(extra(player, session.world(), null));
        }
        Domain domain = snapshot.domain(session.domain());
        return domain == null ? null : FaceLimits.of(snapshot, domain, limits(player, domain), Editor.height(world)).with(extra(player, session.world(), domain));
    }

    private FaceLimits selecting(Player player, World world, Cuboid area) {
        var state = platform.sessions().of(player).editor();
        Domain parent = parent(player, world, area);
        boolean flat = state.regions() != null ? state.regions().shape().flat()
                : state.requested != null && state.requested.regionOwner() != null ? state.requested.regionOwner().isFlat()
                : platform.service().mode(world.getUID()) == ClaimMode.FLAT && (parent == null || parent.isFlat());
        return new FaceLimits(platform.snapshot(), world.getUID(), player.getUniqueId(), null, parent,
                limits(player), Editor.height(world), flat, List.of());
    }

    boolean canSelect(EditorState state, UUID world) {
        if (state.floorParent != null) { return false; }
        if (state.regions != null) { return state.regions.operation() != null && state.regions.world().equals(world); }
        if (state.binding == null || state.binding.id() == null) { return true; }
        Domain parent = platform.snapshot().domain(state.binding.id());
        return parent != null && parent.world().equals(world);
    }

    @Nullable Domain parent(Player player, World world, Cuboid area) {
        DomainSnapshot snapshot = platform.snapshot();
        var state = platform.sessions().of(player).editor();
        var binding = state.requested == null ? state.binding() : null;
        return binding == null ? DomainService.enclosing(snapshot, world.getUID(), area)
                : binding.id() == null ? null : snapshot.domain(binding.id());
    }

    Cuboid around(Player player, World world, Cuboid area) {
        var tool = platform.settings().main().claim().around();
        return selecting(player, world, area).around(area, tool.below(), tool.above());
    }

    /// 圈地时的高度，见 [FaceLimits#column]。绕过限制的管理员也不会圈出只有一格高的地。
    ///
    /// @param area 点到的方块围成的范围
    Cuboid column(Player player, World world, Cuboid area) {
        var faces = selecting(player, world, area);
        return faces.flat() ? area.withHeight(faces.height().minY(), faces.height().maxY())
                : faces.column(ClaimMode.CUBOID, area, platform.limits(player).sizeY().min());
    }

    /// 余额能支付的范围和附属插件的约束，推到这里也会停住。
    private List<EditLimit> extra(Player player, UUID world, @Nullable Domain domain) {
        List<EditLimit> limits = new ArrayList<>(platform.extensions().limits(domain));
        var rules = platform.service().rules();
        limits.add(proposed -> rules.safe(proposed, domain == null ? 0 : domain.depth()) ? null
                : new FaceStop.Constraint("yiyundomain", "yiyundomain.failure.unsafe_selection"));
        Treasury treasury = platform.writer().treasury();
        if (!treasury.available() || platform.editor().resizeActor(player, domain).skips("economy")
                || platform.service().prices().isFree()) {
            return limits;
        }
        BigDecimal balance = treasury.balance(player.getUniqueId());
        limits.add(proposed -> {
            BigDecimal price = price(player, world, domain, proposed);
            return price.compareTo(balance) > 0 ? new FaceStop.Balance(price, balance) : null;
        });
        return limits;
    }

    /// 选区是总价，已有领地是差价（负数为退款）。绕过限制的管理员不收也不退。
    BigDecimal price(Player player, UUID world, @Nullable Domain domain, Cuboid bounds) {
        Actor actor = platform.editor().resizeActor(player, domain);
        var snapshot = platform.snapshot();
        if (domain != null) { return platform.service().resizePrice(snapshot, actor, domain, bounds); }
        if (actor.skips("economy")) { return BigDecimal.ZERO; }
        var parent = snapshot.strictlyEnclosing(world, platform.service().selection(snapshot, world, bounds));
        return platform.service().createPrice(snapshot, parent == null ? player.getUniqueId() : parent.owner(), world, bounds).amount();
    }

    /// 现在提交会遇到的问题。
    List<Failure> check(Player player, World world, @Nullable Domain domain, Cuboid bounds) {
        Actor actor = platform.editor().resizeActor(player, domain);
        var snapshot = platform.snapshot();
        if (domain != null) { return platform.service().checkResize(snapshot, actor, domain, bounds, limits(player, domain), Editor.height(world)); }
        var parent = platform.service().rules().safe(bounds, 0)
                ? snapshot.strictlyEnclosing(world.getUID(), platform.service().selection(snapshot, world.getUID(), bounds)) : null;
        return platform.service().checkCreate(snapshot, actor, player.getName(), parent == null ? player.getUniqueId() : parent.owner(),
                world.getUID(), bounds, limits(player, parent), Editor.height(world));
    }

    /// 范围本身的问题。名称是创建时才填的，不算。
    List<Failure> problems(Player player, World world, @Nullable Domain domain, Cuboid bounds) {
        return check(player, world, domain, bounds).stream()
                .filter(failure -> !(failure instanceof Failure.NameInvalid) && !(failure instanceof Failure.NameTaken)).toList();
    }

    /// 和其他领地重叠的部分。
    List<Cuboid> overlaps(List<Failure> problems, Cuboid draft) {
        List<Cuboid> overlaps = new ArrayList<>();
        for (Failure failure : problems) {
            if (failure instanceof Failure.Overlap(List<DomainId> ids)) {
                for (DomainId id : ids) {
                    Domain other = platform.snapshot().domain(id);
                    if (other == null) { continue; }
                    for (var part : other.shape().regions()) {
                        Cuboid common = DomainSnapshot.indexBounds(other.shape(), part.bounds()).intersection(draft);
                        if (common != null) { overlaps.add(common); }
                    }
                }
            }
        }
        return overlaps;
    }
}
