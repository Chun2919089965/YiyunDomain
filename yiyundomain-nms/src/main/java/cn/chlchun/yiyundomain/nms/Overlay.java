/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.nms;

import java.util.Collection;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 只给一名玩家看的世界内图形：线框、面高亮、文字标签。
///
/// 所有方法只能在这名玩家所在的线程上调用。世界中不存在真实实体，不会残留。
public interface Overlay {

    interface Monitor {
        void sent(int created, int updated, int removed, int packets, int bundles);
    }

    default void monitor(Monitor monitor) {
    }

    record Diagnostics(long swaps, long created, long updated, long removed, int active, int retiring, String reason) {}

    default Diagnostics diagnostics() { return new Diagnostics(0, 0, 0, 0, 0, 0, "particles"); }

    /// 图形元素。记录相等就是同一个图形，更新时不会重发。
    sealed interface Element {
    }

    record Segment(double east, double height, double south, double deltaX, double deltaY, double deltaZ,
                   double length, int color) implements Element {}

    /// 一个长方体：线框的棱、面的高亮都用它表示。
    ///
    /// @param color 发光轮廓的颜色（RGB）；负数表示不发光
    record Box(double x, double y, double z, double sizeX, double sizeY, double sizeZ, Material material, int color)
            implements Element {
    }

    /// 始终朝向玩家的文字。
    ///
    /// @param scale 放大几倍
    record Label(double x, double y, double z, Component text, float scale) implements Element {

        public Label(double x, double y, double z, Component text) {
            this(x, y, z, text, 1);
        }
    }

    /// 悬浮的物品。
    record Model(double x, double y, double z, ItemStack item, float scale) implements Element {
    }

    /// 看不见的点击区域，`x`、`y`、`z` 是底面中心。
    ///
    /// @param tag 点击时用来分辨是哪一个，见 [Overlay#tag]
    record Target(double x, double y, double z, float width, float height, String tag) implements Element {
    }

    /// 点击了哪个 [Target]。不是这里显示的实体、或者不支持点击时为 `null`。
    default @Nullable String tag(int entityId) {
        return null;
    }

    /// 显示这些元素，并移除不在其中的旧元素。
    void show(Collection<Element> elements);

    default void show(Collection<Element> elements, boolean editing) { show(elements); }

    default void clear() {
        show(java.util.List.of());
    }
}
