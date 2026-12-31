/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.FaceLimits;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.border.Outline;
import cn.chlchun.yiyundomain.paper.border.Paint;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 圈地和调整范围时看到的东西：实线、尺寸、动作栏里的价格和下一步。只有操作的人自己看得到。
final class EditorView {

    private static final long REFRESH_MILLIS = 1000;
    private static final Object SURROUNDINGS = new Object();
    private static final long BYPASS_REMINDER_MILLIS = 2000;
    /// 比这更远的极限位置不画虚线。
    private static final int MAX_LIMIT_DISTANCE = 256;
    /// 不在里面时，离子领地多近才画出来。
    private static final int SUBDOMAIN_DISTANCE = 24;

    private final YiyunDomainPlatform platform;
    private final EditRules rules;

    EditorView(YiyunDomainPlatform platform, EditRules rules) {
        this.platform = platform;
        this.rules = rules;
    }

    /// 决定要不要重画的全部输入。跳起来、原地转头不会变。
    ///
    /// @param basis 玩家的大致位置和附近的地面
    private record Rendering(Object basis, @Nullable EditSession session, @Nullable Cuboid draft, @Nullable Face pointed, boolean sneaking) {
        @Override
        public boolean equals(@Nullable Object other) {
            // 会话按引用比较：它的内容会变，变化体现在草稿上。
            return other instanceof Rendering v && v.session == session && Objects.equals(v.draft, draft) && v.pointed == pointed
                    && v.sneaking == sneaking && v.basis.equals(basis);
        }

        @Override
        public int hashCode() {
            return Objects.hash(basis, draft, pointed);
        }
    }

    /// 每 2 tick 一次。
    void tick(Player player, PlayerSession session) {
        EditorState state = session.editor();
        boolean holding = platform.wand().isHeldBy(player, session);
        if (session.bypass() && !holding && session.tryUse("bypass-reminder", BYPASS_REMINDER_MILLIS)) {
            platform.messages().actionBar(player, text("bypass.reminder"));
        }
        // 圈地和调整范围时自己画线；平时只有主动点开的边界才有实线。
        boolean editing = holding || state.isVisible();
        if (!platform.borders().tick(player, session, editing)) {
            return;
        }
        try {
            render(player, session, state, holding, editing);
        } finally {
            platform.borders().finish(player, session);
        }
    }

    private void render(Player player, PlayerSession session, EditorState state, boolean holding, boolean editing) {
        if (!editing) {
            state.rendered = null;
            state.elements = List.of();
            session.overlay().show(platform.borders().lines(player, session));
            return;
        }
        EditSession active = state.active();
        if (active != null && !active.world().equals(player.getWorld().getUID())) {
            active = null;
        }
        Cuboid draft = active != null ? active.draft() : holding ? preview(player, state) : null;
        if (state.floorParent != null || state.previewing() || state.edit == null && state.requested == null && (state.regions != null || state.binding != null)) {
            workspace(player, session, state, state.floorParent == null && !state.previewing() ? draft : null, holding);
            return;
        }
        if (draft == null) {
            if (state.rendered != SURROUNDINGS) {
                state.status = text("wand.hint.start");
                state.statusAt = 0;
                state.rendered = SURROUNDINGS;
            }
            state.elements = platform.borders().surroundings(player, session, SUBDOMAIN_DISTANCE);
            if (holding) {
                say(player, state);
            }
            session.overlay().show(state.elements);
            return;
        }
        boolean sneaking = holding && player.isSneaking();
        Face pointed = active != null && holding && (sneaking || active.domain() != null)
                ? Pointer.gripped(player, state, active, System.currentTimeMillis(), state.flat(platform.service())) : null;
        Rendering view = new Rendering(platform.borders().outlineBasis(player, session), active, draft, pointed, sneaking);
        boolean animate = active != null && state.rendered instanceof Rendering previous && previous.session() == active
                && !draft.equals(previous.draft()) && previous.basis().equals(view.basis());
        if (!view.equals(state.rendered) || System.currentTimeMillis() >= state.labelsExpireAt) {
            state.labelsExpireAt = Long.MAX_VALUE;
            state.rendered = view;
            List<Overlay.Element> elements = new ArrayList<>();
            Component before = state.status;
            state.status = draw(player, session, view, elements);
            state.elements = elements;
            if (!before.equals(state.status)) {
                state.statusAt = 0;
            }
        }
        if (holding) {
            say(player, state);
        }
        // 内容没变时展示实体不会重发，粒子会按需要补发。
        session.overlay().show(state.elements, animate);
    }

    private record Preview(Object basis, @Nullable EditSession session, @Nullable DomainShape shape, RegionDraft.@Nullable Operation operation,
                           @Nullable Cuboid cursor, @Nullable Face face, @Nullable Domain floorParent, int focus, boolean picking,
                           boolean locked, Preferences.Labels labels) {}

    private void workspace(Player player, PlayerSession session, EditorState state, @Nullable Cuboid cursor, boolean holding) {
        RegionDraft work = state.visibleRegions();
        Face face = holding && cursor != null && state.selection != null && player.isSneaking()
                ? Pointer.gripped(player, state, state.selection, System.currentTimeMillis(), state.flat(platform.service())) : null;
        int focus = state.lockedRegion();
        if (work != null && work.resizing() != null) {
            focus = work.resizing().id();
        } else if (focus == 0 && work != null && holding && work.operation() == null && work.world().equals(player.getWorld().getUID())
                && (state.previewing() || work.shape().regions().size() > 1)) {
            focus = Pointer.region(player, platform.settings().main().claim().tool().range(), work.shape());
        }
        var key = new Preview(platform.borders().outlineBasis(player, session), state.selection, work == null ? null : work.shape(),
                work == null ? null : work.operation(), cursor, face, state.floorParent, focus, state.previewing(),
                state.lockedRegion() != 0, session.preferences().labels());
        boolean animate = state.rendered instanceof Preview previous && previous.cursor() != null && cursor != null
                && !cursor.equals(previous.cursor()) && previous.basis().equals(key.basis()) && state.selection != null
                && previous.session() == state.selection && previous.operation() == key.operation();
        if (!key.equals(state.rendered)) {
            var elements = new ArrayList<Overlay.Element>();
            var outline = platform.borders().outline(player, session, elements);
            state.status = drawWorkspace(player, state, key, outline);
            state.elements = Outline.compact(elements);
            state.rendered = key;
            state.statusAt = 0;
        }
        if (holding) { say(player, state); }
        session.overlay().show(state.elements, animate);
    }

    private Component drawWorkspace(Player player, EditorState state, Preview view, Outline outline) {
        var snapshot = platform.snapshot();
        var world = player.getWorld();
        var work = state.visibleRegions();
        var binding = work == null ? state.binding() : work.parent();
        Domain edited = work == null || work.domain() == null ? null : snapshot.domain(work.domain());
        Domain parent = state.floorParent != null ? state.floorParent : binding != null && binding.id() != null ? snapshot.domain(binding.id())
                : edited == null || edited.parentId() == null ? null : snapshot.domain(edited.parentId());
        if (parent != null && !parent.world().equals(world.getUID()) || work != null && !work.world().equals(world.getUID())) {
            return text("network.on_site");
        }
        if (state.floorParent != null) {
            for (int index = 0; index < state.floors.size(); index++) {
                var floor = state.floors.get(index).domain();
                platform.borders().preview(outline, floor.shape(), index % 2 == 0 ? Paint.OWN : Paint.LIMIT, false);
                outline.name(floor.bounds(), Texts.domain(floor));
            }
            platform.borders().preview(outline, parent.shape(), Paint.JOINED, false);
            return text("wand.floors");
        }
        var cursor = view.cursor();
        DomainShape proposed = view.shape();
        var problems = new ArrayList<Failure>();
        var conflicts = new HashSet<Integer>();
        if (view.picking() && !state.previewCurrent(world.getUID(), snapshot)) { return text("ui.regions.stale"); }
        BigDecimal price = BigDecimal.ZERO;
        try {
            if (cursor != null) {
                if (!platform.service().rules().safe(cursor, 0)) { return text("ui.regions.invalid"); }
                proposed = work == null ? platform.service().selection(snapshot, world.getUID(), cursor)
                        : work.operation() == null ? work.shape() : work.preview(cursor);
            }
            if (proposed != null && !view.picking()) {
                var actor = platform.editor().resizeActor(player, edited);
                var service = platform.service();
                if (work != null && work.domain() != null) {
                    if (edited == null || edited.version() != work.version()) { return text("ui.regions.stale"); }
                    var check = service.assessResize(snapshot, actor, edited, proposed, rules.limits(player, edited), Editor.height(world));
                    problems.addAll(check.failures());
                    price = check.price();
                } else {
                    var invalid = DomainService.checkParent(snapshot, world.getUID(), proposed, binding);
                    if (invalid != null) { problems.add(invalid); }
                    var enclosing = snapshot.strictlyEnclosing(world.getUID(), proposed);
                    var check = service.assessCreate(snapshot, actor, "", enclosing == null ? player.getUniqueId() : enclosing.owner(),
                            world.getUID(), proposed, rules.limits(player, enclosing), Editor.height(world), true);
                    check.failures().stream().filter(issue -> !(issue instanceof Failure.NameInvalid || issue instanceof Failure.NameTaken)).forEach(problems::add);
                    price = check.price().amount();
                }
                for (var region : proposed.regions()) {
                    var box = region.bounds();
                    var frame = Outline.Frame.of(proposed);
                    if (parent != null && !parent.shape().covers(box)) {
                        conflicts.add(region.id());
                        parent.shape().uncovered(box).forEach(piece -> outline.whole(piece, Paint.BLOCKED, frame));
                    } else {
                        var overlaps = rules.overlaps(problems, box);
                        if (!overlaps.isEmpty()) { conflicts.add(region.id()); }
                        overlaps.forEach(piece -> outline.whole(piece, Paint.BLOCKED, frame));
                    }
                }
            }
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            if (cursor != null) { outline.whole(cursor, Paint.BLOCKED, Outline.Frame.BOX); }
            if (work != null) { platform.borders().preview(outline, work.shape(), Paint.OWN, true); }
            return text("ui.regions.invalid");
        }
        ResizeFeedback delta = null;
        if (cursor != null) {
            var frame = proposed != null && proposed.flat() ? Outline.Frame.LOOP : Outline.Frame.BOX;
            Cuboid original = work == null || work.resizing() == null ? null : work.resizing().bounds();
            delta = ResizeFeedback.between(original, cursor, frame == Outline.Frame.LOOP);
            if (delta != null) { delta.draw(outline); }
            if (work != null) {
                Paint paint = original != null ? Paint.LIMIT : view.operation() == RegionDraft.Operation.CUT ? Paint.OTHER : Paint.DRAFT;
                outline.whole(cursor, paint, frame);
            }
            if (view.face() != null) { outline.face(frame == Outline.Frame.LOOP ? cursor.withHeight(Integer.MIN_VALUE, Integer.MAX_VALUE) : cursor, view.face()); }
            outline.lengths(cursor, original, frame);
        }
        if (proposed != null) {
            if (view.focus() != 0 && view.operation() == null) {
                outline.domain(proposed.region(view.focus()).bounds(), Paint.CHILD, Outline.Frame.of(proposed));
            }
            platform.borders().preview(outline, proposed, Paint.OWN, true);
            if (work != null) {
                RegionHints.draw(player, platform.messages(), outline, platform.settings().borders(), view.labels(), proposed, view.focus(),
                        view.operation() == RegionDraft.Operation.RESIZE, view.locked(), conflicts);
            }
        }
        if (parent != null) {
            snapshot.children(parent.id()).stream().filter(child -> edited == null || !child.id().equals(edited.id()))
                    .filter(child -> child.state().isInWorld()).limit(platform.settings().borders().manual().maxDomains())
                    .forEach(child -> platform.borders().preview(outline, child.shape(), Paint.LIMIT, false));
            platform.borders().preview(outline, parent.shape(), Paint.JOINED, false);
        }
        if (!problems.isEmpty()) { return platform.failures(List.of(problems.getFirst())); }
        if (proposed == null) { return text("wand.hint.start"); }
        if (view.picking()) { return RegionHints.status(proposed, view.focus(), view.locked()); }
        if (delta != null) {
            Component cost = edited == null ? text("wand.status.price", arg("price", platform.money(price))) : cost(price);
            return delta.status().append(cost).append(Component.text(" · ")).append(text("wand.regions_adjust"));
        }
        return text(proposed.flat() ? "wand.regions_flat" : "wand.regions", arg("count", proposed.regions().size()), arg("area", proposed.footprintArea()),
                arg("volume", proposed.volume()), arg("price", platform.money(price)))
                .append(text(view.operation() == null ? "wand.regions_resume" : state.selection == null ? "wand.hint.start"
                        : view.operation() == RegionDraft.Operation.RESIZE ? "wand.regions_adjust"
                        : work != null && work.domain() != null ? "wand.regions_review" : "wand.regions_apply"));
    }

    private void say(Player player, EditorState state) {
        long now = System.currentTimeMillis();
        Component notice = state.notice();
        if (notice != null) {
            platform.messages().actionBar(player, notice);
            state.statusAt = 0;
        } else if (now - state.statusAt > REFRESH_MILLIS) {
            Component status = state.status;
            if (!state.previewing() && !state.isRequested(state.active())) {
                status = switch (state.undoAction()) {
                    case STEP, REGION_STEP -> status.append(text("wand.status.undo"));
                    case BACK -> status.append(text("wand.status.back"));
                    case CLEAR, EMPTY -> status;
                };
            }
            platform.messages().actionBar(player, status);
            state.statusAt = now;
        }
    }

    /// 只点了一个角：另一个角跟着准星走，高度也一样，点下去之前就能看到结果。
    private @Nullable Cuboid preview(Player player, EditorState state) {
        EditorState.Pending pending = state.pending;
        World world = player.getWorld();
        if (pending == null || !pending.corner().world().equals(world.getUID())) {
            return null;
        }
        Block block = Pointer.block(player, platform.settings().main().claim().tool().range());
        if (block != null) {
            state.aim = new EditorState.Corner(world.getUID(), block.getX(), block.getY(), block.getZ());
        }
        EditorState.Corner aim = state.aim == null ? pending.corner() : state.aim;
        return rules.column(player, world, pending.corner().to(aim));
    }

    /// 画出当前的状态。
    ///
    /// @return 动作栏里的说明
    private Component draw(Player player, PlayerSession session, Rendering view, List<Overlay.Element> out) {
        Outline outline = platform.borders().outline(player, session, out);
        DomainSnapshot snapshot = platform.snapshot();
        Cuboid draft = Objects.requireNonNull(view.draft());
        if (!platform.service().rules().safe(draft, 0)) { return text("failure.unsafe_selection"); }
        World world = player.getWorld();
        Domain edited = view.session() == null ? null : rules.domain(view.session());
        Cuboid original = view.session() == null ? null : view.session().original();
        List<Failure> problems = session.editor().isRegion(view.session()) ? List.of() : rules.problems(player, world, edited, draft);
        List<Cuboid> overlaps = rules.overlaps(problems, draft);
        Domain parent = edited == null ? DomainService.enclosing(snapshot, world.getUID(), draft)
                : edited.parentId() == null ? null : snapshot.domain(edited.parentId());
        boolean flat = view.session() == null ? platform.service().flatSelection(snapshot, world.getUID(), draft)
                : session.editor().flat(platform.service());
        Outline.Frame frame = flat ? Outline.Frame.LOOP : Outline.Frame.BOX;
        overlaps.forEach(overlap -> outline.whole(overlap, Paint.BLOCKED, frame));
        ResizeFeedback delta = ResizeFeedback.between(original, draft, flat);
        if (delta != null && (problems.isEmpty() || !overlaps.isEmpty())) { delta.draw(outline); }
        outline.whole(draft, !problems.isEmpty() && overlaps.isEmpty() ? Paint.BLOCKED : Paint.DRAFT, frame);
        // 里面的先画：父子领地共用的边只画里面那块。
        if (edited != null) {
            snapshot.children(edited.id()).forEach(child -> platform.borders().domain(player, child, outline));
        }
        if (delta != null) {
            outline.domain(original, Paint.DRAFT, frame);
        }
        List<Domain> neighbors = neighbors(snapshot, world, draft, edited, parent);
        neighbors.forEach(other -> platform.borders().domain(player, other, outline));
        if (parent != null) {
            platform.borders().domain(player, parent, outline);
        }
        if (view.pointed() != null && view.session() != null) {
            outline.face(flat ? draft.withHeight(Integer.MIN_VALUE, Integer.MAX_VALUE) : draft, view.pointed());
            limit(player, view.session(), draft, view.pointed(), outline);
        }
        outline.lengths(draft, original, frame);
        session.editor().labelsExpireAt = platform.borders().names(player, session, neighbors, outline);
        Component line = delta != null && edited != null && problems.isEmpty()
                ? delta.status().append(cost(rules.price(player, world.getUID(), edited, draft))).append(next(session.editor(), view))
                : status(player, session.editor(), view, world, edited, problems, flat, parent == null, snapshot);
        if (overlaps.size() == 1) {
            Cuboid common = overlaps.getFirst();
            line = line.append(text(flat ? "wand.status.overlap_area" : "wand.status.overlap_volume",
                    arg("count", flat ? common.area() : common.volume())));
        }
        return line;
    }

    private void limit(Player player, EditSession session, Cuboid draft, Face face, Outline outline) {
        FaceLimits limits = rules.faces(player, session);
        if (limits != null) {
            FaceLimits.Reach reach = limits.reach(draft, face, draft.coordinate(face) + face.direction() * MAX_LIMIT_DISTANCE);
            if (reach.stop() != null && reach.coordinate() != draft.coordinate(face)) {
                outline.limit(draft, face, reach.coordinate());
            }
        }
    }

    private List<Domain> neighbors(DomainSnapshot snapshot, World world, Cuboid draft, @Nullable Domain edited, @Nullable Domain parent) {
        BorderConfig.Manual visual = platform.settings().borders().manual();
        return snapshot.intersecting(world.getUID(), draft.expand(visual.viewDistance(), visual.viewDistance())).stream()
                .filter(other -> !other.equals(edited) && !other.equals(parent))
                // 只画同一层级的：邻居内部的子领地和自己的子领地不重复画。
                .filter(other -> Objects.equals(other.parentId(), parent == null ? null : parent.id()))
                .sorted(Comparator.comparingInt(other -> other.shape().horizontalGap(draft)))
                .limit(visual.maxDomains()).toList();
    }

    // ———————————————————————— 动作栏 ————————————————————————

    /// 大小和这一步能做什么；有问题时只说问题，价格在付得起时才显示。
    private Component status(Player player, EditorState state, Rendering view, World world, @Nullable Domain edited,
                             List<Failure> problems, boolean flat, boolean topLevel, DomainSnapshot snapshot) {
        Cuboid draft = Objects.requireNonNull(view.draft());
        Component line = text(flat ? "wand.status.flat" : "wand.status.size", arg("size", Texts.footprint(draft)), arg("height", draft.sizeY()),
                arg("from", draft.minY()), arg("to", draft.maxY()), arg("area", draft.area()), arg("volume", flat ? 0 : draft.volume()));
        if (!problems.isEmpty()) {
            return line.append(text("wand.status.problem", arg("reason", platform.failures(List.of(problems.getFirst())))));
        }
        if (state.isRegion(view.session())) { return line.append(next(state, view)); }
        return line.append(price(player, world, edited, draft, topLevel, snapshot)).append(next(state, view));
    }

    private static Component next(EditorState state, Rendering view) {
        if (view.session() == null) {
            return text(state.pending == null || state.pending.first() ? "wand.status.second" : "wand.status.first");
        }
        if (view.pointed() != null && view.sneaking()) {
            return text("wand.status.pointed", arg("face", text("face." + view.pointed().name().toLowerCase(Locale.ROOT))));
        }
        return text(view.session().domain() != null ? "wand.status.resize"
                : state.isRequested(view.session()) ? "wand.status.confirm" : "wand.status.create");
    }

    /// 价格或差价；没有收费时，用到最后一个名额才提醒。
    private Component price(Player player, World world, @Nullable Domain domain, Cuboid draft, boolean topLevel, DomainSnapshot snapshot) {
        BigDecimal price = rules.price(player, world.getUID(), domain, draft);
        Component cost = cost(price);
        if (domain != null || !topLevel) { return cost; }
        var slots = DomainRules.slots(snapshot, player.getUniqueId(), world.getUID(), rules.limits(player));
        if (slots.max() == Integer.MAX_VALUE || slots.max() < 0) { return cost; }
        return cost.append(slots.left() == 1 ? text("wand.status.last")
                : text("wand.status.slots", arg("count", Math.max(0, slots.left()))));
    }

    private Component cost(BigDecimal price) {
        return price.signum() == 0 ? Component.empty()
                : text(price.signum() < 0 ? "wand.status.refund" : "wand.status.price", arg("price", platform.money(price.abs())));
    }
}
