/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.core.model.Money;
import java.util.List;
import net.kyori.adventure.text.Component;

/// 表单项的类型。对话框用原生控件，箱子用加减、循环切换或输入界面。
public sealed interface Input {

    /// @param multiline 对话框里显示成多行
    record Text(int maxLength, boolean multiline, boolean search) implements Input {
    }

    /// 整数。
    ///
    /// @param step 箱子里点一下变化多少
    record Number(long min, long max, long step) implements Input {
    }

    /// 金额，可以有两位小数。
    record Amount(Money max, long step) implements Input {
    }

    record Choice(List<Option> options) implements Input {
        public Choice {
            options = List.copyOf(options);
        }

        int index(String value) {
            for (int index = 0; index < options.size(); index++) {
                if (options.get(index).value().equals(value)) { return index; }
            }
            return -1;
        }

        OptionWindow window(String value) {
            return new OptionWindow(options.stream().map(Option::label).toList(), index(value));
        }
    }

    record Toggle() implements Input {
    }

    record Option(String value, Component label) {
    }
}
