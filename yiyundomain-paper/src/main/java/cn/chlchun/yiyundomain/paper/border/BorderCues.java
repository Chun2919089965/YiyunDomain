/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.bukkit.Location;
import org.jspecify.annotations.Nullable;

/// 一名玩家现在能看到哪些边界，各自还剩多久。时间按 [#advance] 的次数算，每次 [#STEP_TICKS] tick。
/// 只在玩家所在的线程上使用。
public final class BorderCues {

    static final int STEP_TICKS = 2;
    private static final int STEPS_PER_SECOND = 20 / STEP_TICKS;

    /// 光点从最近的地方向两边展开，结束时再收回来。每次 [#advance] 前进、后退多少格。
    private static final double UNFOLD = 3.2;
    private static final double FOLD = 1.6;

    /// 从什么时候显示到什么时候。
    private record Span(long start, long end) {
    }

    /// 自动提示的领地。
    private final Map<DomainId, Span> cues = new LinkedHashMap<>();
    /// 已经提示过、还没有走远的领地，不再提示。
    private final Set<DomainId> seen = new HashSet<>();
    /// 设置成一直显示时，附近的领地。
    private final Map<DomainId, Span> steady = new LinkedHashMap<>();
    /// 玩家从高处穿过、走近的领地，光点画在哪个高度；不在这里的贴着地面。那一刻定下来，不跟着玩家上下。
    private final Map<DomainId, Double> heights = new HashMap<>();
    /// 玩家主动点开的边界。
    private List<DomainId> shown = List.of();
    private @Nullable List<DomainId> visible = List.of();
    private @Nullable Map<DomainId, Double> levels = Map.of();
    private Span shownSpan = new Span(0, 0);
    private long clock;

    /// 玩家所在的那一格。只有它变了才是玩家自己走动。
    private record Cell(UUID world, int x, int y, int z) {
        static Cell of(Location at) {
            return new Cell(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
        }
    }

    private @Nullable Cell arrived;
    private @Nullable Location at;
    /// 上一次走动之前在哪里。
    private @Nullable Location came;
    private @Nullable Cell checked;

    /// 等着发送的一次性光点。
    private final ArrayDeque<Pending> pending = new ArrayDeque<>();
    enum Effect { CREATION, CROSSING, DENIED }
    private Effect effect = Effect.CREATION;
    final BorderBudget budget = new BorderBudget();
    final Location position = new Location(null, 0, 0, 0);
    long started;
    private volatile boolean active;
    private @Nullable UUID world;
    private @Nullable BorderConfig config;
    private boolean automatic;
    private boolean moved = true;
    private int sleeping;
    long tick;

    boolean idle(BorderConfig settings, boolean enabled) {
        if (config != settings || automatic != enabled || moved || active || !shown.isEmpty() || !pending.isEmpty() || !cues.isEmpty()) {
            return false;
        }
        return ++sleeping < STEPS_PER_SECOND;
    }

    void sync(UUID current, BorderConfig settings) {
        sleeping = 0;
        if (world != null && (!world.equals(current) || config != settings)) {
            reset();
            if (!world.equals(current)) {
                shown = List.of();
            }
        }
        world = current;
        config = settings;
    }

    void automatic(boolean enabled) {
        moved = false;
        if (!enabled && (automatic || !cues.isEmpty() || !steady.isEmpty())) {
            silence();
        }
        automatic = enabled;
    }

    void mute() {
        if (effect != Effect.CREATION) {
            pending.clear();
        }
    }

    public boolean active() {
        return active;
    }

    boolean begin(boolean editing) {
        boolean previous = active;
        boolean needed = editing || !shown.isEmpty() || !cues.isEmpty() || !steady.isEmpty() || !pending.isEmpty();
        if (previous != needed) {
            active = needed;
        }
        return previous || active;
    }

    record Pending(long at, Flow.Spark spark, Paint paint) {
    }

    /// 正在流动的光点，以及它们是按什么算出来的。
    List<Lane> lanes = List.of();
    final BorderScene scene = new BorderScene();
    @Nullable BorderScene surroundings;
    @Nullable Object surroundingsBasis;
    @Nullable Object basis;
    @Nullable WorldGround ground;
    @Nullable Projection plane;

    record Projection(BorderConfig.Scene scene, double x, double z, double footing, @Nullable GroundPath path,
                      Map<BorderLines.Edge, Double> widths, Object stamp) {
        Outline outline(List<Overlay.Element> out, double reach) {
            return new Outline(out, path, x, z, footing, reach, widths);
        }
    }

    /// 一次查看只取一次高度。跨过水平刷新距离时更新视点，不移动轮廓所在的平面。
    Projection plane(BorderConfig.Scene scene) {
        if (plane == null || plane.scene != scene) {
            plane = new Projection(scene, position.getX(), position.getZ(), position.getBlockY(), null, new HashMap<>(), new Object());
        } else if (Math.hypot(position.getX() - plane.x, position.getZ() - plane.z) > WorldGround.MOVED) {
            plane = new Projection(scene, position.getX(), position.getZ(), plane.footing, null, plane.widths, new Object());
        }
        return plane;
    }

    /// 已经展开到的那些。
    final BitSet running = new BitSet();
    List<Overlay.Element> geometry = List.of();
    @Nullable Object geometryBasis;

    void replace(List<Lane> next) {
        Set<Flow.Hop> previous = new HashSet<>();
        for (int index = running.nextSetBit(0); index >= 0; index = running.nextSetBit(index + 1)) {
            previous.add(lanes.get(index).hop());
        }
        running.clear();
        lanes = next;
        if (!previous.isEmpty()) {
            for (int index = 0; index < lanes.size(); index++) {
                if (previous.contains(lanes.get(index).hop())) {
                    running.set(index);
                }
            }
        }
    }
    /// 主动点开时画的实线，以及它们是按什么算出来的。
    List<Overlay.Element> lines = List.of();
    @Nullable Object linesBasis;

    /// @param paints   属于谁；两块领地共用时有两种
    /// @param distance 比最近的一段远多少
    record Lane(Flow.Hop hop, List<Paint> paints, Timing timing, double distance, double range, org.bukkit.@Nullable Color divider) {
    }

    static final class Timing {
        private final DomainId domain;
        private long frame = Long.MIN_VALUE;
        double front;
        int remaining;

        Timing(DomainId domain) {
            this.domain = domain;
        }

        void refresh(BorderCues cues) {
            if (frame != cues.clock) {
                front = cues.front(domain);
                remaining = cues.remaining(domain);
                frame = cues.clock;
            }
        }
    }

    long advance() {
        clock++;
        if (!cues.isEmpty() && cues.values().removeIf(span -> span.end() <= clock)) {
            visible = null;
        }
        if (!heights.isEmpty() && heights.keySet().removeIf(domain -> !cues.containsKey(domain) && !steady.containsKey(domain))) {
            levels = null;
        }
        if (!shown.isEmpty() && shownSpan.end() <= clock) {
            shown = List.of();
            visible = null;
        }
        return clock;
    }

    /// 玩家是不是走到了另一格。领地在脚下被创建、修改时为 `false`。
    public boolean walked(Location to) {
        if (at != null && at.getWorld() == to.getWorld() && at.getX() == to.getX() && at.getY() == to.getY() && at.getZ() == to.getZ()) {
            return false;
        }
        came = at;
        at = to.clone();
        Cell now = Cell.of(to);
        if (now.equals(arrived)) {
            return false;
        }
        arrived = now;
        moved = true;
        return true;
    }

    /// 刚才的走动从哪里穿过了这个范围。
    ///
    /// @return 传送过来的不知道从哪里穿过，为空
    @Nullable Crossing crossing(Cuboid bounds, boolean entering) {
        return came == null || at == null || !at.getWorld().equals(came.getWorld()) ? null
                : Crossing.between(bounds, new Crossing.Point(came.getX(), came.getY(), came.getZ()),
                        new Crossing.Point(at.getX(), at.getY(), at.getZ()), entering);
    }

    /// 光点画在哪个高度，见 [#heights]。
    ///
    /// @param height 为空表示贴着地面
    void level(DomainId domain, @Nullable Double height) {
        levels = null;
        if (height == null) {
            heights.remove(domain);
        } else {
            heights.put(domain, height);
        }
    }

    Map<DomainId, Double> heights() {
        if (levels == null) {
            levels = Map.copyOf(heights);
        }
        return levels;
    }

    /// 走动之后要不要重新看看附近。
    boolean shouldLook(Location at) {
        if (checked != null && checked.x == at.getBlockX() && checked.y == at.getBlockY() && checked.z == at.getBlockZ()
                && checked.world.equals(at.getWorld().getUID())) {
            return false;
        }
        checked = Cell.of(at);
        return true;
    }

    /// 走近了一块领地。
    ///
    /// @return 要不要提示；走远之前只提示一次
    boolean approach(DomainId domain, int seconds) {
        if (!seen.add(domain)) {
            return false;
        }
        cues.put(domain, new Span(clock, clock + (long) seconds * STEPS_PER_SECOND));
        visible = null;
        return true;
    }

    /// 这块领地的光点现在展开到多远。
    double front(DomainId domain) {
        Span span = shown.contains(domain) ? shownSpan : cues.getOrDefault(domain, steady.get(domain));
        return span == null ? 0 : Math.min((clock - span.start() + 1) * UNFOLD, (span.end() - clock) * FOLD);
    }

    int remaining(DomainId domain) {
        Span span = shown.contains(domain) ? shownSpan : cues.getOrDefault(domain, steady.get(domain));
        return span == null ? 0 : (int) Math.min(Integer.MAX_VALUE, (span.end() - clock) * STEP_TICKS);
    }

    /// 穿过了一块领地的边界：从现在起再流动几秒。已经在流动的接着流，不从头展开。
    void cross(DomainId domain, int seconds) {
        visible = null;
        seen.add(domain);
        long end = clock + (long) seconds * STEPS_PER_SECOND;
        cues.merge(domain, new Span(clock, end), (old, now) -> {
            // 正在收回的，从收到的地方重新展开。
            double front = Math.min((clock - old.start() + 1) * UNFOLD, (old.end() - clock) * FOLD);
            return new Span(clock + 1 - (long) (front / UNFOLD), Math.max(old.end(), end));
        });
    }

    /// 已经用别的方式提示过。
    void noticed(DomainId domain) {
        seen.add(domain);
    }

    /// 走远之后，下次靠近再提示。
    void forget(Predicate<DomainId> far) {
        seen.removeIf(far);
    }

    void steady(List<DomainId> domains) {
        if (steady.keySet().retainAll(domains)) {
            visible = null;
        }
        for (DomainId domain : domains) {
            if (!steady.containsKey(domain)) {
                steady.put(domain, new Span(clock, Long.MAX_VALUE / 2));
                visible = null;
            }
        }
    }

    boolean isSteady(DomainId domain) {
        return steady.containsKey(domain);
    }

    /// 停止自动提示，不影响玩家主动点开的。
    void silence() {
        visible = List.of();
        levels = Map.of();
        cues.clear();
        steady.clear();
        heights.clear();
        checked = null;
    }

    /// 玩家主动点开的边界，代替上一次点开的。
    public void show(List<DomainId> domains, int seconds) {
        if (plane != null && plane.scene == BorderConfig.Scene.MANUAL) { plane = null; }
        visible = null;
        shown = List.copyOf(domains);
        shownSpan = new Span(clock, clock + (long) seconds * STEPS_PER_SECOND);
        linesBasis = null;
    }

    /// 自动提示的领地；主动点开的已经画得更完整，不重复画。
    List<DomainId> cued() {
        if (visible == null) {
            List<DomainId> result = new ArrayList<>(cues.size() + steady.size());
            for (DomainId id : cues.keySet()) {
                if (!shown.contains(id)) {
                    result.add(id);
                }
            }
            for (DomainId id : steady.keySet()) {
                if (!cues.containsKey(id) && !shown.contains(id)) {
                    result.add(id);
                }
            }
            visible = List.copyOf(result);
        }
        return visible;
    }

    List<DomainId> shown() {
        return shown;
    }

    /// 发送一次性的光点，代替还没有发完的。
    void play(List<Flow.Spark> sparks, Paint paint, Effect priority) {
        if (!pending.isEmpty() && priority.ordinal() < effect.ordinal()) {
            return;
        }
        pending.clear();
        effect = priority;
        sparks.stream().sorted(Comparator.comparingInt(Flow.Spark::delay)).forEach(spark ->
                pending.addLast(new Pending(clock + spark.delay() / STEP_TICKS, spark, paint)));
    }

    /// 取出现在该发送的。
    void due(boolean creation, Consumer<Pending> send) {
        if (creation == (effect == Effect.CREATION)) {
            while (!pending.isEmpty() && pending.getFirst().at() <= clock) {
                send.accept(pending.removeFirst());
            }
        }
    }

    void reset() {
        pending.clear();
        silence();
        seen.clear();
        ground = null;
        plane = null;
        basis = linesBasis = geometryBasis = null;
        scene.clear();
        surroundings = null;
        surroundingsBasis = null;
        running.clear();
        lanes = List.of();
    }
}
