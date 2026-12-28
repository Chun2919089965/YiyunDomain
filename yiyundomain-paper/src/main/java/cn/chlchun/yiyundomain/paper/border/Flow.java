/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.ArrayList;
import java.util.List;

/// 沿着边界流动的光点：什么时候、从哪里、到哪里。只有坐标计算。
///
/// 一颗光点连续走一段，到头时由下一颗接上，看上去是一串不断向前的点；各段接力的时刻错开，不会一起发送。
/// 每 [#COMET] 颗是一组，领头的最亮，后面换成更深的颜色，像一颗颗拖着尾巴的流星。
/// 远处一颗点走得更远、间隔更大，边界画得长，发送的数量却差不多。
final class Flow {

    /// 每 tick 走多少格。
    static final double SPEED = 0.07;
    /// 前后两颗点的间隔。
    static final double GAP = 0.8;
    /// 一颗点走多远。不是间隔的整数倍，各段接力的时刻才会错开。
    static final double STRIDE = 2.7;
    /// 远处的点走多远，正好是近处的两段。
    static final double FAR_STRIDE = 2 * STRIDE;
    /// 比这更远的算远处，只画一半的点。
    static final double FAR = 24;
    /// 几颗点一组。
    static final int COMET = 8;
    /// 比地面高一点，草和雪挡不住。
    static final double LIFT = 0.3;

    private static final double WAVE_SPEED = 0.6;
    static final double WAVE_REACH = 16;
    private static final int WAVE_TICKS = 26;
    /// 圆形波纹在高处散开多远；贴着地面穿过时小一些，离地越高越大。
    static final double RIPPLE_REACH = 7;
    private static final double LOW_RIPPLE_REACH = 4;
    private static final double RIPPLE_SPEED = 0.35;
    /// 波纹的圆心比脚高多少，大约在身体中间。
    static final double BODY = 1;
    /// 离地面的线这么远，就看不清画在线上的光点了，改画在玩家的高度。
    private static final double HIGH = 5;
    /// 线在头上（屋顶、桥面）时，更近就看不到了。
    private static final double OVERHEAD = 2;
    private static final double FLASH_REACH = 6;
    private static final int FLASH_TICKS = 14;
    private static final int FLASH_PAUSE = 18;
    private static final double LAP_TICKS = 70;
    private static final int LAP_POINTS = 200;
    private static final int LAP_LIFE = 30;

    private Flow() {
    }

    /// 接力的一段：光点从起点走到终点。
    ///
    /// @param at    起点在路上的位置，决定什么时候发送
    /// @param every 每几颗画一颗
    record Hop(double x, double y, double z, double toX, double toY, double toZ, double at, int every, double speed, double step) {

        double length() {
            return Math.abs(toX - x) + Math.abs(toY - y) + Math.abs(toZ - z);
        }

        int ticks() {
            return ticks(length());
        }

        private int ticks(double distance) {
            return Math.max(1, (int) Math.round(distance / speed));
        }

        /// 平均每秒发送几颗。
        double rate() {
            return 20 * speed / step;
        }

        double distance(double fromX, double fromZ) {
            return Math.hypot(x - fromX, z - fromZ);
        }

        /// 这段时间里走到起点的那一颗。
        ///
        /// @param send 编号、从起点走到终点用几 tick。同一颗点在前后各段的编号相同
        void due(long tick, int span, Send send) {
            double number = Math.floor((at - tick * speed) / step);
            if (number != Math.floor((at - (tick + span) * speed) / step)) {
                send.dot((long) number * every, x, y, z, ticks());
            }
        }

        /// 已经走在路上的那些。刚出现时一起补上，不用等光点从起点慢慢走满。
        void fill(long tick, Send send) {
            double length = length();
            for (double number = Math.floor((at - tick * speed) / step) + 1; number * step + tick * speed < at + length; number++) {
                double done = (number * step + tick * speed - at) / length;
                send.dot((long) number * every, x + (toX - x) * done, y + (toY - y) * done, z + (toZ - z) * done, ticks(length * (1 - done)));
            }
        }
    }

    @FunctionalInterface
    interface Send {
        void dot(long number, double x, double y, double z, int ticks);
    }

    /// 只发送一次的光点。
    ///
    /// @param delay 多少 tick 之后发送
    /// @param ticks 从起点走到终点用多久，到达后消失
    /// @param light 有多亮，见 [Paint#shade(double)]
    record Spark(int delay, double x, double y, double z, double toX, double toY, double toZ, int ticks, double light) {
    }

    private static Hop hop(BorderLines.Edge edge, double along, double y, double toAlong, double toY, double at, int every,
                           BorderConfig.Particles style) {
        double speed = style.speed() / 20;
        double step = style.near().spacing() * every;
        return edge.alongX() ? new Hop(along, y + LIFT, edge.plane(), toAlong, toY + LIFT, edge.plane(), at, every, speed, step)
                : new Hop(edge.plane(), y + LIFT, along, edge.plane(), toY + LIFT, toAlong, at, every, speed, step);
    }

    private static Spark spark(BorderLines.Edge edge, int delay, double along, double y, double toAlong, double toY, int ticks, double light) {
        return edge.alongX() ? new Spark(delay, along, y, edge.plane(), toAlong, toY, edge.plane(), ticks, light)
                : new Spark(delay, edge.plane(), y, along, edge.plane(), toY, toAlong, ticks, light);
    }

    /// 一条边上的接力，沿着台阶上下，遇到悬崖断开。
    ///
    /// @param x 玩家的位置，离他远的地方画得稀一些
    static List<Hop> hops(BorderLines.Edge edge, List<GroundPath.Run> runs, double x, double z) {
        return hops(edge, runs, x, z, new BorderConfig.Particles(true, SPEED * 20,
                new BorderConfig.Near((int) FAR, GAP, STRIDE), new BorderConfig.Far(2 * GAP, FAR_STRIDE)));
    }

    static List<Hop> hops(BorderLines.Edge edge, List<GroundPath.Run> runs, double x, double z, BorderConfig.Particles style) {
        double nearStride = style.near().travelDistance();
        double farStride = style.far().travelDistance();
        int every = (int) Math.round(style.far().spacing() / style.near().spacing());
        int sign = edge.ascending() ? 1 : -1;
        List<GroundPath.Run> path = sign > 0 ? runs : runs.reversed();
        List<Hop> hops = new ArrayList<>();
        for (int i = 0; i < path.size(); i++) {
            GroundPath.Run run = path.get(i);
            // 位置按坐标算，走动时截取的范围变了，光点也不会跳。
            double at = sign * (double) (sign > 0 ? run.from() : run.to());
            double end = sign * (double) (sign > 0 ? run.to() : run.from());
            while (at < end - 1e-6) {
                double cell = Math.floor(at / farStride + 1e-6);
                boolean far = Math.hypot(edge.across(x, z), sign * (cell + 0.5) * farStride - edge.along(x, z)) > style.near().distance();
                double stride = far ? farStride : nearStride;
                double next = Math.min(end, (Math.floor(at / stride + 1e-6) + 1) * stride);
                hops.add(hop(edge, sign * at, run.height(), sign * next, run.height(), at, far ? every : 1, style));
                at = next;
            }
            GroundPath.Run following = i + 1 < path.size() ? path.get(i + 1) : null;
            if (following != null && (sign > 0 ? GroundPath.isJoined(run, following) : GroundPath.isJoined(following, run))) {
                hops.add(hop(edge, sign * end, run.height(), sign * end, following.height(), end, hops.getLast().every(), style));
            }
        }
        return hops;
    }

    /// 在这个高度看不看得清画在线上的光点。
    ///
    /// @param feet 脚的高度
    /// @param line 线的高度
    static boolean isAway(double feet, double line) {
        return feet - line >= HIGH || line - feet >= OVERHEAD;
    }

    /// 从四周穿过边界。圆形波纹先从身体向外散开，碰到地面之后，光点再顺着地面往两边跑，连成一个动作。
    /// 离地越高，波纹越大，地面上的那一段越晚、越淡；高到看不清地面时只有波纹。
    ///
    /// @param line 穿过的地方，线的高度
    static List<Spark> cross(Cuboid bounds, Crossing at, BorderLines.Edge edge, List<GroundPath.Run> runs, double line, Open open) {
        double height = Math.max(0, at.y() - line);
        if (isAway(at.y(), line)) {
            return ripple(bounds, at, RIPPLE_REACH, open);
        }
        double faded = height / HIGH;
        List<Spark> sparks = new ArrayList<>(ripple(bounds, at, LOW_RIPPLE_REACH + (RIPPLE_REACH - LOW_RIPPLE_REACH) * faded, open));
        int delay = (int) ((height + BODY) / RIPPLE_SPEED);
        for (Spark spark : wave(edge, runs, edge.along(at.x(), at.z()), WAVE_REACH * (1 - faded / 2))) {
            sparks.add(new Spark(spark.delay() + delay, spark.x(), spark.y(), spark.z(), spark.toX(), spark.toY(), spark.toZ(),
                    spark.ticks(), spark.light() * (1 - faded / 2)));
        }
        return sparks;
    }

    /// 贴着地面，从穿过的地方向两边散开，一边走一边升起来，离得越远颜色越深。
    static List<Spark> wave(BorderLines.Edge edge, List<GroundPath.Run> runs, double crossing, double reach) {
        List<Spark> sparks = new ArrayList<>();
        for (GroundPath.Run run : runs) {
            for (double along = run.from() + 0.3; along < run.to(); along += 0.6) {
                double distance = Math.abs(along - crossing);
                if (distance <= reach) {
                    double to = Math.clamp(along + (along < crossing ? -0.9 : 0.9), run.from(), run.to());
                    int delay = (int) (distance / WAVE_SPEED);
                    double low = run.height() + LIFT;
                    double light = 1 - distance / reach;
                    sparks.add(spark(edge, delay, along, low, to, low + 0.5, WAVE_TICKS, light));
                    sparks.add(spark(edge, delay, along, low + 0.7, to, low + 1.4, WAVE_TICKS, light));
                }
            }
        }
        return sparks;
    }

    /// 面上的一点看不看得见：两侧都是实心方块时看不见。
    @FunctionalInterface
    interface Open {
        boolean test(Face face, double x, double y, double z);
    }

    /// 在穿过的那个面上像水波一样一圈圈散开，不超出领地，也不画进地里、墙里。
    static List<Spark> ripple(Cuboid bounds, Crossing at, double reach, Open open) {
        // 面上的两个方向：顶面、底面是 X 和 Z，四周是水平方向和 Y。
        boolean sideways = at.isSideways();
        boolean alongX = !sideways || at.face() == Face.NORTH || at.face() == Face.SOUTH;
        double lowU = alongX ? bounds.minX() : bounds.minZ();
        double highU = 1.0 + (alongX ? bounds.maxX() : bounds.maxZ());
        double lowV = sideways ? bounds.minY() : bounds.minZ();
        double highV = 1.0 + (sideways ? bounds.maxY() : bounds.maxZ());
        double u = alongX ? at.x() : at.z();
        double v = sideways ? Math.clamp(at.y() + BODY, lowV, highV) : at.z();
        List<Spark> sparks = new ArrayList<>();
        for (double radius = 0.8; radius <= reach; radius += 1.2) {
            int count = (int) Math.ceil(2 * Math.PI * radius / 0.9);
            for (int i = 0; i < count; i++) {
                double angle = 2 * Math.PI * i / count;
                double fromU = u + Math.cos(angle) * radius;
                double fromV = v + Math.sin(angle) * radius;
                if (fromU < lowU || fromU > highU || fromV < lowV || fromV > highV) {
                    continue;
                }
                double toU = Math.clamp(u + Math.cos(angle) * (radius + 0.9), lowU, highU);
                double toV = Math.clamp(v + Math.sin(angle) * (radius + 0.9), lowV, highV);
                int delay = (int) (radius / RIPPLE_SPEED);
                double light = 1 - radius / RIPPLE_REACH;
                Spark spark = !sideways ? new Spark(delay, fromU, at.y(), fromV, toU, at.y(), toV, WAVE_TICKS, light)
                        : alongX ? new Spark(delay, fromU, fromV, at.z(), toU, toV, at.z(), WAVE_TICKS, light)
                        : new Spark(delay, at.x(), fromV, fromU, at.x(), toV, toU, WAVE_TICKS, light);
                if (open.test(at.face(), spark.x(), spark.y(), spark.z())) {
                    sparks.add(spark);
                }
            }
        }
        return sparks;
    }

    /// 被拦下：面前的一小段闪两下。
    static List<Spark> flash(BorderLines.Edge edge, List<GroundPath.Run> runs, double center) {
        List<Spark> sparks = new ArrayList<>();
        for (GroundPath.Run run : runs) {
            for (double along = run.from() + 0.3; along < run.to(); along += 0.6) {
                if (Math.abs(along - center) <= FLASH_REACH) {
                    double light = 1 - Math.abs(along - center) / FLASH_REACH;
                    for (int delay : new int[] {0, FLASH_PAUSE}) {
                        for (double y : new double[] {run.height() + LIFT, run.height() + LIFT + 1}) {
                            sparks.add(spark(edge, delay, along, y, along, y, FLASH_TICKS, light));
                        }
                    }
                }
            }
        }
        return sparks;
    }

    /// 圈好了一块地：绕着边界跑一圈。边按顺时针给出。
    static List<Spark> lap(List<BorderLines.Edge> edges, List<List<GroundPath.Run>> runs) {
        double total = edges.stream().mapToDouble(BorderLines.Edge::length).sum();
        double spacing = Math.max(0.8, total / LAP_POINTS);
        double speed = Math.max(0.8, total / LAP_TICKS);
        List<Spark> sparks = new ArrayList<>();
        double before = 0;
        for (int i = 0; i < edges.size(); i++) {
            BorderLines.Edge edge = edges.get(i);
            boolean ascending = edge.ascending();
            for (GroundPath.Run run : runs.get(i)) {
                for (double along = Math.ceil(run.from() / spacing) * spacing; along < run.to(); along += spacing) {
                    double passed = before + (ascending ? along - edge.from() : edge.to() - along);
                    double to = Math.clamp(along + (ascending ? 1.2 : -1.2), run.from(), run.to());
                    double y = run.height() + LIFT;
                    // 跑在前面的最亮，和流动的光点一样一组一组的。
                    double light = 1 - (sparks.size() % COMET) / (COMET - 1.0);
                    sparks.add(spark(edge, (int) (passed / speed), along, y, to, y, LAP_LIFE, light));
                }
            }
            before += edge.length();
        }
        return sparks;
    }
}
