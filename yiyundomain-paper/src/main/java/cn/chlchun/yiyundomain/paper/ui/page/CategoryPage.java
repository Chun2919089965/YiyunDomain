/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 一个分类里的全部权限，每一项直接开关；也可以一键全部允许或拒绝。
final class CategoryPage extends RulePage {

    private final FlagKey category;

    CategoryPage(RuleTarget target, FlagKey category) {
        super(target);
        this.category = category;
    }

    @Override
    public String id() {
        return "category";
    }

    @Override
    protected Component title(View view) {
        return text("ui.category.title", arg("flag", RuleEntries.label(view, category)), arg("subject", target.name(view)));
    }

    @Override
    protected Icon icon(View view) {
        return RuleEntries.display(view, category);
    }

    @Override
    protected void fill(View view, RuleSet rules, @Nullable Component denied, Screen.Builder screen) {
        List<FlagKey> flags = RuleEntries.listed(view, target, category);
        long allowed = flags.stream().filter(flag -> target.result(view, flag) == TriState.ALLOW).count();
        screen.info(text("ui.rules.open", arg("allowed", allowed), arg("count", flags.size())));
        screen.list(text("ui.rules.none"));
        flags.forEach(flag -> RuleEntries.toggle(view, target, flag, denied, screen));
        List<FlagKey> editable = RuleEntries.bulkPermissions(view, category);
        if (editable.isEmpty()) {
            return;
        }
        if (flags.contains(BuiltinFlags.FLY)) { screen.info(text("ui.flight.bulk")); }
        boolean changed = editable.stream().anyMatch(flag -> rules.get(flag).isSet());
        screen.button("allow_all", Icons.ADD).desc().blocked(denied)
                .on((v, _) -> RuleEntries.setAll(v, target, category, TriState.ALLOW));
        screen.button("deny_all", Icons.REMOVE).desc().blocked(denied)
                .on((v, _) -> RuleEntries.setAll(v, target, category, TriState.DENY));
        screen.button("reset", Icons.RESET).desc().blocked(denied).blocked(changed ? null : text("ui.rules.clear.empty"))
                .on((v, _) -> RuleEntries.setAll(v, target, category, TriState.INHERIT));
    }
}
