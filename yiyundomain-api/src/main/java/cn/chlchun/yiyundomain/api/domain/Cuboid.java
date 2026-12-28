/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.domain;

import org.jspecify.annotations.Nullable;

/// 以方块坐标表示的长方体，**两端都是闭区间**：`minX..maxX` 都属于这个长方体。
///
/// 和 Dominion 的半开区间 `[min, max)` 不同，这里 `sizeX = maxX - minX + 1`。
public record Cuboid(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    public Cuboid {
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException("min 必须不大于 max: " + minX + "," + minY + "," + minZ
                    + " -> " + maxX + "," + maxY + "," + maxZ);
        }
    }

    /// 用任意两个对角点构造，会自动排序。
    public static Cuboid ofCorners(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Cuboid(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
    }

    public int sizeX() {
        return maxX - minX + 1;
    }

    public int sizeY() {
        return maxY - minY + 1;
    }

    public int sizeZ() {
        return maxZ - minZ + 1;
    }

    public int size(Axis axis) {
        return switch (axis) {
            case X -> sizeX();
            case Y -> sizeY();
            case Z -> sizeZ();
        };
    }

    /// 方块数。
    public long volume() {
        return (long) sizeX() * sizeY() * sizeZ();
    }

    /// 底面积（X × Z）。
    public long area() {
        return (long) sizeX() * sizeZ();
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public boolean containsXZ(int east, int south) {
        return east >= minX && east <= maxX && south >= minZ && south <= maxZ;
    }

    public Cuboid withHeight(int bottom, int top) {
        return bottom == minY && top == maxY ? this : new Cuboid(minX, bottom, minZ, maxX, top, maxZ);
    }

    /// 是否完全包含另一个长方体（边界重合也算包含）。
    public boolean encloses(Cuboid other) {
        return other.minX >= minX && other.maxX <= maxX
                && other.minY >= minY && other.maxY <= maxY
                && other.minZ >= minZ && other.maxZ <= maxZ;
    }

    public boolean intersects(Cuboid other) {
        return other.minX <= maxX && other.maxX >= minX
                && other.minY <= maxY && other.maxY >= minY
                && other.minZ <= maxZ && other.maxZ >= minZ;
    }

    /// 两个长方体的交集；不相交时返回 `null`。
    public @Nullable Cuboid intersection(Cuboid other) {
        if (!intersects(other)) {
            return null;
        }
        return new Cuboid(Math.max(minX, other.minX), Math.max(minY, other.minY), Math.max(minZ, other.minZ),
                Math.min(maxX, other.maxX), Math.min(maxY, other.maxY), Math.min(maxZ, other.maxZ));
    }

    /// 某个面所在的坐标，例如 `EAST` 返回 `maxX`。
    public int coordinate(Face face) {
        return switch (face) {
            case EAST -> maxX;
            case WEST -> minX;
            case UP -> maxY;
            case DOWN -> minY;
            case SOUTH -> maxZ;
            case NORTH -> minZ;
        };
    }

    /// 把某个面设到指定坐标。
    ///
    /// @throws IllegalArgumentException 结果长方体的 min 大于 max
    public Cuboid withFace(Face face, int coordinate) {
        return switch (face) {
            case EAST -> new Cuboid(minX, minY, minZ, coordinate, maxY, maxZ);
            case WEST -> new Cuboid(coordinate, minY, minZ, maxX, maxY, maxZ);
            case UP -> new Cuboid(minX, minY, minZ, maxX, coordinate, maxZ);
            case DOWN -> new Cuboid(minX, coordinate, minZ, maxX, maxY, maxZ);
            case SOUTH -> new Cuboid(minX, minY, minZ, maxX, maxY, coordinate);
            case NORTH -> new Cuboid(minX, minY, coordinate, maxX, maxY, maxZ);
        };
    }

    /// 沿外法线方向推拉某个面：正数向外扩，负数向内缩。
    public Cuboid moveFace(Face face, int outwardDelta) {
        return withFace(face, coordinate(face) + face.direction() * outwardDelta);
    }

    /// 水平方向四周各扩 `horizontal` 格，竖直方向上下各扩 `vertical` 格（负数表示收缩）。
    public Cuboid expand(int horizontal, int vertical) {
        return new Cuboid(minX - horizontal, minY - vertical, minZ - horizontal,
                maxX + horizontal, maxY + vertical, maxZ + horizontal);
    }

    /// 两个长方体在水平方向上的间距：中间隔着的方块数，取 X、Z 两个方向中较大的一个
    /// （切比雪夫距离）。相交或贴边时为 0。
    public int horizontalGap(Cuboid other) {
        int gapX = Math.max(0, Math.max(other.minX - maxX - 1, minX - other.maxX - 1));
        int gapZ = Math.max(0, Math.max(other.minZ - maxZ - 1, minZ - other.maxZ - 1));
        return Math.max(gapX, gapZ);
    }

    public int minChunkX() {
        return minX >> 4;
    }

    public int maxChunkX() {
        return maxX >> 4;
    }

    public int minChunkZ() {
        return minZ >> 4;
    }

    public int maxChunkZ() {
        return maxZ >> 4;
    }
}
