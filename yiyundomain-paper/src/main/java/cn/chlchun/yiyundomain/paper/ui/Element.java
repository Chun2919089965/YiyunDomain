/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 页面上的一个元素。只有含义，没有位置和外观。
public sealed interface Element {

    /// 在布局文件里用这个名字指定位置和外观。
    String id();

    Icon icon();

    String state();

    Map<String, Component> arguments();

    default boolean entry() { return arguments().containsKey("is_entry"); }

    Component label();

    /// 这一项是做什么的。
    List<Component> about();

    /// 当前的数据，例如成员数量。
    List<Component> facts();

    /// 说明和数据：箱子里是物品描述，对话框里是悬停提示。
    default List<Component> lines() {
        return Stream.concat(about().stream(), facts().stream()).toList();
    }

    /// 重要程度，决定按钮文字的颜色。
    enum Tone {
        NORMAL,
        PRIMARY,
        DANGER
    }

    @FunctionalInterface
    interface Action {
        void run(View view, Click click);
    }

    /// @param state   同一个元素的不同外观，例如 `allow`、`deny`、`on`；没有时为空字符串
    /// @param blocked 不能点击的原因；可以点击时为空
    /// @param amount  箱子里物品的数量
    record Button(String id, Icon icon, String state, Component label, List<Component> about, List<Component> facts,
                  List<Component> hints, @Nullable OptionWindow options, @Nullable Component blocked, Tone tone, int amount,
                  @Nullable Action action, Map<String, Component> arguments) implements Element {
        public Button {
            arguments = Map.copyOf(arguments);
            hints = List.copyOf(hints);
            about = List.copyOf(about);
            facts = List.copyOf(facts);
        }
    }

    /// 表单项，当前值在页面的 [Form] 里。
    record Field(String id, Icon icon, Component label, List<Component> about, List<Component> facts, Input input, String state,
                 Map<String, Component> arguments) implements Element {
        public Field {
            arguments = Map.copyOf(arguments);
            about = List.copyOf(about);
            facts = List.copyOf(facts);
        }
    }
}
