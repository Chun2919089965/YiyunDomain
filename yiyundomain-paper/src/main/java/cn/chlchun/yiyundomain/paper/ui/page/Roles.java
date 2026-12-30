/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.DomainNames;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 身份的名称、说明和查找。身份的内容见 [MemberRole]，管理者不是一套权限，单独处理。
public final class Roles {

    public static final String VISITOR = "visitor";
    public static final String MANAGER = "manager";

    /// 一种身份最多列出几条权限。
    private static final int MAX_RULES = 8;

    private Roles() {
    }

    /// @param role 为空表示访客
    public static Component name(@Nullable MemberRole role) {
        if (role == null) {
            return text("preset.visitor");
        }
        String stock = role.stock();
        return stock == null ? Component.text(role.name()) : text("format.role", arg("role", text("preset." + stock)), arg("number", role.stockNumber()));
    }

    /// 成员现在的身份。
    public static Component name(DomainSnapshot snapshot, Member member) {
        Component role = name(snapshot.role(member));
        return member.manager() ? role.append(Component.text(" · ")).append(text("role.manager")) : role;
    }

    /// 身份能做什么：没有改过的自带身份用现成的说明，其他的列出设置过的权限。
    static void describe(View view, @Nullable MemberRole role, Screen.Builder.Item item) {
        List<Component> rules = rules(view, role);
        rules.forEach(item::line);
        if (rules.isEmpty()) {
            item.about(about(view, role));
        }
    }

    /// 同上，写在页首。
    static void describe(View view, @Nullable MemberRole role, Screen.Builder screen) {
        List<Component> rules = rules(view, role);
        rules.forEach(screen::fact);
        if (rules.isEmpty()) {
            screen.info(about(view, role));
        }
    }

    private static Component about(View view, @Nullable MemberRole role) {
        return text(role == null ? "preset.visitor.desc" : isStock(view, role) ? "preset." + role.id() + ".desc" : "ui.role.empty");
    }

    private static List<Component> rules(View view, @Nullable MemberRole role) {
        return role == null || isStock(view, role) ? List.of() : Cards.rules(view, role.rules()).stream().limit(MAX_RULES).toList();
    }

    private static boolean isStock(View view, MemberRole role) {
        return role.stock() != null && original(view, role.id().value(), role.rules());
    }

    static boolean original(View view, String id, cn.chlchun.yiyundomain.core.model.RuleSet rules) {
        var original = Presets.find(id);
        var flags = view.snapshot().flags();
        return original != null && flags.expand(original.rules()).equals(flags.expand(rules));
    }

    /// 领地里的成员用到的身份。
    public static List<MemberRole> used(DomainSnapshot snapshot, DomainRecord record) {
        return snapshot.roles(record.domain().owner()).roles().stream().filter(role -> record.members().values().stream()
                .anyMatch(member -> role.id().equals(member.role()))).toList();
    }

    public static List<String> sensitive(RoleBook book, @Nullable MemberRole role, boolean management) {
        if (role == null) { return List.of(); }
        var labels = new java.util.LinkedHashSet<String>();
        for (var rule : role.rules().values().entrySet()) {
            if (rule.getValue() == cn.chlchun.yiyundomain.api.flag.TriState.ALLOW) { labels.addAll(sensitive(rule.getKey())); }
        }
        if (management && book.authority().powers().getOrDefault(role.id().value(), java.util.Map.of()).containsValue(true)) {
            labels.add("risk.manage");
        }
        return labels.stream().sorted().toList();
    }

    static List<String> sensitive(cn.chlchun.yiyundomain.api.flag.FlagKey flag) {
        if (!flag.namespace().equals(cn.chlchun.yiyundomain.api.flag.FlagKey.BUILTIN_NAMESPACE)) { return List.of(); }
        String path = flag.path();
        if (path.equals("build") || path.equals("build.break")) { return List.of("risk.break"); }
        if (path.equals("container") || path.startsWith("container.")) { return List.of("risk.container"); }
        return List.of();
    }

    static Component preset(View view, Presets.Preset preset) {
        String name = view.roleDefaults().names().get(preset.id());
        return name == null ? text("preset." + preset.id()) : Component.text(name);
    }

    static Icon icon(@Nullable MemberRole role) {
        return role == null ? Icon.of("minecraft:leather_boots") : Icon.of(role.icon());
    }

    /// 没有选过图标时的样子。
    static String standardIcon(RoleId role) {
        return Presets.STOCK.stream().filter(stock -> stock.id().equals(role)).map(MemberRole::icon).findFirst().orElse("minecraft:name_tag");
    }

    /// 名称是不是和别的身份看起来一样。自带的身份按玩家语言里的名称比较，其余的由 [RoleService] 检查。
    ///
    /// @param except 正在改名的身份
    public static boolean isTaken(RoleBook book, @Nullable RoleId except, String name, Function<Component, String> plain) {
        String key = DomainNames.normalize(name);
        return Stream.concat(Stream.of(text("preset.visitor"), text("role.manager")),
                book.roles().stream().filter(role -> !role.id().equals(except)).map(Roles::name))
                .anyMatch(taken -> DomainNames.normalize(plain.apply(taken)).equals(key));
    }

    /// 命令里写的身份：标识或显示的名称。访客返回 [RoleId#VISITOR]，找不到时返回 `null`。
    public static @Nullable RoleId find(RoleBook book, String input, Function<Component, String> plain) {
        String key = DomainNames.normalize(input);
        if (key.equals(VISITOR) || key.equals(DomainNames.normalize(plain.apply(text("preset.visitor"))))) {
            return RoleId.VISITOR;
        }
        return book.roles().stream().filter(role -> DomainNames.normalize(plain.apply(name(role))).equals(key)
                || role.id().value().equals(key)).findFirst().map(MemberRole::id).orElse(null);
    }
}
