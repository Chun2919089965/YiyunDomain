/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.DoubleStream;
import org.jspecify.annotations.Nullable;

/// 沿着边界贴着地面走的路线。光点和实线共用。
///
/// 每一格都用线正下方的真实高度，不取大概，也不看边界的另一侧，所以线不会悬空。
/// 形状只由地形决定，和玩家站在哪里无关：在世界里每 [#PIECE] 格分成一段，每一段总是算出同样的结果。
final class GroundPath {

    /// 这一格没有加载，不知道有多高。先不画，加载之后再补上。
    static final double UNKNOWN = Double.POSITIVE_INFINITY;
    /// 每这么多格算一段。
    static final int PIECE = 16;
    /// 每段两头多看几格，才知道头上的东西从哪里开始、到哪里结束。是 [#PIECE] 的整数倍。
    private static final int REACH = 2 * PIECE;
    /// 相邻两段高低差不超过这么多时，光点可以走过去，更大的是悬崖。
    private static final double STEP = 4;
    /// 突然变高、最多这么宽又变回来的是柱子，不跟着上去。
    private static final int POST = 2;
    private static final double BUMP = 1.5;
    /// 相邻两格高低差超过这么多，才可能是屋檐、桥这样悬在头上的东西。
    private static final double JUMP = 2;
    /// 上下两层都接得上时走下面，线不会挂在屋檐边上。
    private static final double OVERHEAD = 0.01;

    /// 一列地面。
    @FunctionalInterface
    interface Ground {
        /// 最上面一层。
        ///
        /// @return 站在上面时脚的高度；虚空为 `NaN`，没有加载时为 [#UNKNOWN]
        double at(int x, int z);

        /// 最上面一层是悬空的时候，它底下还有哪几层，从上到下。
        default List<Double> below(int x, int z) {
            return List.of();
        }
    }

    /// @param from 方块边缘的坐标
    record Run(int from, int to, double height) {
    }

    private final Ground ground;
    private final double level;
    private final Map<BorderLines.Edge, double[]> tops = new HashMap<>();
    private final Map<BorderLines.Edge, double[]> pieces = new HashMap<>();

    /// @param level 整条边都是虚空时画在什么高度
    GroundPath(Ground ground, double level) {
        this.ground = ground;
        this.level = level;
    }

    double surface(double east, double south) {
        double height = ground.at((int) Math.floor(east), (int) Math.floor(south));
        return Double.isFinite(height) ? height : level;
    }

    void invalidate(int east, int south) {
        invalidate(true, east, south);
        invalidate(false, south, east);
    }

    private void invalidate(boolean alongX, int along, int across) {
        int base = Math.floorDiv(along, PIECE) * PIECE;
        for (int inside = -1; inside <= 1; inside += 2) {
            int plane = inside == 1 ? across : across + 1;
            BorderLines.Edge edge = new BorderLines.Edge(alongX, plane, base, base + PIECE, inside);
            tops.remove(edge);
            for (int start = base - REACH; start <= base + REACH; start += PIECE) {
                pieces.remove(edge.part(start, start + PIECE));
            }
        }
    }

    /// 一条边，从头到尾，没有加载的地方空着。虚空接着旁边的高度。
    List<Run> along(BorderLines.Edge edge) {
        double[] heights = new double[edge.length()];
        for (int start = Math.floorDiv(edge.from(), PIECE) * PIECE; start < edge.to(); start += PIECE) {
            int from = Math.max(start, edge.from());
            int to = Math.min(start + PIECE, edge.to());
            System.arraycopy(piece(edge.part(start, start + PIECE)), from - start, heights, from - edge.from(), to - from);
        }
        fill(heights, level);
        List<Run> runs = new ArrayList<>();
        for (int start = 0; start < heights.length; ) {
            int end = start + 1;
            while (end < heights.length && heights[end] == heights[start]) {
                end++;
            }
            if (heights[start] != UNKNOWN) {
                runs.add(new Run(edge.from() + start, edge.from() + end, heights[start]));
            }
            start = end;
        }
        return runs;
    }

    /// 边上某一格的高度。
    ///
    /// @return 没有加载时为 `NaN`
    double height(BorderLines.Edge edge, int along) {
        List<Run> runs = along(edge.part(along, along + 1));
        return runs.isEmpty() ? Double.NaN : runs.getFirst().height();
    }

    private double[] piece(BorderLines.Edge piece) {
        double[] known = pieces.get(piece);
        if (known != null) {
            return known;
        }
        double[] window = new double[PIECE + 2 * REACH];
        for (int i = 0; i < window.length; i += PIECE) {
            int start = piece.from() - REACH + i;
            System.arraycopy(tops(piece.part(start, start + PIECE)), 0, window, i, PIECE);
        }
        double[] heights = Arrays.copyOfRange(withoutPosts(underneath(piece, window)), REACH, REACH + PIECE);
        fill(heights, Double.NaN);
        // 有没加载的地方时下次再看。
        if (Arrays.stream(window).noneMatch(height -> height == UNKNOWN)) {
            pieces.put(piece, heights);
        }
        return heights;
    }

    /// 相邻的几段都要看同样的格子，所以记下来。
    private double[] tops(BorderLines.Edge piece) {
        double[] known = tops.get(piece);
        if (known != null) {
            return known;
        }
        double[] found = new double[PIECE];
        for (int i = 0; i < PIECE; i++) {
            found[i] = ground.at(x(piece, piece.from() + i), z(piece, piece.from() + i));
        }
        if (Arrays.stream(found).noneMatch(height -> height == UNKNOWN)) {
            tops.put(piece, found);
        }
        return found;
    }

    /// 线画在领地自己这一侧，所以只看这一侧的地面。
    private static int x(BorderLines.Edge edge, int along) {
        return edge.alongX() ? along : own(edge);
    }

    private static int z(BorderLines.Edge edge, int along) {
        return edge.alongX() ? own(edge) : along;
    }

    private static int own(BorderLines.Edge edge) {
        return edge.inside() > 0 ? edge.plane() : edge.plane() - 1;
    }

    /// 屋檐、桥底下还有地面：选和两边接得上的那一层，也就是一路上升降最少的走法。
    /// 房子的墙一直到地面，要从墙上翻过去，所以走在屋顶上。
    private double[] underneath(BorderLines.Edge piece, double[] window) {
        double lowest = Arrays.stream(window).filter(Double::isFinite).min().orElse(Double.NaN);
        boolean jumps = false;
        for (int i = 1; i < window.length; i++) {
            jumps |= Double.isFinite(window[i]) && Math.abs(window[i] - window[i - 1]) > JUMP;
        }
        if (!jumps) {
            return window;
        }
        double[][] layers = new double[window.length][];
        boolean several = false;
        for (int i = 0; i < window.length; i++) {
            layers[i] = layers(piece, piece.from() - REACH + i, window[i], lowest);
            several |= layers[i].length > 1;
        }
        return several ? smoothest(window, layers) : window;
    }

    /// 一列里可以走的几层，从上到下。虚空和没有加载的是空的。
    private double[] layers(BorderLines.Edge piece, int along, double top, double lowest) {
        if (!Double.isFinite(top)) {
            return new double[0];
        }
        List<Double> below = top - lowest <= JUMP ? List.of() : ground.below(x(piece, along), z(piece, along));
        // 比哪里的地面都低的是矿洞。
        return DoubleStream.concat(DoubleStream.of(top), below.stream().mapToDouble(height -> height).filter(height -> height >= lowest - BUMP)).toArray();
    }

    /// 走到每一列的每一层，最少要升降多少；再从最后一列倒着找回来。
    private static double[] smoothest(double[] window, double[][] layers) {
        List<Layers> path = new ArrayList<>();
        for (int i = 0; i < layers.length; i++) {
            if (layers[i].length > 0) {
                path.add(Layers.after(path.isEmpty() ? null : path.getLast(), i, layers[i]));
            }
        }
        double[] chosen = window.clone();
        int layer = path.getLast().cheapest();
        for (Layers column : path.reversed()) {
            chosen[column.at()] = column.heights()[layer];
            layer = column.from()[layer];
        }
        return chosen;
    }

    /// @param costs 走到每一层最少要升降多少
    /// @param from  从上一列的哪一层过来
    private record Layers(int at, double[] heights, double[] costs, int[] from) {

        static Layers after(@Nullable Layers before, int at, double[] heights) {
            double[] costs = new double[heights.length];
            int[] from = new int[heights.length];
            for (int i = 0; i < heights.length; i++) {
                double least = before == null ? 0 : Double.MAX_VALUE;
                for (int j = 0; before != null && j < before.heights.length; j++) {
                    double cost = before.costs[j] + Math.abs(heights[i] - before.heights[j]);
                    if (cost < least) {
                        least = cost;
                        from[i] = j;
                    }
                }
                costs[i] = least + (i < heights.length - 1 ? OVERHEAD : 0);
            }
            return new Layers(at, heights, costs, from);
        }

        int cheapest() {
            int best = 0;
            for (int i = 1; i < costs.length; i++) {
                best = costs[i] < costs[best] ? i : best;
            }
            return best;
        }
    }

    private static double[] withoutPosts(double[] found) {
        double[] heights = found.clone();
        for (int i = 1; i < found.length; i++) {
            if (!Double.isFinite(found[i]) || !(found[i] - found[i - 1] > BUMP)) {
                continue;
            }
            for (int end = i + 1; end <= i + POST && end < found.length; end++) {
                if (Math.abs(found[end] - found[i - 1]) <= BUMP) {
                    Arrays.fill(heights, i, end, found[i - 1]);
                    break;
                }
            }
        }
        return heights;
    }

    /// 虚空接着前面的高度，开头的接着后面的。
    ///
    /// @param none 哪里都没有地面时
    private static void fill(double[] heights, double none) {
        double last = Arrays.stream(heights).filter(Double::isFinite).findFirst().orElse(none);
        for (int i = 0; i < heights.length; i++) {
            if (Double.isNaN(heights[i])) {
                heights[i] = last;
            } else if (heights[i] != UNKNOWN) {
                last = heights[i];
            }
        }
    }

    /// 两段是否首尾相接、可以走过去。
    static boolean isJoined(Run left, Run right) {
        return left.to() == right.from() && Math.abs(left.height() - right.height()) <= STEP;
    }
}
