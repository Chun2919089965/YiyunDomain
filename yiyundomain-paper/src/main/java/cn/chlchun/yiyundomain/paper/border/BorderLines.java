/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.geometry.ShapeBoundary.Wall;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/// 从上往下看，领地的四条边。只有坐标计算。
final class BorderLines {

    /// 截取附近一段时对齐到这么多格，走动时线的两端不会跟着抖。
    private static final int GRID = 4;

    private BorderLines() {
    }

    /// 一条边，或者其中一段。坐标是方块的边缘，`to` 比最后一格大 1。
    ///
    /// @param alongX 沿 X 方向；否则沿 Z 方向
    /// @param plane  另一个方向上的坐标
    /// @param inside 领地在坐标变大的一侧为 1，变小的一侧为 -1
    record Edge(boolean alongX, int plane, int from, int to, int inside) {

        int length() {
            return to - from;
        }

        Edge part(int start, int end) {
            return new Edge(alongX, plane, start, end, inside);
        }

        /// 从上往下看，沿着边界顺时针走时，坐标是变大还是变小。光点都朝这个方向流。
        boolean ascending() {
            return alongX == inside > 0;
        }

        double along(double x, double z) {
            return alongX ? x : z;
        }

        double across(double x, double z) {
            return Math.abs((alongX ? z : x) - plane);
        }

        /// 这个角是不是它的一头。
        boolean touches(Corner corner) {
            return plane == (alongX ? corner.z() : corner.x());
        }

        boolean contains(Edge part) {
            return alongX == part.alongX && plane == part.plane && from <= part.from && to >= part.to;
        }

        /// 离这一段最近的距离。
        double distance(double x, double z) {
            double along = along(x, z);
            return Math.hypot(across(x, z), Math.max(0, Math.max(from - along, along - to)));
        }
    }

    /// @param insideX 领地在这个角的哪一侧，和 [Edge#inside] 相同
    record Corner(int x, int z, int insideX, int insideZ) {
        double distance(double toX, double toZ) {
            return Math.hypot(x - toX, z - toZ);
        }
    }

    /// 顺时针排列：北、东、南、西。
    static List<Edge> edges(Cuboid b) {
        int east = b.maxX() + 1;
        int south = b.maxZ() + 1;
        return List.of(new Edge(true, b.minZ(), b.minX(), east, 1), new Edge(false, east, b.minZ(), south, -1),
                new Edge(true, south, b.minX(), east, -1), new Edge(false, b.minX(), b.minZ(), south, 1));
    }

    /// 四周的一个面，从上往下看是哪条边。
    static Edge edge(Cuboid b, Face side) {
        return edges(b).get(switch (side) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            case UP, DOWN -> throw new IllegalArgumentException("不是四周的面: " + side);
        });
    }

    /// 从西北角开始顺时针排列。
    static List<Corner> corners(Cuboid b) {
        int east = b.maxX() + 1;
        int south = b.maxZ() + 1;
        return List.of(new Corner(b.minX(), b.minZ(), 1, 1), new Corner(east, b.minZ(), -1, 1),
                new Corner(east, south, -1, -1), new Corner(b.minX(), south, 1, -1));
    }

    /// 玩家附近的几段。
    ///
    /// @param across 离边多远以内才算
    /// @param reach  沿着边向两侧各取多远
    static List<Edge> near(List<Edge> edges, double x, double z, double across, double reach) {
        return edges.stream().filter(edge -> edge.across(x, z) <= across).flatMap(edge -> window(edge, x, z, reach)).toList();
    }

    /// 一块领地要画的边：不大的画完整一圈，才看得出是一块地；很大的只画附近一段。
    ///
    /// @param whole 两个方向都不超过这么长时画完整一圈
    static List<Edge> around(Cuboid b, double x, double z, double reach, int whole) {
        List<Edge> edges = edges(b);
        return b.sizeX() <= whole && b.sizeZ() <= whole ? edges : near(edges, x, z, reach, reach);
    }

    static Edge edge(Wall wall) {
        return new Edge(wall.alongX(), (int) wall.plane(), (int) wall.from(), (int) wall.to(), wall.inside() < 0 ? -1 : 1);
    }

    static @Nullable Edge visible(Edge edge, Cuboid bounds, double east, double south, double reach, int whole) {
        if (bounds.sizeX() <= whole && bounds.sizeZ() <= whole) { return edge; }
        if (edge.across(east, south) > reach) { return null; }
        return window(edge, east, south, reach).findFirst().orElse(null);
    }

    static Stream<Edge> window(Edge edge, double x, double z, double reach) {
        double along = edge.along(x, z);
        int from = Math.max(edge.from(), (int) Math.floor((along - reach) / GRID) * GRID);
        int to = Math.min(edge.to(), (int) Math.ceil((along + reach) / GRID) * GRID);
        return from < to ? Stream.of(edge.part(from, to)) : Stream.empty();
    }

    /// 从上往下看，离边界还有多远；在里面和外面都是正数。
    static double gap(Cuboid bounds, double x, double z) {
        double west = bounds.minX() - x;
        double east = x - (bounds.maxX() + 1.0);
        double north = bounds.minZ() - z;
        double south = z - (bounds.maxZ() + 1.0);
        double outX = Math.max(west, east);
        double outZ = Math.max(north, south);
        return outX <= 0 && outZ <= 0 ? -Math.max(outX, outZ) : Math.hypot(Math.max(outX, 0), Math.max(outZ, 0));
    }

    /// 从上往下看，是否在里面。
    static boolean isInside(Cuboid bounds, double x, double z) {
        return x >= bounds.minX() && x < bounds.maxX() + 1.0 && z >= bounds.minZ() && z < bounds.maxZ() + 1.0;
    }

    /// 一段边界，以及它属于谁。两块领地紧贴时是同一段，有两种颜色。
    record Strand(Edge edge, List<Paint> paints, BorderScene.@Nullable Shape owner, boolean divider) {
        Strand(Edge edge, List<Paint> paints) {
            this(edge, paints, null, false);
        }

        Strand(Edge edge, Paint paint) {
            this(edge, List.of(paint));
        }
    }

    /// 把落在同一条线上的边合成互不重叠的几段，每一段都在传入的某一条边以内。
    static List<Strand> merge(List<Strand> edges) {
        record Line(boolean alongX, int plane) {}
        Map<Line, List<Strand>> lines = new LinkedHashMap<>();
        edges.forEach(strand -> lines.computeIfAbsent(new Line(strand.edge().alongX(), strand.edge().plane()), _ -> new ArrayList<>()).add(strand));
        List<Strand> merged = new ArrayList<>();
        for (List<Strand> line : lines.values()) {
            if (line.size() == 1) {
                merged.add(line.getFirst());
                continue;
            }
            int[] cuts = new int[line.size() * 2];
            int offset = 0;
            for (Strand strand : line) {
                cuts[offset++] = strand.edge().from();
                cuts[offset++] = strand.edge().to();
            }
            Arrays.sort(cuts);
            Strand last = null;
            Strand lastSource = null;
            for (int index = 1; index < cuts.length; index++) {
                int from = cuts[index - 1];
                int to = cuts[index];
                if (from == to) {
                    continue;
                }
                Strand source = null;
                List<Paint> paints = List.of();
                for (Strand candidate : line) {
                    if (candidate.edge().from() > from || candidate.edge().to() < to) {
                        continue;
                    }
                    if (source == null || source.divider() && !candidate.divider()) {
                        source = candidate;
                        paints = source.paints();
                    } else if (!candidate.divider()) {
                        for (Paint paint : candidate.paints()) {
                            if (paint != paints.getFirst()) {
                                paints = List.of(paints.getFirst(), paint);
                                break;
                            }
                        }
                    }
                    if (paints.size() == 2) {
                        break;
                    }
                }
                if (source == null) {
                    last = null;
                    continue;
                }
                // 并排的两块领地颜色相同也不接起来：它们各自展开和收回。
                if (last != null && source == lastSource && last.paints().equals(paints)) {
                    merged.removeLast();
                    from = last.edge().from();
                }
                Strand next = new Strand(source.edge().part(from, to), paints, source.owner(), source.divider());
                merged.add(next);
                last = next;
                lastSource = source;
            }
        }
        return merged;
    }

    /// 已经画过的边。父子领地在同一侧共用一段边界时，后画的跳过它；边界两侧各画各的。
    static final class Covered {

        /// 按所在的直线分开存放。
        private final Map<Edge, List<Edge>> taken = new HashMap<>();

        /// 这条边里还没有画过的部分。
        List<Edge> left(Edge edge) {
            List<Edge> left = List.of(edge);
            for (Edge other : taken.getOrDefault(edge.part(0, 0), List.of())) {
                if (other.from() < edge.to() && other.to() > edge.from()) {
                    left = left.stream().flatMap(part -> without(part, other)).toList();
                }
            }
            return left;
        }

        void add(Edge edge) {
            List<Edge> line = taken.computeIfAbsent(edge.part(0, 0), _ -> new ArrayList<>());
            // 山地上每一格都是单独的一段，接着上一段的合并起来。
            boolean joined = !line.isEmpty() && line.getLast().to() == edge.from();
            line.add(joined ? edge.part(line.removeLast().from(), edge.to()) : edge);
        }

        private static Stream<Edge> without(Edge part, Edge other) {
            if (other.to() <= part.from() || other.from() >= part.to()) {
                return Stream.of(part);
            }
            Stream.Builder<Edge> rest = Stream.builder();
            if (other.from() > part.from()) {
                rest.add(part.part(part.from(), other.from()));
            }
            if (other.to() < part.to()) {
                rest.add(part.part(other.to(), part.to()));
            }
            return rest.build();
        }
    }
}
