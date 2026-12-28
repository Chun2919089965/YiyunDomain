/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

/// 点击方式。对话框只有 [#LEFT]。
public enum Click {
    LEFT,
    RIGHT,
    SHIFT_LEFT,
    SHIFT_RIGHT;

    public boolean isRight() {
        return this == RIGHT || this == SHIFT_RIGHT;
    }

    public boolean isShift() {
        return this == SHIFT_LEFT || this == SHIFT_RIGHT;
    }

    /// 加减按钮的步数：左键加、右键减，按住 Shift 是十倍。
    public int step() {
        return (isRight() ? -1 : 1) * (isShift() ? 10 : 1);
    }
}
