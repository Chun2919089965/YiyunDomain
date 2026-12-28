/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import cn.chlchun.yiyundomain.api.domain.Cuboid;

/// 一个碰撞箱真正占到的格子。
final class Occupied {

    /// 探出去不到这么多的不算：模型常常比一格略大，紧挨着边界放在自己这边不应该被拦。
    private static final double MARGIN = 0.1;

    private Occupied() {
    }

    static Cuboid cells(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return new Cuboid(low(minX, maxX), low(minY, maxY), low(minZ, maxZ), high(minX, maxX), high(minY, maxY), high(minZ, maxZ));
    }

    /// 比两边的余量还薄的，看它的中间在哪一格。
    private static int low(double min, double max) {
        return (int) Math.floor(Math.min(min + MARGIN, (min + max) / 2));
    }

    private static int high(double min, double max) {
        double middle = (min + max) / 2;
        return max - MARGIN <= middle ? (int) Math.floor(middle) : (int) Math.ceil(max - MARGIN) - 1;
    }
}
