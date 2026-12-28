/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.edit;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.model.Domain;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/// 一次选区或扩缩编辑。新建选区没有原边界，编辑已有领地时保留原范围和版本用于提交校验。
///
/// 只在玩家所在的线程上使用，不是线程安全的。撤销历史只在内存里。
public final class EditSession {

    private static final int MAX_HISTORY = 100;
    /// "扩到最大"时单个方向最多扩展的格数，防止没有限额的管理员得到无限大的范围。
    private static final int MAX_FIT = 512;

    private final UUID world;
    private final @Nullable DomainId domain;
    private long baseVersion;
    private @Nullable Cuboid original;
    private Cuboid draft;
    private Corners corners;
    private final Deque<Step> undo = new ArrayDeque<>();
    private final Deque<Step> redo = new ArrayDeque<>();
    private boolean grouping;
    private @Nullable Step firstChange;
    private boolean resumed;

    private record Step(Cuboid draft, Corners corners) {
    }

    public final class Checkpoint {
        private final Step start = new Step(draft, corners);
        private final List<Step> past = List.copyOf(undo);
        private final List<Step> future = List.copyOf(redo);

        private Checkpoint() {}

        public boolean changed() { return !start.draft().equals(draft); }

        public void restore() {
            draft = start.draft();
            corners = start.corners();
            undo.clear();
            undo.addAll(past);
            redo.clear();
            redo.addAll(future);
        }
    }

    public Checkpoint checkpoint() { return new Checkpoint(); }

    /// 圈地时点到的两个角。水平方向上它们跟着草稿走，只需要记住各在哪一侧。
    ///
    /// @param west    第一个角在西侧；第二个角总在它的对面
    /// @param north   第一个角在北侧
    /// @param firstY  第一个角点到的高度
    /// @param secondY 第二个角点到的高度
    /// @param minY    按点到的高度定出来的底面。草稿的底面、顶面还是它们时，说明玩家没有自己调过高度
    /// @param maxY    按点到的高度定出来的顶面
    private record Corners(boolean west, boolean north, int firstY, int secondY, int minY, int maxY) {
    }

    /// 由点到的两个方块围成的范围，决定底面和顶面在哪里。
    @FunctionalInterface
    public interface Column {
        /// @return 水平范围不变，只改变高度
        Cuboid of(Cuboid clicked);
    }

    private EditSession(UUID world, @Nullable DomainId domain, long baseVersion, @Nullable Cuboid original,
                        Cuboid draft) {
        this.world = world;
        this.domain = domain;
        this.baseVersion = baseVersion;
        this.original = original;
        this.draft = draft;
        // 不是点出来的（命令、以自己为中心、恢复的草稿），高度当作自己调过的。
        this.corners = new Corners(true, true, draft.minY(), draft.maxY(), Integer.MAX_VALUE, Integer.MIN_VALUE);
    }

    /// 新建领地的选区。
    public static EditSession selection(UUID world, Cuboid draft) {
        return new EditSession(world, null, 0, null, draft);
    }

    /// 编辑已有领地。
    public static EditSession of(Domain domain) {
        return new EditSession(domain.world(), domain.id(), domain.version(), domain.bounds(), domain.bounds());
    }

    /// 从保存的草稿恢复。`baseVersion` 与领地当前版本不同时，由 [#isStale] 报告。
    public static EditSession resume(Domain domain, Cuboid draft, long baseVersion) {
        EditSession session = new EditSession(domain.world(), domain.id(), baseVersion, domain.bounds(), draft);
        session.resumed = true;
        return session;
    }

    public UUID world() {
        return world;
    }

    /// 正在编辑的领地；新建选区时为空。
    public @Nullable DomainId domain() {
        return domain;
    }

    public long baseVersion() {
        return baseVersion;
    }

    public @Nullable Cuboid original() {
        return original;
    }

    public Cuboid draft() {
        return draft;
    }

    /// 是否从保存的草稿恢复、还没有在当前边界上确认过。保存的草稿没有当时的原边界，只有版本号。
    public boolean isResumed() {
        return resumed;
    }

    public boolean isChanged() {
        return !draft.equals(original);
    }

    /// 编辑期间领地是否被别人改过。
    public boolean isStale(Domain current) {
        return domain != null && current.version() != baseVersion;
    }

    /// 玩家确认在新的边界上继续编辑：保留草稿，更新对照的原边界和版本号。
    public void rebase(Domain current) {
        if (!current.id().equals(domain)) {
            throw new IllegalArgumentException("不是正在编辑的领地: " + current.id());
        }
        original = current.bounds();
        baseVersion = current.version();
        resumed = false;
    }

    /// 直接设置草稿（选点、精确输入），可以撤销。
    public void set(Cuboid bounds) {
        if (!bounds.equals(draft)) {
            record(new Step(draft, corners));
            draft = bounds;
        }
    }

    /// 推拉一个面，正数向外。碰到限制就停住。
    ///
    /// @return 停住的原因；完整推到位时为空
    public @Nullable FaceStop push(Face face, int outwardDelta, FaceLimits limits) {
        return moveTo(face, draft.coordinate(face) + face.direction() * outwardDelta, limits);
    }

    /// 把一个面移到指定坐标，碰到限制就停住。
    public @Nullable FaceStop moveTo(Face face, int coordinate, FaceLimits limits) {
        FaceLimits.Reach reach = limits.reach(draft, face, coordinate);
        set(draft.withFace(face, reach.coordinate()));
        return reach.stop();
    }

    /// 用两个角圈一块地。
    public static EditSession corners(UUID world, int firstX, int firstY, int firstZ, int secondX, int secondY, int secondZ, Column column) {
        Cuboid box = column.of(Cuboid.ofCorners(firstX, firstY, firstZ, secondX, secondY, secondZ));
        EditSession session = selection(world, box);
        session.corners = new Corners(firstX <= secondX, firstZ <= secondZ, firstY, secondY, box.minY(), box.maxY());
        return session;
    }

    /// 重新点一个角：另一个角不动。两个角可以互相越过。
    ///
    /// 玩家自己调过高度之后，重新点角不会把高度改回去，只保证点到的方块在里面。
    ///
    /// @param first 第一个角；否则是第二个角
    public void corner(boolean first, int x, int y, int z, Column column) {
        int otherX = corners.west() == first ? draft.maxX() : draft.minX();
        int otherZ = corners.north() == first ? draft.maxZ() : draft.minZ();
        int otherY = first ? corners.secondY() : corners.firstY();
        Cuboid moved = Cuboid.ofCorners(x, y, z, otherX, otherY, otherZ);
        boolean automatic = draft.minY() == corners.minY() && draft.maxY() == corners.maxY();
        moved = automatic ? column.of(moved) : new Cuboid(moved.minX(), Math.min(y, draft.minY()), moved.minZ(),
                moved.maxX(), Math.max(y, draft.maxY()), moved.maxZ());
        Step before = new Step(draft, corners);
        corners = new Corners(first ? x <= otherX : otherX <= x, first ? z <= otherZ : otherZ <= z, first ? y : corners.firstY(),
                first ? corners.secondY() : y, automatic ? moved.minY() : corners.minY(), automatic ? moved.maxY() : corners.maxY());
        if (!moved.equals(draft)) {
            draft = moved;
            record(before);
        }
    }

    /// 扩到最大：各方向均匀扩展，直到碰到限制。
    public void fit(FaceLimits limits) {
        Cuboid start = draft;
        Cuboid box = draft;
        // 先大步再小步；每一步只在完整走完时才采用，这样各个方向保持均匀，最后逐格补齐。
        for (int step = 64; step >= 1; step /= 4) {
            boolean moved = true;
            while (moved) {
                moved = false;
                for (Face face : Face.values()) {
                    if (limits.flat() && (face == Face.UP || face == Face.DOWN)) { continue; }
                    int target = box.coordinate(face) + face.direction() * step;
                    boolean tooFar = Math.abs((long) target - start.coordinate(face)) > MAX_FIT;
                    if (!tooFar && limits.reach(box, face, target).stop() == null) {
                        box = box.withFace(face, target);
                        moved = true;
                    }
                }
            }
        }
        set(box);
    }

    // ———————————————————————— 撤销 ————————————————————————

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() { return !redo.isEmpty(); }

    public <T> T step(Supplier<T> change) {
        if (grouping) { return change.get(); }
        grouping = true;
        try {
            return change.get();
        } finally {
            grouping = false;
            Step before = firstChange;
            firstChange = null;
            if (before != null && !before.equals(new Step(draft, corners))) { record(before); }
        }
    }

    /// 退回上一步。
    ///
    /// @return 没有可以撤销的操作时为 `false`
    public boolean undo() {
        return move(undo, redo);
    }

    public boolean redo() { return move(redo, undo); }

    private boolean move(Deque<Step> from, Deque<Step> to) {
        Step previous = from.poll();
        if (previous == null) {
            return false;
        }
        to.push(new Step(draft, corners));
        draft = previous.draft();
        corners = previous.corners();
        return true;
    }

    private void record(Step previous) {
        if (grouping) {
            if (firstChange == null) { firstChange = previous; }
            return;
        }
        redo.clear();
        undo.push(previous);
        if (undo.size() > MAX_HISTORY) {
            undo.removeLast();
        }
    }
}
