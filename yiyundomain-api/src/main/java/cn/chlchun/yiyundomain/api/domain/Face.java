/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.domain;

/// 长方体的六个面。
///
/// `direction` 是面的外法线方向：`+1` 表示该面在坐标较大的一侧（东、上、南），
/// `-1` 表示在坐标较小的一侧（西、下、北）。
public enum Face {
    EAST(Axis.X, 1),
    WEST(Axis.X, -1),
    UP(Axis.Y, 1),
    DOWN(Axis.Y, -1),
    SOUTH(Axis.Z, 1),
    NORTH(Axis.Z, -1);

    private final Axis axis;
    private final int direction;

    Face(Axis axis, int direction) {
        this.axis = axis;
        this.direction = direction;
    }

    public Axis axis() {
        return axis;
    }

    /// 外法线方向，`+1` 或 `-1`。
    public int direction() {
        return direction;
    }

    public Face opposite() {
        return switch (this) {
            case EAST -> WEST;
            case WEST -> EAST;
            case UP -> DOWN;
            case DOWN -> UP;
            case SOUTH -> NORTH;
            case NORTH -> SOUTH;
        };
    }
}
