/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.core.lifecycle.Holds;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.InactivityService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.admin.AdminChange;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;

/// 管理员对一块领地的操作：冻结、归档、过户、豁免。
final class AdminDomainPage extends DomainPage {

    AdminDomainPage(DomainId domain) {
        super(domain);
    }

    @Override
    public String id() {
        return "admin_domain";
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        if (!view.administers(record.domain())) {
            screen.info(text("ui.need.permission"));
            return;
        }
        Domain current = record.domain();
        Actor admin = view.actor().withBypass();
        screen.info("ui.card.owner", Component.text(view.name(current.owner())));
        screen.info("ui.card.state", Cards.state(current));
        screen.info("ui.admin_domain.id", Component.text(current.id().toString()));
        if (current.state() != DomainState.ARCHIVED) {
            if (current.state() == DomainState.FROZEN) {
                unfreeze(view, record, screen);
            } else {
                screen.button("freeze", Icons.FROZEN).desc().on((v, _) -> change(v, AdminChange.FREEZE, View::refresh));
            }
            screen.button("assign", Icons.TRANSFER).desc().on((v, _) -> v.open(new PlayerPicker(text("ui.admin_domain.assign"),
                    player -> !player.equals(current.owner()), (next, player) -> next.replace(new ConfirmPage(text("ui.admin_domain.assign"),
                    List.of(text("ui.admin_domain.assign.confirm", arg("domain", Texts.domain(current)), arg("player", next.name(player)))),
                    text("ui.admin_domain.assign"), confirmed -> confirmed.run(() ->
                    confirmed.services().sales().assign(admin, domain, player, false), _ -> confirmed.back())))).withSelf()));
            screen.button("archive", Icons.ARCHIVED).desc().danger().on((v, _) -> v.open(new ConfirmPage(text("ui.admin_domain.archive"),
                    List.of(text("ui.admin_domain.archive.desc")), text("ui.admin_domain.archive"), confirmed ->
                    change(confirmed, AdminChange.ARCHIVE, View::back))));
        } else {
            screen.button("restore", Icons.HOME).desc().primary().on((v, _) -> change(v, AdminChange.RESTORE, View::refresh));
            screen.button("purge", Icons.DELETE).desc().danger().on((v, _) -> v.open(new ConfirmPage(text("ui.admin_domain.purge"),
                    List.of(text("admin.purge_confirm", arg("domain", Texts.domain(current)))), text("ui.admin_domain.purge"), confirmed ->
                    change(confirmed, AdminChange.DELETE, View::close))));
        }
        screen.button("history", Icons.TIME).desc().on((v, _) -> HistoryPage.open(v, domain, false));
        boolean upkeepExempt = record.upkeep() != null && record.upkeep().exempt();
        screen.button("upkeep_exempt", Icons.UPKEEP).desc().state(upkeepExempt).hint(text("ui.hint.toggle")).on((v, _) ->
                v.run(() -> v.services().upkeep().setExempt(admin, domain, !upkeepExempt), _ -> v.refresh()));
        boolean inactiveExempt = InactivityService.isExempt(current);
        screen.button("inactive_exempt", Icons.TIME).desc().state(inactiveExempt).hint(text("ui.hint.toggle")).on((v, _) ->
                v.run(() -> v.services().inactivity().setExempt(admin, domain, !inactiveExempt), _ -> v.refresh()));
    }

    private void change(View view, AdminChange change, Consumer<View> done) {
        view.act((platform, _) -> {
            Domain now = view.snapshot().domain(domain);
            if (now != null) {
                view.run(() -> change.apply(platform, view.actor(), now), _ -> done.accept(view));
            }
        });
    }

    /// 解冻会同时处理掉每个冻结原因，所以先列出会发生什么；要免掉欠款时再确认一次。
    private void unfreeze(View view, DomainRecord record, Screen.Builder screen) {
        Domain current = record.domain();
        List<Component> effects = new ArrayList<>();
        Money arrears = record.upkeep() == null ? Money.ZERO : record.upkeep().arrears();
        for (FreezeReason reason : Holds.own(record)) {
            effects.add(switch (reason) {
                case ADMIN -> text("ui.admin_domain.unfreeze.admin");
                case UPKEEP -> text("ui.admin_domain.unfreeze.upkeep", arg("price", view.money(arrears)));
                case INACTIVE -> text("ui.admin_domain.unfreeze.inactive");
            });
        }
        Screen.Builder.Item item = screen.button("unfreeze", Icons.FROZEN).state("active");
        effects.forEach(item::line);
        item.blocked(Holds.isInherited(view.snapshot(), current) ? text("failure.frozen_by_parent") : null).on((v, _) -> {
            if (arrears.isZero()) {
                change(v, AdminChange.UNFREEZE, View::refresh);
            } else {
                v.open(new ConfirmPage(text("ui.admin_domain.unfreeze"), effects, text("ui.admin_domain.unfreeze"), confirmed ->
                        change(confirmed, AdminChange.UNFREEZE, View::back)));
            }
        });
    }
}
