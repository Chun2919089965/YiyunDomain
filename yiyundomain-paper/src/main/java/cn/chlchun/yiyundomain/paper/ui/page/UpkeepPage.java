/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.economy.UpkeepPolicy;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;

/// 维护费：下次扣费、欠费和补缴。
final class UpkeepPage extends DomainPage {

    UpkeepPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "upkeep";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Upkeep upkeep = record.upkeep() == null ? Upkeep.none(domain) : record.upkeep();
        UpkeepPolicy policy = view.services().domains().policies().upkeep();
        if (upkeep.exempt()) {
            screen.info(text("ui.upkeep.exempt"));
            return;
        }
        screen.info("ui.upkeep.cost", text(policy.weekday() == null ? "ui.upkeep.daily" : "ui.upkeep.weekly",
                arg("price", view.money(view.services().upkeep().cost(view.snapshot(), record.domain())))));
        if (upkeep.nextChargeAt() != null) {
            screen.info("ui.upkeep.next", Texts.relative(upkeep.nextChargeAt(), view.now()));
        }
        BigDecimal balance = view.balance();
        if (balance != null) {
            screen.info("ui.main.balance", view.money(balance));
        }
        if (upkeep.inArrears() && upkeep.arrearsSince() != null) {
            screen.info("ui.upkeep.arrears", view.money(upkeep.arrears()));
            screen.info(text("ui.upkeep.deadline", arg("time", Texts.relative(upkeep.arrearsSince().plus(policy.grace()), view.now()))));
        }
        screen.button("pay", Icons.CONFIRM).desc().primary().blocked(upkeep.inArrears() ? null : text("failure.no_arrears")).on((v, _) ->
                v.run(() -> v.services().upkeep().pay(v.actor(), domain), _ -> v.celebrate(text("ui.upkeep.paid"))));
    }
}
