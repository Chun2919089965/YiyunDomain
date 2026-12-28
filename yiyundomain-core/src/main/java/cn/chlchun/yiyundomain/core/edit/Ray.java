/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.edit;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import org.jspecify.annotations.Nullable;

/// 玩家视线：起点（眼睛位置）加单位方向向量。
public record Ray(double x, double y, double z, double dx, double dy, double dz) {

    private static final double EPSILON = 1.0e-9;

    /// 视线穿过长方体的一段，距离按 `dx`、`dy`、`dz` 的长度为单位；站在里面时 `near` 是负数。
    private record Crossing(double near, @Nullable Face entered, @Nullable Face left) {
    }

    /// 视线指着长方体的哪个面：站在外面时是最先碰到的面，站在里面时是穿出的面。没有指着时返回 `null`。
    public @Nullable Face face(Cuboid box) {
        return face(box, false);
    }

    public @Nullable Face face(Cuboid box, boolean flat) {
        Crossing crossing = crossing(box, flat);
        return crossing == null ? null : crossing.near() >= 0 ? crossing.entered() : crossing.left();
    }

    /// 多远之后进入长方体；已经在里面时是 0，碰不到时是无穷大。
    public double distance(Cuboid box) {
        return distance(box, false);
    }

    public double distance(Cuboid box, boolean flat) {
        Crossing crossing = crossing(box, flat);
        return crossing == null ? Double.POSITIVE_INFINITY : Math.max(0, crossing.near());
    }

    private @Nullable Crossing crossing(Cuboid box, boolean flat) {
        double near = Double.NEGATIVE_INFINITY;
        double far = Double.POSITIVE_INFINITY;
        Face nearFace = null;
        Face farFace = null;
        for (Axis axis : Axis.values()) {
            if (flat && axis == Axis.Y) { continue; }
            double origin = origin(axis);
            double direction = direction(axis);
            double low = low(box, axis);
            double high = high(box, axis);
            if (Math.abs(direction) < EPSILON) {
                if (origin < low || origin > high) {
                    return null;
                }
                continue;
            }
            boolean positive = direction > 0;
            double enter = ((positive ? low : high) - origin) / direction;
            double exit = ((positive ? high : low) - origin) / direction;
            if (enter > near) {
                near = enter;
                nearFace = face(axis, !positive);
            }
            if (exit < far) {
                far = exit;
                farFace = face(axis, positive);
            }
        }
        return near > far || far < 0 ? null : new Crossing(near, nearFace, farFace);
    }

    private double origin(Axis axis) {
        return switch (axis) {
            case X -> x;
            case Y -> y;
            case Z -> z;
        };
    }

    private double direction(Axis axis) {
        return switch (axis) {
            case X -> dx;
            case Y -> dy;
            case Z -> dz;
        };
    }

    private static double low(Cuboid box, Axis axis) {
        return switch (axis) {
            case X -> box.minX();
            case Y -> box.minY();
            case Z -> box.minZ();
        };
    }

    private static double high(Cuboid box, Axis axis) {
        return switch (axis) {
            case X -> box.maxX() + 1.0;
            case Y -> box.maxY() + 1.0;
            case Z -> box.maxZ() + 1.0;
        };
    }

    static Face face(Axis axis, boolean positive) {
        return switch (axis) {
            case X -> positive ? Face.EAST : Face.WEST;
            case Y -> positive ? Face.UP : Face.DOWN;
            case Z -> positive ? Face.SOUTH : Face.NORTH;
        };
    }
}
