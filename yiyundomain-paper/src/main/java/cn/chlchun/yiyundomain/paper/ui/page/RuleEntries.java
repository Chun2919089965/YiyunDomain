/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Click;
import cn.chlchun.yiyundomain.paper.ui.FlagMenus;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.OptionWindow;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 权限的开关。
final class RuleEntries {

    private RuleEntries() {
    }

    static Icon icon(FlagTable flags, FlagKey flag) {
        for (int id = flags.requireId(flag); id >= 0; id = flags.parent(id)) {
            String icon = flags.spec(id).icon();
            if (icon != null) {
                return Icon.of(icon.indexOf(':') < 0 ? "minecraft:" + icon : icon);
            }
        }
        return Icon.of("minecraft:paper");
    }

    /// 一个分类里这名玩家能看到的权限。
    static Component label(View view, FlagKey category) {
        FlagMenus.Group group = group(view, category);
        if (group == null) {
            String name = view.flagMenus().names().get(category);
            if (name != null) { return Component.text(name); }
            FlagTable flags = view.snapshot().flags();
            int index = flags.id(category);
            return index < 0 ? Component.text(category.path()) : Component.translatable(flags.spec(index).translationKey(), category.path());
        }
        if (group.name() != null) {
            return Component.text(group.name());
        }
        if (group.id().equals("other")) {
            return text("ui.rules.other");
        }
        FlagKey original = FlagKey.builtin(group.id());
        return view.snapshot().flags().id(original) < 0 ? Component.text(group.id()) : Texts.flag(original);
    }

    private static FlagMenus.@Nullable Group group(View view, FlagKey key) {
        return view.flagMenus().byKey().get(key);
    }

    static Icon display(View view, FlagKey key) {
        FlagMenus.Group group = group(view, key);
        if (group != null) {
            return group.icon();
        }
        Icon configured = view.flagMenus().icons().get(key);
        if (configured != null) {
            return !view.dialog() && view.flagMenus().stateIcons() ? new Icon(null, configured.item(), null, null, configured.dialog()) : configured;
        }
        return view.snapshot().flags().id(key) < 0 ? Icon.of("minecraft:paper") : icon(view.snapshot().flags(), key);
    }

    static List<FlagKey> permissions(View view, FlagKey category) {
        FlagTable flags = view.snapshot().flags();
        FlagMenus.Group group = group(view, category);
        if (group == null && flags.id(category) < 0) { return List.of(); }
        List<FlagKey> leaves = group == null ? flags.leaves(category) : group.flags();
        return leaves.stream().filter(key -> !key.equals(BuiltinFlags.GRANT_FLIGHT))
                .filter(key -> key.equals(BuiltinFlags.FLY) || !flags.isDisabled(flags.requireId(key))
                        && Cards.isVisible(view, flags, flags.requireId(key))).toList();
    }

    static List<FlagKey> listed(View view, RuleTarget target, FlagKey category) {
        return permissions(view, category).stream().filter(key -> FlightEntry.listed(view, target, key)).toList();
    }

    /// 每个分类一张卡片：写着允许了几项、每一项的结果，点击进入 [CategoryPage]，不会直接改动权限。
    static void categories(View view, RuleTarget target, @Nullable Component denied, Screen.Builder screen) {
        FlagTable flags = view.snapshot().flags();
        screen.list(text("ui.rules.none"));
        if (view.flagMenus() != FlagMenus.EMPTY) {
            view.flagMenus().byKey().forEach((key, group) -> {
                if (group.kind() == target.kind()) {
                    category(view, target, key, screen);
                }
            });
            return;
        }
        for (FlagKey root : Cards.roots(view, target.kind())) {
            if (flags.isCategory(flags.requireId(root))) {
                category(view, target, root, screen);
            } else {
                // 附属插件注册的权限可以不分细项，没有下一层可进。
                if (FlightEntry.listed(view, target, root)) { toggle(view, target, root, denied, screen); }
            }
        }
    }

    private static void category(View view, RuleTarget target, FlagKey category, Screen.Builder screen) {
        List<FlagKey> permissions = listed(view, target, category);
        if (permissions.isEmpty()) {
            if (!view.flagMenus().hideEmpty()) {
                screen.entry("flag_" + category.path(), display(view, category), label(view, category)).blocked(text("ui.rules.none"));
            }
            return;
        }
        List<TriState> results = permissions.stream().map(flag -> target.result(view, flag)).toList();
        long allowed = results.stream().filter(result -> result == TriState.ALLOW).count();
        long denied = results.stream().filter(result -> result == TriState.DENY).count();
        long defaults = permissions.size() - allowed - denied;
        TriState all = results.stream().distinct().count() == 1 ? results.getFirst() : null;
        Component name = !view.dialog() || all == TriState.INHERIT ? label(view, category)
                : text("ui.rules.category", arg("flag", label(view, category)), arg("allowed", allowed), arg("count", permissions.size()));
        // 这几种状态不换图标，看得出是哪个分类。
        Screen.Builder.Item item = screen.entry("flag_" + category.path(), display(view, category), name)
                .argument("flag", label(view, category)).argument("allowed", allowed).argument("count", permissions.size())
                .argument("denied", denied).argument("defaults", defaults)
                .state(all == null ? "partial" : switch (all) {
                    case ALLOW -> "allowed";
                    case DENY -> "denied";
                    case INHERIT -> "";
                });
        FlagMenus.Group group = group(view, category);
        if (group != null) { group.description().forEach(line -> item.about(Component.text(line))); }
        for (int index = 0; index < permissions.size(); index++) {
            FlagKey key = permissions.get(index);
            item.line(key.equals(BuiltinFlags.FLY) ? FlightEntry.effective(view, target).summary()
                    : text("ui.rule." + results.get(index).name().toLowerCase(Locale.ROOT), arg("flag", label(view, key))));
        }
        item.line(text("ui.rules.summary", arg("allow", allowed), arg("deny", denied), arg("defaults", defaults)));
        if (!view.dialog()) { item.hint(text("ui.hint.category")); }
        item.opens(() -> new CategoryPage(target, category));
    }

    private static final List<TriState> STATES = List.of(TriState.ALLOW, TriState.DENY, TriState.INHERIT);

    static TriState next(TriState own, Click click) {
        return click == Click.SHIFT_LEFT ? TriState.INHERIT : STATES.get(OptionWindow.next(STATES.indexOf(own), STATES.size(), click));
    }

    static void toggle(View view, RuleTarget target, FlagKey flag, @Nullable Component denied, Screen.Builder screen) {
        if (flag.equals(BuiltinFlags.FLY)) {
            FlightEntry.toggle(view, target, denied, screen);
            return;
        }
        TriState own = Objects.requireNonNullElse(target.rules(view), RuleSet.EMPTY).get(flag);
        Boolean forced = view.snapshot().flags().forced(view.snapshot().flags().requireId(flag));
        var item = screen.entry("flag_" + (flag.namespace().equals(FlagKey.BUILTIN_NAMESPACE) ? flag.path() : flag.asString().replace(':', '_')), display(view, flag), label(view, flag))
                .argument("flag", label(view, flag)).argument("flag_key", flag.asString()).argument("choice", Cards.value(own))
                .state(forced != null ? "locked" : own.name().toLowerCase(Locale.ROOT));
        view.flagMenus().descriptions().getOrDefault(flag, List.of()).forEach(line -> item.about(Component.text(line)));
        if (view.snapshot().flags().spec(view.snapshot().flags().requireId(flag)).visibility() == FlagVisibility.ADMIN) {
            item.about(text("ui.rule.admin_only"));
        }
        if (!view.dialog()) { item.line("ui.choice.selected", Cards.value(own)); }
        if (forced != null) {
            item.line("ui.rule.now", Cards.value(TriState.of(forced))).blocked(text("ui.rule.locked"));
            return;
        }
        RuleTarget.Effective effective = target.effective(view, flag);
        item.line("ui.rule.now", Cards.value(effective.value())).line(effective.source());
        if (denied != null) {
            item.blocked(denied);
            return;
        }
        if (view.dialog()) {
            item.line("ui.choice.selected", Cards.value(own)).line("ui.rule.next", Cards.value(next(own, Click.LEFT)));
        } else {
            item.hint(text("ui.hint.rule_cycle", arg("left", Cards.value(next(own, Click.LEFT))),
                    arg("right", Cards.value(next(own, Click.RIGHT)))));
            if (own.isSet()) { item.hint(text("ui.hint.rule_reset")); }
        }
        item.on((current, click) -> {
            TriState value = next(own, click);
            if (value != own) { RuleTarget.run(current, () -> target.set(current, List.of(flag), value), current::refresh); }
        });
    }

    static List<FlagKey> bulkPermissions(View view, FlagKey category) {
        FlagMenus.Group group = group(view, category);
        if (group != null && !group.batchEdit()) { return List.of(); }
        FlagTable table = view.snapshot().flags();
        return permissions(view, category).stream().filter(key -> {
            int id = table.requireId(key);
            return !table.locked(id) && !table.spec(id).grant() && table.spec(id).visibility() != FlagVisibility.ADMIN;
        }).toList();
    }

    /// 设置整个分类。会覆盖逐项调好的设置时先确认。
    static void setAll(View view, RuleTarget target, FlagKey category, TriState value) {
        RuleSet rules = Objects.requireNonNullElse(target.rules(view), RuleSet.EMPTY);
        List<FlagKey> flags = bulkPermissions(view, category);
        if (flags.isEmpty()) {
            return;
        }
        List<TriState> own = flags.stream().map(rules::get).filter(TriState::isSet).toList();
        // 之前也是一起设置的（全部相同）就不用问。
        boolean careful = !own.isEmpty() && (own.size() < flags.size() || own.stream().distinct().count() > 1);
        if (!careful) {
            RuleTarget.run(view, () -> target.set(view, flags, value), view::refresh);
            return;
        }
        Component title = text("ui.rules.all." + value.name().toLowerCase(Locale.ROOT), arg("flag", label(view, category)));
        view.open(new ConfirmPage(title, List.of(text("ui.rules.all.confirm", arg("count", own.size()))), title, confirmed ->
                RuleTarget.run(confirmed, () -> target.set(confirmed, flags, value), confirmed::back)));
    }

    /// "全部恢复默认"按钮。
    static void clear(View view, RuleTarget target, RuleSet rules, @Nullable Component denied, Screen.Builder screen) {
        var flags = view.snapshot().flags();
        long count = rules.values().keySet().stream().filter(key -> {
            int index = flags.id(key);
            return index >= 0 && !flags.locked(index) && flags.spec(index).visibility() != FlagVisibility.ADMIN;
        }).map(key -> key.equals(BuiltinFlags.GRANT_FLIGHT) ? BuiltinFlags.FLY : key).distinct().count();
        screen.button("clear", Icons.RESET).desc().danger().blocked(denied).blocked(count == 0 ? text("ui.rules.clear.empty") : null)
                .on((v, _) -> v.open(new ConfirmPage(text("ui.rules.clear"), List.of(text("ui.rules.clear.confirm", arg("count", count))),
                        text("ui.rules.clear"), confirmed -> RuleTarget.run(confirmed, () -> target.clear(confirmed), confirmed::back))));
    }
}
