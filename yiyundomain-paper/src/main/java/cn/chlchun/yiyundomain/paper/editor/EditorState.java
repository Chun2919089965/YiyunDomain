/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import cn.chlchun.yiyundomain.api.DomainPlayers.Selection;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.nms.Overlay;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 玩家的选区与编辑状态，属于 [cn.chlchun.yiyundomain.paper.session.PlayerSession]，只在玩家线程上使用。
///
/// 选区草稿和编辑草稿各最多一份；编辑已有领地时优先显示和调整编辑草稿。
public final class EditorState {

    /// 编辑期间的临时提示（停住的原因等）显示多久。
    private static final long NOTICE_MILLIS = 2500;
    /// 用命令编辑、手里没有圈地工具时，边界显示多久。
    private static final long COMMAND_VISIBLE_MILLIS = 30_000;

    record Corner(UUID world, int x, int y, int z) {
        Cuboid to(Corner other) {
            return Cuboid.ofCorners(x, y, z, other.x, other.y, other.z);
        }
    }

    /// 只点了一个角。
    ///
    /// @param first 是左键点的第一个角
    record Pending(Corner corner, boolean first) {
    }

    /// @param done 结束时调用一次：提交后的范围，没有提交时为空
    record Requested(EditSession session, Consumer<Optional<Cuboid>> done, @Nullable Domain regionOwner) {
        Requested(EditSession session, Consumer<Optional<Cuboid>> done) { this(session, done, null); }
    }

    /// 滚轮抓住的面。面被推走以后准星会滑出去，只要还在滚、视线没有明显转开，推的就还是它。
    record Grip(EditSession session, Face face, float yaw, float pitch) {

        private static final float STEADY = 10;

        boolean isSteady(float toYaw, float toPitch) {
            return Math.abs(Math.IEEEremainder(toYaw - yaw, 360)) < STEADY && Math.abs(toPitch - pitch) < STEADY;
        }
    }

    /// 离开页面时的样子。
    ///
    /// @param reopen 回到那个页面
    private record Left(@Nullable EditSession session, @Nullable Cuboid draft, @Nullable Pending pending,
                        @Nullable RegionDraft work, boolean kept, Runnable reopen) {
    }

    @Nullable EditSession selection;
    @Nullable RegionDraft regions;
    private record Preview(RegionDraft work, DomainShape shape, IntConsumer select) {}
    private @Nullable Preview preview;
    private int lockedRegion;

    public void previewRegions(RegionDraft work, IntConsumer select) {
        preview = new Preview(work, work.shape(), select);
        lockedRegion = 0;
        rendered = null;
    }

    boolean previewing() { return preview != null; }
    @Nullable RegionDraft visibleRegions() { return preview == null ? regions : preview.work(); }
    int lockedRegion() { return lockedRegion; }

    boolean previewCurrent(UUID world, DomainSnapshot snapshot) {
        if (preview == null) { return false; }
        RegionDraft work = preview.work();
        if (!work.world().equals(world) || work.shape() != preview.shape() || work.operation() != null) { return false; }
        if (work.domain() == null) { return regions == work; }
        Domain current = snapshot.domain(work.domain());
        return current != null && current.version() == work.version() && current.world().equals(world);
    }

    void pickRegion(int target, boolean lock) {
        if (preview == null || target == 0) { return; }
        if (lock) {
            lockedRegion = lockedRegion == 0 ? target : 0;
            rendered = null;
            noticeUntil = 0;
        } else if (left != null) {
            preview.select().accept(target);
            returnToPage();
        }
    }
    @Nullable Domain floorParent;
    List<DomainRecord> floors = List.of();

    public void previewFloors(Domain parent, DomainService.FloorQuote quote) {
        floorParent = parent;
        floors = quote.floors();
        rendered = null;
    }
    Draft.@Nullable Parent binding;
    boolean boundFlat;

    public @Nullable RegionDraft regions() { return regions; }
    public Draft.@Nullable Parent binding() { return regions == null ? binding : regions.parent(); }

    void discard() {
        regions = null;
        binding = null;
        returned();
        clearSelection();
        rendered = null;
    }
    @Nullable EditSession edit;
    @Nullable ResizeGrant authorizedResize;

    record ResizeGrant(DomainId domain, long version, @Nullable EditSession edit, @Nullable RegionDraft regions, long deadline) {
        boolean matches(EditorState state, @Nullable Domain current, long now) {
            return current != null && domain.equals(current.id()) && current.version() == version && now - deadline < 0
                    && (edit != null && edit == state.edit && edit.baseVersion() == version
                    || regions != null && regions == state.regions && regions.version() == version);
        }
    }
    @Nullable Pending pending;
    /// 只点了一个角时，准星最近指着的方块。指向天空时保持上一个。
    @Nullable Corner aim;
    /// 附属插件请求的编辑。
    @Nullable Requested requested;
    final Wheel wheel = new Wheel();
    /// 正在用滚轮推的面。
    @Nullable Grip grip;
    /// 从页面回到世界里的那一刻；打开了别的页面之后就没有了。
    private @Nullable Left left;
    /// 上次撤销的时刻：一直按着 Q 时不会退到头又马上打开页面。
    long lastUndo;
    /// 不拿圈地工具、用命令编辑时，草稿显示到这个时刻（毫秒）。
    private long visibleUntil;
    private @Nullable Selection lastSelection;
    /// 停住原因等临时提示，优先于常驻的动作栏内容。
    private @Nullable Component notice;
    private long noticeUntil;
    /// 上次处理按键的时刻：一次点击在客户端可能产生多个事件。
    long lastInput;
    /// 上次收到右键的时刻，用来认出一直按着的右键。
    long lastRight;
    /// 上次绘制时的状态，没有变化就不重新计算。
    @Nullable Object rendered;
    /// 正在显示的图形，和动作栏里的说明。
    List<Overlay.Element> elements = List.of();
    Component status = Component.empty();
    long statusAt;
    long labelsExpireAt = Long.MAX_VALUE;

    /// 正在调整的草稿：编辑优先，其次是选区。
    public @Nullable EditSession active() {
        return edit != null ? edit : selection;
    }

    boolean flat(DomainService service) {
        EditSession active = active();
        if (active == null) { return false; }
        if (regions != null) { return regions.shape().flat(); }
        if (isRegion(active)) { return requested.regionOwner().isFlat(); }
        if (active.domain() == null) { return service.flatSelection(service.snapshot(), active.world(), active.draft()); }
        Domain domain = service.snapshot().domain(active.domain());
        return domain != null && domain.isFlat();
    }

    public @Nullable Selection snapshot(boolean flat) {
        EditSession active = active();
        if (active == null) {
            return null;
        }
        if (lastSelection != null && lastSelection.flat() == flat && lastSelection.bounds().equals(active.draft()) && lastSelection.world().equals(active.world())
                && lastSelection.baseVersion() == active.baseVersion() && Objects.equals(lastSelection.domain().orElse(null), active.domain())) {
            return lastSelection;
        }
        return new Selection(active.world(), active.draft(), Optional.ofNullable(active.domain()), active.baseVersion(), flat);
    }

    void observeSelection(boolean flat, @Nullable BiConsumer<Optional<Selection>, Optional<Selection>> changed) {
        Selection previous = lastSelection;
        lastSelection = changed == null ? null : snapshot(flat);
        if (changed != null && previous != lastSelection) {
            changed.accept(Optional.ofNullable(previous), Optional.ofNullable(lastSelection));
        }
    }

    public @Nullable EditSession selection() {
        return selection;
    }

    public @Nullable EditSession edit() {
        return edit;
    }

    /// 附属插件请求的编辑已经结束或被别的编辑取代时，通知它。
    void finish(@Nullable Cuboid result) {
        Requested ended = requested;
        requested = null;
        if (ended != null) {
            ended.done().accept(Optional.ofNullable(result));
        }
    }

    /// 附属插件正在等待这个选区的结果，不能用它创建领地。
    boolean isRegion(@Nullable EditSession session) {
        return requested != null && requested.session() == session && requested.regionOwner() != null;
    }

    boolean isRequested(@Nullable EditSession session) {
        return requested != null && requested.session() == session;
    }

    /// 点了角、圈好了地或者正在调整，而且就在这个世界里。
    boolean isBusy(UUID world) {
        EditSession active = active();
        return active != null ? active.world().equals(world) : pending != null && pending.corner().world().equals(world);
    }

    /// 从页面回到世界里。
    ///
    /// @param reopen 回到那个页面；为空表示不是从页面来的
    void leave(@Nullable Runnable reopen) {
        EditSession active = active();
        left = reopen == null ? null : new Left(active, active == null ? null : active.draft(), pending, regions, false, reopen);
    }

    public void keep(Runnable reopen) {
        EditSession active = active();
        left = new Left(active, active == null ? null : active.draft(), pending, regions, true, reopen);
    }

    boolean resumeKept() {
        return left != null && left.kept() && left.work() == regions && left.session() == active() && returnToPage();
    }

    /// 打开了页面。
    public void returned() {
        left = null;
        preview = null;
        lockedRegion = 0;
        noticeUntil = 0;
        floorParent = null;
        floors = List.of();
    }

    /// 离开页面之后没有改动过，或者已经全部撤销了。
    boolean isAsLeft() {
        EditSession active = active();
        return left != null && left.session() == active && Objects.equals(left.draft(), active == null ? null : active.draft())
                && Objects.equals(left.pending(), pending);
    }

    /// 离开页面时调整的就是这一份。
    boolean isFromPage(EditSession session) {
        return left != null && left.session() == session;
    }

    enum UndoAction { STEP, REGION_STEP, BACK, CLEAR, EMPTY }

    UndoAction undoAction() {
        if (floorParent != null || previewing()) { return UndoAction.BACK; }
        if (left != null && left.kept() && left.work() == regions && isAsLeft()) { return UndoAction.BACK; }
        EditSession active = active();
        if (regions != null && active == null && pending == null && requested == null) {
            return regions.operation() == null && regions.canUndo() ? UndoAction.REGION_STEP : UndoAction.BACK;
        }
        if (isAsLeft()) { return UndoAction.BACK; }
        if (active != null && active.canUndo()) { return UndoAction.STEP; }
        if (active != null && isFromPage(active)) { return UndoAction.BACK; }
        if (isRequested(active)) { return UndoAction.EMPTY; }
        if (edit != null || pending == null && (binding != null || regions != null && regions.operation() == RegionDraft.Operation.RESIZE)) {
            return UndoAction.BACK;
        }
        return active == null && pending == null ? UndoAction.EMPTY : UndoAction.CLEAR;
    }

    /// 回到离开时的页面。
    ///
    /// @return 不是从页面来的，或者现在已经换了一份草稿时为 `false`
    boolean goBack() {
        Left from = left;
        if (from == null || from.session() != active() && (from.session() != null || edit != null)) {
            return false;
        }
        return returnToPage();
    }

    boolean returnToPage() {
        Left from = left;
        if (from == null) { return false; }
        left = null;
        from.reopen().run();
        return true;
    }

    void clearSelection() {
        selection = null;
        pending = null;
        aim = null;
        grip = null;
    }

    void finishRegion(@Nullable DomainShape proposed) {
        RegionDraft work = Objects.requireNonNull(regions);
        if (proposed == null) { work.stop(); } else { work.stage(proposed); }
        clearSelection();
        rendered = null;
    }

    /// 刚操作过：手里没有圈地工具也继续显示一会儿。
    void touch() {
        visibleUntil = System.currentTimeMillis() + COMMAND_VISIBLE_MILLIS;
    }

    boolean isVisible() {
        return System.currentTimeMillis() < visibleUntil && (active() != null || visibleRegions() != null || floorParent != null || binding != null);
    }

    void notice(Component message) {
        notice = message;
        noticeUntil = System.currentTimeMillis() + NOTICE_MILLIS;
    }

    @Nullable Component notice() {
        return System.currentTimeMillis() < noticeUntil ? notice : null;
    }

    /// 需要在下线后保留的草稿。
    public List<Draft> drafts() {
        List<Draft> drafts = new ArrayList<>(2);
        if (regions != null) { return regions.domain() == null ? List.of(regions.save()) : List.of(); }
        for (EditSession session : new EditSession[] {selection, edit}) {
            if (session != null && !isRequested(session)) {
                if (binding != null && session == selection) {
                    Cuboid box = session.draft();
                    if (box.sizeX() <= 0 || box.sizeY() <= 0 || box.sizeZ() <= 0 || box.area() > Long.MAX_VALUE / box.sizeY()) { continue; }
                    drafts.add(new Draft(session.world(), null, 0, session.draft(),
                            new Draft.Workspace(boundFlat ? DomainShape.flat(box) : DomainShape.of(box), binding)));
                    continue;
                }
                drafts.add(new Draft(session.world(), session.domain(), session.baseVersion(), session.draft()));
            }
        }
        return drafts;
    }
}
