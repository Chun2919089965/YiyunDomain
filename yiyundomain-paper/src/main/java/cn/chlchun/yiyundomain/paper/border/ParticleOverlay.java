/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 没有适配当前版本的 NMS 实现时的降级方案：用粒子画线框，不支持文字标签。
///
/// 粒子很快就会消失，所以每隔一小段时间补发，调用方每次刷新都要调用 [#show]。
public final class ParticleOverlay implements Overlay {

    static final int PHASES = 20 / BorderCues.STEP_TICKS;
    private static final int LIFE_TICKS = 26;
    private static final double SPACING = 0.5;
    private static final BorderConfig.FallbackParticles DEFAULT = new BorderConfig.FallbackParticles(32, 300);

    private final Player player;
    private @Nullable BorderCues cues;
    private Supplier<BorderConfig.FallbackParticles> settings = () -> DEFAULT;
    private @Nullable Collection<Element> last;
    private List<Point> points = List.of();
    private int phase;
    private int offset;
    private long sentAt;
    private @Nullable Location origin;

    public void bind(BorderCues borders, Supplier<BorderConfig.FallbackParticles> config) {
        cues = borders;
        settings = config;
    }

    record Point(double east, double height, double south, Color color) {}

    public ParticleOverlay(Player player) {
        this.player = player;
    }

    @Override
    public void show(Collection<Element> elements) {
        show(elements, cues == null ? null : cues.budget, settings.get());
    }

    void show(Collection<Element> elements, @Nullable BorderBudget budget, BorderConfig.FallbackParticles config) {
        if (elements.isEmpty()) {
            last = null;
            points = List.of();
            origin = null;
            phase = offset = 0;
            return;
        }
        if (cues == null) {
            long now = System.nanoTime();
            if (last != null && now - sentAt < 900_000_000L) {
                return;
            }
            sentAt = now;
        }
        Location eye = player.getEyeLocation();
        if (last != elements || origin == null || eye.getWorld() != origin.getWorld() || eye.distanceSquared(origin) >= 4) {
            points = sample(elements, eye, config);
            last = elements;
            origin = eye;
        }
        int phases = cues == null ? 1 : PHASES;
        int size = cues == null ? points.size() : frameSize(points.size(), phase);
        for (int index = 0; index < size; index++) {
            if (budget != null) {
                if (!budget.take()) {
                    budget.dropped += size - index - 1;
                    break;
                }
                budget.fallback++;
            }
            Point point = points.get(phase + (offset + index) % size * phases);
            Sparks.send(player, point.east, point.height, point.south, point.east, point.height, point.south, point.color, LIFE_TICKS);
        }
        if (++phase == phases) {
            phase = 0;
            offset = (offset + 1) % Math.max(1, Math.ceilDiv(points.size(), phases));
        }
    }

    static int frameSize(int count, int phase) {
        return Math.ceilDiv(count - phase, PHASES);
    }

    static List<Point> sample(Collection<Element> elements, Location eye, BorderConfig.FallbackParticles config) {
        List<Edge> edges = new ArrayList<>();
        double total = 0;
        for (Element element : elements) {
            Edge edge = switch (element) {
                case Box box -> edge(box, eye, config.viewDistance());
                case Segment segment -> edge(segment, eye, config.viewDistance());
                default -> null;
            };
            if (edge != null) {
                edges.add(edge);
                total += edge.to - edge.from;
            }
        }
        int count = Math.min(config.maxPoints(), (int) Math.ceil(total / SPACING));
        List<Point> samples = new ArrayList<>(count);
        double walked = 0;
        for (Edge edge : edges) {
            double end = walked + edge.to - edge.from;
            while (samples.size() < count) {
                double along = (samples.size() + 0.5) * total / count;
                if (along >= end) {
                    break;
                }
                double at = edge.from + along - walked;
                samples.add(new Point(edge.east + edge.unitX * at, edge.height + edge.unitY * at, edge.south + edge.unitZ * at, edge.color));
            }
            walked = end;
        }
        return samples;
    }

    /// 一条棱在可见范围内的一段。
    private record Edge(double east, double height, double south, double unitX, double unitY, double unitZ,
                        double from, double to, Color color) {}

    private static @Nullable Edge edge(Segment segment, Location eye, double distance) {
        double unitX = segment.deltaX() / segment.length();
        double unitY = segment.deltaY() / segment.length();
        double unitZ = segment.deltaZ() / segment.length();
        double east = eye.getX() - segment.east();
        double height = eye.getY() - segment.height();
        double south = eye.getZ() - segment.south();
        double along = east * unitX + height * unitY + south * unitZ;
        double across = Math.max(0, east * east + height * height + south * south - along * along);
        double half = Math.sqrt(distance * distance - across);
        double from = Math.max(0, along - half);
        double to = Math.min(segment.length(), along + half);
        return from < to ? new Edge(segment.east(), segment.height(), segment.south(), unitX, unitY, unitZ,
                from, to, Color.fromRGB(segment.color())) : null;
    }

    private static @Nullable Edge edge(Box box, Location eye, double distance) {
        double[] start = {box.x(), box.y(), box.z()};
        double[] size = {box.sizeX(), box.sizeY(), box.sizeZ()};
        double[] center = {eye.getX(), eye.getY(), eye.getZ()};
        int axis = size[0] >= size[1] && size[0] >= size[2] ? 0 : size[1] >= size[2] ? 1 : 2;
        double across = 0;
        for (int i = 0; i < 3; i++) {
            if (i != axis) {
                // 只画细长的棱；面的高亮用粒子画会过密。
                if (size[i] >= 0.5) {
                    return null;
                }
                across += (start[i] - center[i]) * (start[i] - center[i]);
            }
        }
        double half = Math.sqrt(distance * distance - across);
        double from = Math.max(0, center[axis] - half - start[axis]);
        double to = Math.min(size[axis], center[axis] + half - start[axis]);
        // 距离太远时 half 是 NaN，比较结果为假。
        return from < to ? new Edge(box.x() + (axis == 0 ? 0 : box.sizeX() / 2), box.y() + (axis == 1 ? 0 : box.sizeY() / 2),
                box.z() + (axis == 2 ? 0 : box.sizeZ() / 2), axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0,
                from, to, color(box)) : null;
    }

    /// 没有指定发光颜色时，用方块本身的颜色。
    private static Color color(Box box) {
        return box.color() >= 0 ? Color.fromRGB(box.color()) : box.material().createBlockData().getMapColor();
    }
}
