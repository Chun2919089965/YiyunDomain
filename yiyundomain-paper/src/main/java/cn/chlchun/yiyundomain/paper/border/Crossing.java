/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.edit.Ray;
import org.jspecify.annotations.Nullable;

/// 玩家从领地的哪个面、哪个位置穿过。只有坐标计算。
///
/// @param y 穿过时脚的高度；从顶面、底面穿过时就是那个面
record Crossing(Face face, double x, double y, double z) {

    /// 两次移动之间最多走这么远；更远的是传送，不知道从哪里过来。
    private static final double FARTHEST = 10;

    /// 玩家脚的位置。
    record Point(double x, double y, double z) {
    }

    /// 沿着走过的这一小段，找出穿过的位置。跑得再快也是真正穿过的那一点，不是停下来的地方。
    ///
    /// @param entering 走进去；否则是走出来
    /// @return 这一段没有穿过领地的面时为空
    static @Nullable Crossing between(Cuboid bounds, Point from, Point to, boolean entering) {
        // 总是从外面往里看，先碰到的就是穿过的面。
        Point outside = entering ? from : to;
        Point inside = entering ? to : from;
        double dx = inside.x() - outside.x();
        double dy = inside.y() - outside.y();
        double dz = inside.z() - outside.z();
        if (Math.sqrt(dx * dx + dy * dy + dz * dz) > FARTHEST) {
            return null;
        }
        Ray ray = new Ray(outside.x(), outside.y(), outside.z(), dx, dy, dz);
        double part = ray.distance(bounds);
        Face face = ray.face(bounds);
        return face == null || part > 1 ? null
                : new Crossing(face, outside.x() + dx * part, outside.y() + dy * part, outside.z() + dz * part);
    }

    /// 从四周穿过；否则是从顶面、底面。
    boolean isSideways() {
        return face != Face.UP && face != Face.DOWN;
    }
}
