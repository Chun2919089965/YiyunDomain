/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.time.Duration;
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
    record Number(long min, long max, long step, List<Integer> durations) implements Input {
        public Number { durations = List.copyOf(durations); }
        public Number(long min, long max, long step) { this(min, max, step, List.of()); }

        public static Component duration(long minutes) {
            if (minutes == 0) { return text("ui.teams.permanent"); }
            if (minutes > 1440 && minutes % 60 != 0) { return text("time.minutes", arg("minutes", minutes)); }
            return Texts.duration(Duration.ofMinutes(minutes));
        }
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
