/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.paper.ui.Bars;
import cn.chlchun.yiyundomain.paper.ui.View;
import net.kyori.adventure.text.Component;

/// 额度进度条。
final class Usage {

    private Usage() {
    }

    /// 和创建时的检查一致：显示先用完的那一种名额。
    static Component count(View view) {
        DomainRules.Slots slots = DomainRules.slots(view.snapshot(), view.player(), view.here().world(), view.limits());
        return Bars.of(slots.used(), slots.max());
    }

}
