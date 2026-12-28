/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/// 只给指定玩家看的世界内图形。世界中没有真实实体，不会残留，在 Folia 上也可以安全使用。
///
/// 可以在任何线程上调用。玩家离开那个世界时自动隐藏，回来后再显示；玩家下线后，只给他看的图形自动移除。
public interface DomainVisuals {

    int MAX_ELEMENTS = 512;

    record Point(double east, double height, double south) {
        public Point {
            if (!(Math.abs(east) <= 32_000_000 && Math.abs(height) <= 32_000_000 && Math.abs(south) <= 32_000_000)) {
                throw new IllegalArgumentException("图形坐标超出范围");
            }
        }
    }

    /// 只给一名玩家看。
    ///
    /// @param world  图形所在的世界
    /// @param clicked 玩家点击了 [Shape.Button]，参数是它的 ID；在玩家线程上执行
    Visual show(UUID player, UUID world, List<Shape> shapes, Consumer<String> clicked);

    /// 给某个位置附近的所有玩家看，走近时出现，走远时消失。
    ///
    /// @param radius  可见距离，最多 128 格
    /// @param clicked 点击的玩家和按钮的 ID
    Visual showNear(UUID world, double x, double y, double z, double radius, List<Shape> shapes, BiConsumer<UUID, String> clicked);

    /// 正在显示的一组图形。
    interface Visual extends Registration {

        /// 换成另一组图形，没有变化的部分不会闪烁。
        void update(List<Shape> shapes);
    }

    /// 图形。颜色是 `0xRRGGBB`。
    sealed interface Shape {

        record Line(Point from, Point to, int color) implements Shape {
            public Line {
                Objects.requireNonNull(from);
                Objects.requireNonNull(to);
                if (from.equals(to)) { throw new IllegalArgumentException("线段两个端点不能重合"); }
            }
        }

        record Path(List<Point> points, boolean closed, int color) implements Shape {
            public Path {
                points = List.copyOf(points);
                if (points.size() < (closed ? 3 : 2) || points.size() > MAX_ELEMENTS + (closed ? 0 : 1)) {
                    throw new IllegalArgumentException("路径的点数不合法");
                }
            }
        }

        record Circle(Point center, Axis normal, double radius, int segments, int color) implements Shape {
            public Circle {
                Objects.requireNonNull(normal);
                validateRing(center, radius, segments);
            }
        }

        record Sphere(Point center, double radius, int segments, int color) implements Shape {
            public Sphere { validateRing(center, radius, segments); }
        }

        private static void validateRing(Point center, double radius, int segments) {
            Objects.requireNonNull(center);
            if (!(radius > 0 && radius <= 4096) || segments < 6 || segments > 128) {
                throw new IllegalArgumentException("半径应大于 0 且不超过 4096 格，分段数应为 6 到 128");
            }
        }

        /// 长方体的 12 条棱。
        record Wireframe(Cuboid bounds, int color) implements Shape {
        }

        /// 半透明的一个面。
        record FaceHighlight(Cuboid bounds, Face face) implements Shape {
        }

        /// 始终朝向玩家的文字。
        ///
        /// @param text 翻译键，或普通文字
        record Label(double x, double y, double z, String text) implements Shape {
        }

        /// 悬浮的物品。
        ///
        /// @param item  原版物品，或 CraftEngine 物品 `craftengine:命名空间:名称`
        /// @param scale 大小，1 是原版掉落物框里的大小
        record ItemModel(double x, double y, double z, String item, float scale) implements Shape {
        }

        /// 看不见的可点击区域，坐标是底面中心。
        record Button(double x, double y, double z, float width, float height, String id) implements Shape {
        }
    }
}
