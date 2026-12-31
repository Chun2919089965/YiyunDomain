/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 平时的边界：沿着地面流动的光点，几秒后消失。主动点开时再加上实线和名字。
///
/// 只由玩家自己的动作引起：走近、穿过、被拦下、圈好一块地、主动点开。别人创建、修改领地时，站着不动的人什么也看不到。
public final class Borders {

    /// 离开触发距离多远之后，再走近才重新提示。
    private static final int FORGET = 10;
    private static final long DENIED_COOLDOWN_MILLIS = 2000;

    /// 自动提示画多远；两个方向都不超过这么长的领地画完整一圈。
    private static final double CUE_REACH = 32;
    private static final int CUE_WHOLE = 64;
    private final BorderBudget.Global global = new BorderBudget.Global();
    private final BorderStats stats = new BorderStats();
    private final BoundaryCache boundaries = new BoundaryCache();

    public BorderStats stats() {
        return stats;
    }

    private final YiyunDomainPlatform platform;

    public Borders(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    public void showVisual(PlayerSession session, Overlay overlay, List<Overlay.Element> elements) {
        if (!(overlay instanceof ParticleOverlay particles)) {
            overlay.show(elements);
            return;
        }
        BorderConfig visual = platform.settings().borders();
        BorderBudget budget = session.borders().budget;
        long start = System.nanoTime();
        budget.begin(visual.network(), global, start);
        try {
            particles.show(elements, budget, visual.fallback().particles());
        } finally {
            budget.finish();
            stats.frame(budget, System.nanoTime() - start);
        }
    }

    /// 主动显示这些领地的边界，过一阵自动消失。
    public void show(PlayerSession session, List<DomainId> domains) {
        session.borders().show(domains, platform.settings().borders().manual().duration());
    }

    /// 这块领地够不够近，画得出来。
    public boolean isInReach(Player player, Domain domain) {
        Location at = player.getLocation();
        return domain.world().equals(player.getWorld().getUID()) && BorderLines.gap(domain.shape().nearestHorizontal(at.getX(), at.getZ()), at.getX(), at.getZ()) <= reach();
    }

    /// 显示附近领地的边界，过一阵自动消失。
    public void survey(Player player) {
        BorderConfig.Manual visual = platform.settings().borders().manual();
        Location at = player.getLocation();
        int reach = visual.viewDistance();
        List<DomainId> found = around(player, at, reach, 4096).filter(Domain::isTopLevel)
                .sorted(Comparator.comparingDouble(domain -> BorderLines.gap(domain.shape().nearestHorizontal(at.getX(), at.getZ()), at.getX(), at.getZ())))
                .limit(visual.maxDomains()).map(Domain::id).toList();
        show(platform.sessions().of(player), found);
        platform.messages().send(player, found.isEmpty() ? "ui.nearby.none" : "ui.nearby.shown",
                arg("count", found.size()), arg("range", reach));
    }

    private Stream<Domain> around(Player player, Location at, int distance, int height) {
        return platform.snapshot().intersecting(player.getWorld().getUID(), new Cuboid(at.getBlockX() - distance, at.getBlockY() - height,
                at.getBlockZ() - distance, at.getBlockX() + distance, at.getBlockY() + height, at.getBlockZ() + distance)).stream();
    }

    // ———————————————————————— 一次性的效果 ————————————————————————

    /// 走着穿过了边界：从穿过的地方散开一次，边界接着流动几秒。每次都有；来回穿的时候重新散开，不会越叠越多。
    public void crossed(Player player, PlayerSession session, Location at, @Nullable Domain left, @Nullable Domain entered) {
        if (left != null && entered != null && left.id().equals(entered.id())) { return; }
        // 从子领地回到父领地时，穿过的是子领地的边界。
        boolean back = left != null && entered != null && entered.id().equals(left.parentId());
        Domain crossed = entered == null || back ? left : entered;
        BorderCues cues = session.borders();
        BorderConfig config = platform.settings().borders();
        cues.sync(at.getWorld().getUID(), config);
        if (crossed == null || !crossed.world().equals(at.getWorld().getUID())) { return; }
        Cuboid bounds = DomainSnapshot.indexBounds(crossed.shape(), crossed.shape().nearest(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
        Crossing through = cues.crossing(bounds, crossed == entered);
        // 传送过来的不知道从哪里穿过，当作从最近的一边进来。
        if (!(through != null ? isEnabled(session) : isWanted(session, at, crossed))) {
            return;
        }
        Location where = through == null ? at : new Location(at.getWorld(), through.x(), through.y(), through.z());
        // 在转角旁边穿过时，最近的可能是另一条边。
        List<BorderLines.Edge> edges = exterior(crossed, where);
        if (through != null && through.isSideways()) {
            var side = BorderLines.edge(bounds, through.face());
            edges = edges.stream().filter(edge -> edge.alongX() == side.alongX() && edge.plane() == side.plane()
                    && edge.inside() == side.inside() && edge.distance(through.x(), through.z()) < 1e-6).toList();
        }
        BorderLines.Edge edge = nearest(edges, where).orElse(null);
        if (edge == null) {
            return;
        }
        Crossing crossing = through != null ? through : onto(edge, where);
        WorldGround ground = ground(session, at);
        double line = line(ground, edge, where);
        cues.cross(crossed.id(), config.automatic().duration());
        cues.level(crossed.id(), level(bounds, crossing.y(), line));
        if (!config.effects().crossing().enabled()) {
            return;
        }
        cues.play(crossing.isSideways() ? Flow.cross(bounds, crossing, edge, ground.path().along(edge), line, ground::isOpen)
                : Flow.ripple(bounds, crossing, Flow.RIPPLE_REACH, ground::isOpen), Paint.of(platform.snapshot(), crossed, player.getUniqueId()),
                BorderCues.Effect.CROSSING);
    }

    /// 一条边上离玩家最近的地方。
    private static Crossing onto(BorderLines.Edge edge, Location at) {
        double along = Math.clamp(edge.along(at.getX(), at.getZ()), edge.from(), edge.to());
        Face face = edge.alongX() ? edge.inside() > 0 ? Face.NORTH : Face.SOUTH : edge.inside() > 0 ? Face.WEST : Face.EAST;
        return new Crossing(face, edge.alongX() ? along : edge.plane(), at.getY(), edge.alongX() ? edge.plane() : along);
    }

    /// 最近的地方，贴着地面的线有多高。
    private static double line(WorldGround ground, BorderLines.Edge edge, Location at) {
        double height = ground.path().height(edge, Math.clamp((int) Math.floor(edge.along(at.getX(), at.getZ())), edge.from(), edge.to() - 1));
        return Double.isNaN(height) ? at.getY() : height;
    }

    /// 光点画在哪个高度：看得清地面时贴着地面，否则画在身体的高度，不超出领地。
    ///
    /// @return 贴着地面时为空
    private static @Nullable Double level(Cuboid bounds, double feet, double line) {
        return Flow.isAway(feet, line) ? Math.clamp(feet + Flow.BODY - Flow.LIFT, bounds.minY(), bounds.maxY() + 1.0 - Flow.LIFT) : null;
    }

    /// 在边界附近被保护拦下：面前的边界闪红色，看得到这块地从哪里开始。
    public void denied(PlayerSession session, Location at, Domain domain) {
        if (platform.settings().borders().effects().denied().enabled() && isWanted(session, at, domain)
                && session.tryUse("border-denied:" + domain.id(), DENIED_COOLDOWN_MILLIS)) {
            session.borders().sync(at.getWorld().getUID(), platform.settings().borders());
            nearest(domain, at).ifPresent(edge -> {
                boolean away = Flow.isAway(at.getY(), line(ground(session, at), edge, at));
                session.borders().play(Flow.flash(edge, away ? flat(edge, at.getY()) : path(session, edge, at),
                        edge.along(at.getX(), at.getZ())), Paint.BLOCKED, BorderCues.Effect.DENIED);
            });
        }
    }

    /// 圈好、调整好一块地：绕着跑一圈，只有主人自己看得到。
    public void celebrate(Player player, PlayerSession session, Domain domain) {
        Location at = player.getLocation();
        if (!domain.world().equals(player.getWorld().getUID())) {
            return;
        }
        BorderConfig config = platform.settings().borders();
        session.borders().sync(domain.world(), config);
        session.borders().noticed(domain.id());
        if (!config.particles().enabled() || !config.effects().creation().enabled()) {
            return;
        }
        List<BorderLines.Edge> edges = exterior(domain, at).stream()
                .map(edge -> BorderLines.visible(edge, domain.bounds(), at.getX(), at.getZ(), reach(), Outline.WHOLE))
                .filter(Objects::nonNull).toList();
        if (edges.isEmpty()) { return; }
        session.borders().play(Flow.lap(edges, edges.stream().map(edge -> path(session, edge, at)).toList()), Paint.OWN, BorderCues.Effect.CREATION);
    }

    private boolean isEnabled(PlayerSession session) {
        BorderConfig config = platform.settings().borders();
        return config.particles().enabled() && config.automatic().enabled() && config.automatic().distance() > 0 && session.preferences().borders();
    }

    private boolean isWanted(PlayerSession session, Location at, Domain domain) {
        return isEnabled(session) && domain.world().equals(at.getWorld().getUID())
                && BorderLines.gap(domain.shape().nearestHorizontal(at.getX(), at.getZ()), at.getX(), at.getZ()) <= platform.settings().borders().automatic().distance();
    }

    private List<BorderLines.Edge> exterior(Domain domain, Location at) {
        if (domain.shape().regions().size() == 1) { return BorderLines.edges(domain.bounds()); }
        double height = slice(domain.shape(), at);
        return boundaries.get(domain.shape()).walls().stream().filter(wall -> !wall.divider() && wall.contains(height))
                .map(BorderLines::edge).toList();
    }

    private static double slice(DomainShape shape, Location at) {
        var nearest = shape.nearest(at.getX(), at.getY(), at.getZ());
        return Math.clamp(at.getY(), nearest.minY(), Math.nextDown(nearest.maxY() + 1.0));
    }

    private Optional<BorderLines.Edge> nearest(Domain domain, Location at) {
        return nearest(exterior(domain, at), at);
    }

    private static Optional<BorderLines.Edge> nearest(List<BorderLines.Edge> edges, Location at) {
        return BorderLines.near(edges, at.getX(), at.getZ(), Double.MAX_VALUE, Flow.WAVE_REACH).stream()
                .min(Comparator.comparingDouble(edge -> edge.distance(at.getX(), at.getZ())));
    }

    private List<GroundPath.Run> path(PlayerSession session, BorderLines.Edge edge, Location at) {
        return ground(session, at).path().along(edge);
    }

    private static List<GroundPath.Run> flat(BorderLines.Edge edge, double height) {
        return List.of(new GroundPath.Run(edge.from(), edge.to(), height));
    }

    private int reach() {
        return platform.settings().borders().manual().viewDistance();
    }

    private WorldGround ground(PlayerSession session, Location at) {
        BorderCues cues = session.borders();
        if (cues.ground == null) {
            cues.ground = new WorldGround(at, stats);
        } else {
            cues.ground.follow(at);
        }
        return cues.ground;
    }

    // ———————————————————————— 流动的边界 ————————————————————————

    /// 每 [BorderCues#STEP_TICKS] tick 一次，在玩家线程上调用。
    ///
    /// @param editing 正在圈地或调整范围：已经有线框，不再自动提示
    public boolean tick(Player player, PlayerSession session, boolean editing) {
        BorderCues cues = session.borders();
        BorderConfig visual = platform.settings().borders();
        boolean enabled = isEnabled(session);
        if (!editing && cues.idle(visual, enabled) && platform.settings().advanced().protection().isEnabled("movement")) {
            return false;
        }
        Location at = player.getLocation(cues.position);
        UUID world = at.getWorld().getUID();
        cues.sync(world, visual);
        if (!enabled) {
            cues.mute();
        }
        boolean automatic = !editing && enabled;
        cues.automatic(automatic);
        boolean moved = automatic && cues.shouldLook(at);
        boolean previous = cues.begin(editing);
        if (!moved && !previous) {
            return false;
        }
        long start = System.nanoTime();
        cues.tick = cues.advance() * BorderCues.STEP_TICKS;
        if (moved) {
            look(player, session, at, visual.automatic());
        }
        if (!cues.begin(editing) && !previous) {
            return false;
        }
        List<DomainId> shown = cues.shown();
        List<DomainId> cued = cues.cued();
        if (cues.plane != null && cued.isEmpty()) {
            cues.ground = null;
        } else if (cues.ground != null) {
            cues.ground.refresh();
        }
        boolean manual = !editing && visual.particles().enabled() && visual.manual().showParticles()
                && visual.terrainOutline().enabled(session.preferences().terrain(), BorderConfig.Scene.MANUAL);
        if (shown.isEmpty() && cued.isEmpty()) {
            cues.scene.clear();
            if (!editing) {
                cues.ground = null;
            }
        } else {
            cues.scene.update(platform.snapshot(), platform.names(), world, player.getUniqueId(), shown, cued,
                    visual.manual().showNames() && visual.manual().maxNames() > 0);
        }
        if ((!manual || shown.isEmpty()) && cued.isEmpty()) {
            cues.lanes = List.of();
            cues.running.clear();
            cues.basis = null;
        } else {
            WorldGround ground = ground(session, at);
            List<BorderScene.Shape> full = manual ? cues.scene.frames : List.of();
            Object basis = new Basis(full, cues.scene.nearby, cues.heights(), ground.stamp());
            if (!basis.equals(cues.basis)) {
                cues.replace(lanes(full, cues.scene.nearby, cues.heights(), ground, visual));
                cues.basis = basis;
                stats.rebuilds.increment();
            } else {
                stats.hits.increment();
            }
        }
        cues.started = start;
        cues.budget.begin(visual.network(), global, System.nanoTime());
        try {
            effects(player, cues, false);
        } catch (RuntimeException failure) {
            cues.budget.finish();
            throw failure;
        }
        return true;
    }

    public void finish(Player player, PlayerSession session) {
        BorderCues cues = session.borders();
        try {
            cues.budget.preserveOutline();
            for (int index = 0; index < cues.lanes.size(); index++) {
                BorderCues.Lane lane = cues.lanes.get(index);
                Flow.Hop hop = lane.hop();
                lane.timing().refresh(cues);
                if (lane.distance() > lane.timing().front || lane.timing().remaining <= 0) {
                    cues.running.clear(index);
                    continue;
                }
                Flow.Send send = (number, east, height, south, ticks) -> {
                    if (cues.budget.take()) {
                        int life = Math.min(ticks, lane.timing().remaining);
                        double share = (double) life / ticks;
                        Sparks.send(player, east, height, south, east + (hop.toX() - east) * share,
                                height + (hop.toY() - height) * share, south + (hop.toZ() - south) * share,
                                lane.divider() == null ? Paint.shade(lane.paints(), number) : lane.divider(), life);
                    }
                };
                if (!cues.running.get(index)) {
                    cues.running.set(index);
                    hop.fill(cues.tick, send);
                }
                hop.due(cues.tick, BorderCues.STEP_TICKS, send);
            }
            effects(player, cues, true);
        } finally {
            cues.budget.finish();
            if (cues.ground != null) {
                cues.ground.report();
            }
            stats.frame(cues.budget, System.nanoTime() - cues.started);
        }
    }

    private static void effects(Player player, BorderCues cues, boolean creation) {
        cues.due(creation, next -> {
            if (cues.budget.take()) {
                Flow.Spark spark = next.spark();
                Sparks.send(player, spark.x(), spark.y(), spark.z(), spark.toX(), spark.toY(), spark.toZ(), next.paint().shade(spark.light()), spark.ticks());
            }
        });
    }

    private record Basis(List<BorderScene.Shape> shown, List<BorderScene.Shape> cued, Map<DomainId, Double> heights, Object ground) {}

    private List<BorderCues.Lane> lanes(List<BorderScene.Shape> shown, List<BorderScene.Shape> cued, Map<DomainId, Double> heights,
                                        WorldGround ground, BorderConfig visual) {
        double east = ground.x();
        double south = ground.z();
        List<BorderCues.Lane> lanes = new ArrayList<>();
        List<BorderLines.Strand> strands = new ArrayList<>();
        Map<DomainId, BorderCues.Timing> timing = new HashMap<>();
        var divider = visual.regionDivider();
        var dividerColor = org.bukkit.Color.fromRGB(divider.rgb());
        for (boolean full : new boolean[] {true, false}) {
            double distance = full ? reach() : CUE_REACH;
            int whole = full ? Outline.WHOLE : CUE_WHOLE;
            for (BorderScene.Shape shape : full ? shown : cued) {
                if (!full && shown.contains(shape)) { continue; }
                if (shape.geometry().regions().size() == 1) {
                    for (var edge : BorderLines.around(shape.bounds(), east, south, distance, whole)) {
                        strands.add(new BorderLines.Strand(edge, List.of(shape.paint()), shape, false));
                    }
                    continue;
                }
                boolean seams = !full && divider.showWhen().automatic() && visibleTo(divider, shape.paint());
                Double fixed = full ? null : heights.get(shape.id());
                for (var wall : boundaries.get(shape.geometry()).walls()) {
                    if (wall.divider() && !seams) { continue; }
                    var edge = BorderLines.visible(BorderLines.edge(wall), shape.bounds(), east, south, distance, whole);
                    if (edge == null) { continue; }
                    int start = edge.from();
                    int end = start;
                    for (var run : fixed == null ? ground.path().along(edge) : flat(edge, fixed)) {
                        if (!shape.geometry().flat() && !wall.contains(run.height())) { continue; }
                        if (run.from() != end) {
                            if (end > start) { strands.add(new BorderLines.Strand(edge.part(start, end), List.of(shape.paint()), shape, wall.divider())); }
                            start = run.from();
                        }
                        end = run.to();
                    }
                    if (end > start) { strands.add(new BorderLines.Strand(edge.part(start, end), List.of(shape.paint()), shape, wall.divider())); }
                }
            }
        }
        for (BorderLines.Strand strand : BorderLines.merge(strands)) {
            BorderLines.Edge edge = strand.edge();
            BorderScene.Shape owner = Objects.requireNonNull(strand.owner());
            BorderCues.Timing animation = timing.computeIfAbsent(owner.id(), BorderCues.Timing::new);
            double nearest = BorderLines.gap(owner.geometry().nearestHorizontal(east, south), east, south);
            Double height = shown.contains(owner) ? null : heights.get(owner.id());
            for (Flow.Hop hop : Flow.hops(edge, height == null ? ground.path().along(edge) : flat(edge, height), east, south, visual.particles())) {
                double distance = hop.distance(east, south);
                lanes.add(new BorderCues.Lane(hop, strand.paints(), animation, distance - nearest, distance, strand.divider() ? dividerColor : null));
            }
        }
        lanes.sort(Comparator.comparingDouble(BorderCues.Lane::range));
        BorderConfig.PerPlayer budget = visual.network().perPlayer();
        if (!budget.enabled()) {
            return lanes;
        }
        double sparks = 0;
        int count = 0;
        int limit = Math.min(budget.particlesPerSecond(), budget.particlesPerRefresh() * 10);
        while (count < lanes.size() && (sparks += lanes.get(count).hop().rate()) <= limit) {
            count++;
        }
        return List.copyOf(lanes.subList(0, Math.min(lanes.size(), Math.max(1, count))));
    }

    /// 走动之后看看附近有没有该提示的领地。
    private void look(Player player, PlayerSession session, Location at, BorderConfig.Automatic visual) {
        BorderCues cues = session.borders();
        DomainSnapshot snapshot = platform.snapshot();
        UUID world = player.getWorld().getUID();
        int distance = visual.distance();
        cues.forget(id -> {
            Domain domain = snapshot.domain(id);
            return domain == null || !domain.world().equals(world) || BorderLines.gap(domain.shape().nearestHorizontal(at.getX(), at.getZ()), at.getX(), at.getZ()) > distance + FORGET;
        });
        List<Domain> near = around(player, at, distance, 2)
                .filter(domain -> BorderLines.gap(domain.shape().nearestHorizontal(at.getX(), at.getZ()), at.getX(), at.getZ()) <= distance)
                .sorted(Comparator.comparingDouble(domain -> Math.abs(BorderLines.gap(domain.shape().nearestHorizontal(at.getX(), at.getZ()), at.getX(), at.getZ()))))
                .limit(visual.maxDomains()).toList();
        if (visual.duration() == 0) {
            List<Domain> added = near.stream().filter(domain -> !cues.isSteady(domain.id()) || isOutOfSight(cues, session, domain, at)).toList();
            cues.steady(near.stream().map(Domain::id).toList());
            added.forEach(domain -> follow(session, domain, at));
            return;
        }
        cues.steady(List.of());
        Domain here = session.cursor().at(snapshot, world, at.getBlockX(), at.getBlockY(), at.getBlockZ());
        for (Domain domain : near) {
            // 子领地只在走进它的上级之后才提示。
            boolean sameLevel = domain.isTopLevel() || here != null && here.id().equals(domain.parentId());
            if (sameLevel && !BorderLines.isInside(domain.shape().nearestHorizontal(at.getX(), at.getZ()), at.getX(), at.getZ())
                    && !Role.of(snapshot, domain, player.getUniqueId()).atLeast(Role.MEMBER) && cues.approach(domain.id(), visual.duration())) {
                follow(session, domain, at);
                platform.messages().actionBar(player, platform.greetings(player).near(domain));
            }
        }
    }

    /// 走近时，光点画在玩家看得清的高度。
    private void follow(PlayerSession session, Domain domain, Location at) {
        nearest(domain, at).ifPresent(edge -> session.borders().level(domain.id(),
                level(DomainSnapshot.indexBounds(domain.shape(), domain.shape().nearest(at.getX(), at.getY(), at.getZ())),
                        at.getY(), line(ground(session, at), edge, at))));
    }

    /// 一直显示的光点不会自己消失，上下楼之后要换到新的高度。
    private boolean isOutOfSight(BorderCues cues, PlayerSession session, Domain domain, Location at) {
        Double height = cues.heights().get(domain.id());
        return nearest(domain, at).map(edge -> Flow.isAway(at.getY(), height != null ? height : line(ground(session, at), edge, at)))
                .orElse(false);
    }

    // ———————————————————————— 实线 ————————————————————————

    /// 主动点开的边界，除了光点还画出实线和名字。没有变化时每次返回的都是同一份。
    public List<Overlay.Element> lines(Player player, PlayerSession session) {
        BorderCues cues = session.borders();
        cues.surroundings = null;
        cues.surroundingsBasis = null;
        if (cues.shown().isEmpty()) {
            cues.plane = null;
            cues.lines = cues.geometry = List.of();
            cues.linesBasis = cues.geometryBasis = null;
            return cues.lines;
        }
        return drawScene(player, session, cues.scene, projection(session, BorderConfig.Scene.MANUAL));
    }

    public List<Overlay.Element> surroundings(Player player, PlayerSession session, int subdomainDistance) {
        BorderCues cues = session.borders();
        DomainSnapshot snapshot = platform.snapshot();
        Location at = cues.position;
        var visual = platform.settings().borders().holdingTool();
        if (!visual.enabled() || visual.maxDomains() == 0) { return List.of(); }
        var view = projection(session, BorderConfig.Scene.HOLDING_TOOL);
        Object key = List.of(snapshot.revision(), platform.names().revision(), view.stamp());
        if (cues.surroundings == null || cues.surroundings.due() || !key.equals(cues.surroundingsBasis)) {
            Cuboid here = new Cuboid(at.getBlockX(), at.getBlockY(), at.getBlockZ(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
            UUID world = at.getWorld().getUID();
            var retained = new java.util.HashSet<DomainId>();
            if (cues.surroundings != null) { cues.surroundings.frames.forEach(frame -> retained.add(frame.id())); }
            int reach = visual.viewDistance();
            List<DomainId> near = snapshot.intersecting(world, here.expand(reach, reach)).stream()
                    .filter(domain -> domain.isTopLevel() || domain.shape().horizontalGap(here) <= subdomainDistance + (retained.contains(domain.id()) ? 6 : 0))
                    .sorted(Comparator.<Domain>comparingInt(domain -> domain.shape().horizontalGap(here) - (retained.contains(domain.id()) ? 4 : 0))
                            .thenComparing(domain -> domain.id().value()))
                    .limit(visual.maxDomains()).map(Domain::id).toList();
            if (cues.surroundings == null) {
                cues.surroundings = new BorderScene();
            }
            cues.surroundings.update(snapshot, platform.names(), world, player.getUniqueId(), near, List.of(), visual.showNames() && visual.maxNames() > 0);
            cues.surroundingsBasis = key;
        }
        return drawScene(player, session, cues.surroundings, view);
    }

    private List<Overlay.Element> drawScene(Player player, PlayerSession session, BorderScene scene, BorderCues.Projection view) {
        BorderCues cues = session.borders();
        boolean holding = view.scene() == BorderConfig.Scene.HOLDING_TOOL;
        var config = platform.settings().borders();
        int distance = holding ? config.holdingTool().viewDistance() : reach();
        int maxNames = holding ? config.holdingTool().maxNames() : config.manual().maxNames();
        Object geometry = List.of(scene.frames, view.stamp(), holding, config);
        if (!geometry.equals(cues.geometryBasis)) {
            List<Overlay.Element> shapes = new ArrayList<>();
            Outline outline = view.outline(shapes, distance);
            var show = platform.settings().borders().regionDivider().showWhen();
            scene.frames.stream().sorted(Comparator.comparingLong(shape -> shape.geometry().volume())).forEach(shape ->
                    shape(outline, shape.geometry(), shape.paint(), holding ? show.holdingTool() : show.manual()));
            cues.geometry = Outline.compact(shapes);
            cues.geometryBasis = geometry;
            stats.rebuilds.increment();
        } else {
            stats.hits.increment();
        }
        var preference = session.preferences().labels();
        Object labels = new Labels(geometry, scene.titles, platform.messages().locale(player), preference);
        if (!labels.equals(cues.linesBasis)) {
            cues.linesBasis = labels;
            if (scene.titles.isEmpty() || preference == Preferences.Labels.OFF) {
                cues.lines = cues.geometry;
            } else {
                List<Overlay.Element> lines = new ArrayList<>(cues.geometry);
                Outline outline = view.outline(lines, distance);
                java.util.stream.IntStream.range(0, scene.frames.size()).boxed().sorted(Comparator.comparingDouble(index ->
                        BorderLines.gap(scene.frames.get(index).geometry().nearestHorizontal(view.x(), view.z()), view.x(), view.z())))
                        .limit(maxNames).forEach(index -> {
                            BorderScene.Shape shape = scene.frames.get(index);
                            BorderScene.Title title = scene.titles.get(index);
                            name(outline, shape.geometry(), cues.position, label(player, title, shape.geometry(), shape.paint(), preference));
                        });
                cues.lines = lines;
            }
        }
        return cues.lines;
    }

    private record Labels(Object geometry, List<BorderScene.Title> titles, java.util.Locale locale, Preferences.Labels preference) {}

    private Component label(Player player, BorderScene.Title title, DomainShape shape, Paint paint, Preferences.Labels preference) {
        Component name = title.name().color(TextColor.color(paint.rgb()));
        if (preference == Preferences.Labels.COMPACT) { return name; }
        var offer = title.offer();
        var trade = platform.service().policies().trade();
        Component detail;
        if (offer != null && offer.period() == null && trade.saleEnabled()) {
            detail = text("border.label.sale", arg("price", platform.money(offer.price())));
        } else if (offer != null && offer.period() != null && trade.rentEnabled()) {
            detail = text("border.label.rent", arg("price", platform.money(offer.price())), arg("period", Texts.duration(offer.period())));
        } else if (title.parent() != null) {
            detail = text("border.label.child", arg("parent", title.parent()));
        } else if (title.owner().equals(player.getUniqueId())) {
            detail = shape.regions().size() == 1 ? text("border.label.own")
                    : text("border.label.regions", arg("count", shape.regions().size()));
        } else {
            detail = text(paint == Paint.JOINED ? "border.label.joined" : "border.label.guest", arg("name", title.playerName()));
        }
        return platform.messages().render(player, text("border.label", arg("domain", name), arg("owner", detail)));
    }

    private void name(Outline outline, DomainShape geometry, Location at, Component label) {
        if (geometry.regions().size() == 1) {
            outline.name(DomainSnapshot.indexBounds(geometry, geometry.envelope()), label);
        } else {
            outline.name(boundaries.get(geometry), slice(geometry, at), label);
        }
    }

    /// 画一块已有的领地。
    public void domain(Player player, Domain domain, Outline outline) {
        DomainSnapshot snapshot = platform.snapshot();
        preview(outline, domain.shape(), Paint.of(snapshot, domain, player.getUniqueId()), false);
    }

    public void preview(Outline outline, DomainShape geometry, Paint paint, boolean editing) {
        shape(outline, geometry, paint,
                editing && platform.settings().borders().regionDivider().showWhen().editing());
    }

    private static boolean visibleTo(BorderConfig.Divider divider, Paint paint) {
        return divider.enabled() && (divider.showOthers() || paint != Paint.OTHER && paint != Paint.SALE && paint != Paint.FROZEN);
    }

    private void shape(Outline outline, DomainShape geometry, Paint paint, boolean showSeams) {
        var bounds = geometry.envelope();
        var frame = Outline.Frame.of(geometry);
        if (geometry.regions().size() == 1) {
            outline.domain(bounds, paint, frame);
            return;
        }
        var divider = platform.settings().borders().regionDivider();
        outline.composite(bounds, boundaries.get(geometry), paint, frame, showSeams && visibleTo(divider, paint) ? divider : null);
    }

    /// 最近的几块领地的名字和主人。
    public long names(Player player, PlayerSession session, List<Domain> domains, Outline outline) {
        Location at = player.getLocation();
        DomainSnapshot snapshot = platform.snapshot();
        BorderConfig.Manual visual = platform.settings().borders().manual();
        var preference = session.preferences().labels();
        if (!visual.showNames() || visual.maxNames() == 0 || preference == Preferences.Labels.OFF) {
            return Long.MAX_VALUE;
        }
        long refreshAt = Long.MAX_VALUE;
        var nearest = domains.stream().sorted(Comparator.comparingDouble(domain -> BorderLines.gap(
                domain.shape().nearestHorizontal(at.getX(), at.getZ()), at.getX(), at.getZ()))).limit(visual.maxNames()).toList();
        for (var domain : nearest) {
            var title = BorderScene.title(snapshot, platform.names(), domain, player.getUniqueId());
            if (title.offer() != null) { refreshAt = Math.min(refreshAt, title.offer().refreshAt()); }
            name(outline, domain.shape(), at, label(player, title, domain.shape(), Paint.of(snapshot, domain, player.getUniqueId()), preference));
        }
        return refreshAt;
    }

    private BorderCues.Projection projection(PlayerSession session, BorderConfig.Scene scene) {
        BorderCues cues = session.borders();
        if (!platform.settings().borders().terrainOutline().enabled(session.preferences().terrain(), scene)) {
            return cues.plane(scene);
        }
        cues.plane = null;
        WorldGround ground = ground(session, cues.position);
        return new BorderCues.Projection(scene, ground.x(), ground.z(), ground.footing(), ground.path(), ground.widths, ground.stamp());
    }

    /// 开始画这一次的编辑预览。
    public Outline outline(Player player, PlayerSession session, List<Overlay.Element> out) {
        return projection(session, BorderConfig.Scene.EDITING).outline(out, reach());
    }

    /// 实线由这些决定；和 [#outline] 一起使用。来回走几步、跳起来都不会变。
    public Object outlineBasis(Player player, PlayerSession session) {
        return List.of(platform.snapshot().revision(), platform.messages().locale(player), platform.names().revision(),
                projection(session, BorderConfig.Scene.EDITING).stamp(), platform.settings().borders(), session.preferences().labels());
    }
}
