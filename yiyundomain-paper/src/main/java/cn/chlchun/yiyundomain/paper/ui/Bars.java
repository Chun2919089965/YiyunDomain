/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import net.kyori.adventure.text.Component;

/// 进度条。
public final class Bars {

    private Bars() {
    }

    /// 已用数量和上限，例如 `||||||||       3 / 5`。没有上限时只显示数量。
    public static Component of(long used, long max) {
        return Lines.bar(used, max);
    }
}
