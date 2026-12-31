/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.jspecify.annotations.Nullable;

/// 多个页面共用的内容：领地卡片、成员权限摘要、规则差异。
final class Cards {

    /// 用来计算"普通访客"权限的占位玩家。
    static final UUID GUEST = new UUID(0, 0);

    private Cards() {
    }

    static Component state(Domain domain) {
        Component state = text("state." + domain.state().name().toLowerCase(Locale.ROOT));
        return domain.freezeReasons().isEmpty() ? state : text("ui.card.frozen", arg("state", state),
                arg("reasons", Component.join(JoinConfiguration.separator(text("ui.separator")), domain.freezeReasons().stream()
                        .map(reason -> text("freeze." + reason.name().toLowerCase(Locale.ROOT))).toList())));
    }

    static Component role(Role role) {
        return text("role." + role.name().toLowerCase(Locale.ROOT));
    }

    static Component place(View view, Domain domain) {
        Cuboid b = domain.shape().regions().getFirst().bounds();
        String world = view.world(domain.world());
        Component position = text("ui.card.position", arg("world", world == null ? text("ui.card.unknown_world") : world),
                arg("x", (b.minX() + b.maxX()) / 2), arg("z", (b.minZ() + b.maxZ()) / 2));
        return view.isRemote(domain) ? text("ui.card.remote_position", arg("server", view.server(domain.server())), arg("position", position)) : position;
    }

    static Map<String, Component> variables(View view, DomainRecord record) {
        Domain domain = record.domain();
        var shape = domain.shape();
        var bounds = shape.envelope();
        var values = new HashMap<String, Component>();
        values.put("domain", Texts.domain(domain));
        values.put("domain_id", Component.text(domain.id().toString()));
        values.put("owner", Component.text(view.name(domain.owner())));
        String world = view.world(domain.world());
        values.put("world", world == null ? text("ui.card.unknown_world") : Component.text(world));
        values.put("server", Component.text(view.server(domain.server())));
        values.put("place", place(view, domain));
        values.put("size", Texts.size(shape));
        values.put("length", Component.text(bounds.sizeX()));
        values.put("width", Component.text(bounds.sizeZ()));
        values.put("height", Component.text(bounds.sizeY()));
        values.put("area", Component.text(shape.footprintArea()));
        values.put("volume", Component.text(shape.volume()));
        values.put("region_count", Component.text(shape.regions().size()));
        values.put("member_count", Component.text(record.members().size()));
        values.put("has_members", Component.text(!record.members().isEmpty()));
        values.put("is_flat", Component.text(shape.flat()));
        values.put("is_owner", Component.text(domain.owner().equals(view.player())));
        values.put("is_member", Component.text(record.members().containsKey(view.player())));
        values.put("is_admin", Component.text(view.administers(domain)));
        values.put("can_manage", Component.text(view.manages(domain)));
        values.put("is_subdomain", Component.text(domain.parentId() != null));
        values.put("is_remote", Component.text(view.isRemote(domain)));
        values.put("role", role(view.role(domain)));
        values.put("created_at", Texts.relative(domain.createdAt(), view.now()));
        String description = domain.appearance().description();
        values.put("description", description == null ? Component.empty() : Texts.playerText(description));
        values.put("has_description", Component.text(description != null && !description.isBlank()));
        boolean visible = domain.owner().equals(view.player()) || record.offeredTo(view.player(), view.now());
        values.put("is_for_sale", Component.text(visible && record.sale() != null));
        values.put("is_rented", Component.text(record.isLeased()));
        values.put("price", !visible ? Component.empty() : record.sale() != null ? view.money(record.sale().price())
                : record.rental() != null ? view.money(record.rental().price()) : Component.empty());
        return values;
    }

    /// 交易状态的一行说明；没有挂牌也没有出租时为空。
    static @Nullable Component trade(View view, DomainRecord record) {
        SaleListing sale = record.sale();
        Rental rental = record.rental();
        if (!record.isLeased() && !record.domain().owner().equals(view.player()) && !record.offeredTo(view.player(), view.now())) {
            return null;
        }
        if (sale != null) {
            return sale.isDirected() ? text("ui.card.offered", arg("player", view.name(Objects.requireNonNull(sale.designatedBuyer()))),
                    arg("price", view.money(sale.price()))) : text("ui.card.for_sale", arg("price", view.money(sale.price())));
        }
        if (rental != null) {
            return rental.isLeased() ? text("ui.card.leased", arg("player", view.name(Objects.requireNonNull(rental.tenant()))),
                    arg("time", Texts.relative(Objects.requireNonNull(rental.expiresAt()), view.now())))
                    : text("ui.card.for_rent", arg("price", view.money(rental.price())), arg("period", Texts.duration(rental.period())));
        }
        return null;
    }

    /// 是谁的领地，自己在里面是什么身份。
    static Component whose(View view, Domain domain) {
        return Texts.whose(view.name(domain.owner()), domain.owner().equals(view.player()), view.role(domain));
    }

    /// 页首的三行：是谁的、多大、在哪里。
    static void head(View view, Domain domain, Screen.Builder screen) {
        screen.fact(whose(view, domain));
        screen.info("ui.card.size", Texts.extent(domain.shape()));
        screen.info("ui.card.place", place(view, domain));
    }

    /// 列表里的领地。
    static Screen.Builder.Item domain(View view, Screen.Builder screen, DomainRecord record) {
        return domain(view, screen, record, place(view, record.domain()));
    }

    /// @param where 在哪里：坐标，或者离玩家多远
    static Screen.Builder.Item domain(View view, Screen.Builder screen, DomainRecord record, Component where) {
        Domain domain = record.domain();
        Screen.Builder.Item item = screen.entry("domain_" + domain.id(), Icons.of(domain), Texts.domain(domain))
                .arguments(variables(view, record)).argument("place", where);
        if (view.dialog()) {
            item.line(whose(view, domain)).line(text("ui.card.size_place", arg("size", Texts.footprint(domain.shape())), arg("place", where)));
        } else {
            if (!domain.owner().equals(view.player())) { item.line(whose(view, domain)); }
            item.line("ui.card.place", where).line("ui.card.area", Component.text(domain.shape().footprintArea()));
            if (domain.shape().regions().size() > 1) { item.line("ui.card.regions", Component.text(domain.shape().regions().size())); }
            if (domain.owner().equals(view.player())) { item.line("ui.card.members", Component.text(record.members().size())); }
        }
        if (domain.state() != DomainState.ACTIVE) {
            item.line("ui.card.state", state(domain));
        }
        Component trade = trade(view, record);
        return trade == null ? item : item.line(trade);
    }

    /// 顶层的权限类别。
    static List<FlagKey> roots(View view, FlagKind kind) {
        FlagTable flags = view.snapshot().flags();
        return flags.keys().stream().filter(key -> {
            int id = flags.requireId(key);
            return flags.parent(id) < 0 && flags.kind(id) == kind && !flags.isDisabled(id) && !key.equals(BuiltinFlags.GRANT_FLIGHT)
                    && isVisible(view, flags, id);
        }).toList();
    }

    /// 仅管理员可见的 flag 不显示给其他人。
    static boolean isVisible(View view, FlagTable flags, int id) {
        return flags.spec(id).visibility() != FlagVisibility.ADMIN || view.isAdmin();
    }

    /// 玩家在领地里能做什么、不能做什么，例如"可以：建造　部分：使用容器　不可以：战斗"。
    static void summary(View view, Domain domain, UUID player, Screen.Builder.Item item) {
        List<Component> allowed = new ArrayList<>();
        List<Component> partial = new ArrayList<>();
        List<Component> denied = new ArrayList<>();
        for (FlagKey key : roots(view, FlagKind.PRIVILEGE)) {
            List<FlagKey> flags = RuleEntries.permissions(view, key);
            long open = flags.stream().filter(flag -> view.snapshot().explainPrivilege(domain, player, flag).allowed()).count();
            (open == flags.size() ? allowed : open == 0 ? denied : partial).add(Texts.flag(key));
        }
        item.line(text("ui.card.can", arg("flags", flags(allowed))));
        if (!partial.isEmpty()) {
            item.line(text("ui.card.partly", arg("flags", flags(partial))));
        }
        item.line(text("ui.card.cannot", arg("flags", flags(denied))));
    }

    private static Component flags(List<Component> flags) {
        return flags.isEmpty() ? text("ui.none") : Component.join(JoinConfiguration.separator(text("ui.separator")), flags);
    }

    /// 规则的内容，每条一行：`✔ 打开箱子`；整个分类都一样时只写分类名。
    static List<Component> rules(View view, RuleSet rules) {
        FlagTable flags = view.snapshot().flags();
        RuleSet compact = flags.compact(flags.registered(rules));
        return compact.values().entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(FlagKey::asString)))
                .filter(rule -> !FlightEntry.duplicate(rule.getKey(), compact))
                .map(rule -> FlightEntry.preview(rule.getKey(), compact, text(rule.getValue() == TriState.ALLOW
                        ? "ui.rule.allow" : "ui.rule.deny", arg("flag", Texts.flag(rule.getKey()))))).toList();
    }

    /// 从 `before` 变成 `after` 时有哪些变化。
    static List<Component> diff(View view, RuleSet before, RuleSet after) {
        FlagTable flags = view.snapshot().flags();
        Set<FlagKey> keys = new TreeSet<>(Comparator.comparing(FlagKey::asString));
        keys.addAll(before.values().keySet());
        keys.addAll(after.values().keySet());
        List<Component> lines = new ArrayList<>();
        // 整个分类的变化都一样时合并成一行。
        flags.categories().forEach((category, leaves) -> {
            TriState from = before.get(leaves.getFirst());
            TriState to = after.get(leaves.getFirst());
            if (from != to && leaves.stream().allMatch(leaf -> before.get(leaf) == from && after.get(leaf) == to)) {
                leaves.forEach(keys::remove);
                lines.add(text("ui.rule.change", arg("flag", Texts.flag(category)), arg("from", value(from)), arg("to", value(to))));
            }
        });
        if (keys.contains(BuiltinFlags.FLY) || keys.contains(BuiltinFlags.GRANT_FLIGHT)) {
            keys.remove(BuiltinFlags.FLY);
            keys.remove(BuiltinFlags.GRANT_FLIGHT);
            if (before.get(BuiltinFlags.FLY) != after.get(BuiltinFlags.FLY)
                    || before.get(BuiltinFlags.GRANT_FLIGHT) != after.get(BuiltinFlags.GRANT_FLIGHT)) {
                lines.add(text("ui.rule.change", arg("flag", text("ui.flight.name")),
                        arg("from", FlightEntry.stored(before)), arg("to", FlightEntry.stored(after))));
            }
        }
        for (FlagKey key : keys) {
            TriState from = before.get(key);
            TriState to = after.get(key);
            if (from != to) {
                lines.add(text("ui.rule.change", arg("flag", Texts.flag(key)), arg("from", value(from)), arg("to", value(to))));
            }
        }
        return lines;
    }

    static long customCount(View view, RuleSet rules) {
        FlagTable flags = view.snapshot().flags();
        return flags.expand(flags.registered(rules)).values().keySet().stream().filter(key -> {
            int index = flags.requireId(key);
            return !flags.isDisabled(index) && isVisible(view, flags, index);
        }).map(key -> key.equals(BuiltinFlags.GRANT_FLIGHT) ? BuiltinFlags.FLY : key).distinct().count();
    }

    static Component value(TriState value) {
        return text("value." + value.name().toLowerCase(Locale.ROOT));
    }

    static Component subject(View view, RuleSubject subject) {
        return switch (subject) {
            case RuleSubject.Environment _ -> text("subject.environment");
            case RuleSubject.Guest _ -> text("subject.guest");
            case RuleSubject.OfMember(UUID player) -> text("subject.member", arg("name", view.name(player)));
        };
    }

    static Icon subjectIcon(RuleSubject subject) {
        return switch (subject) {
            case RuleSubject.Environment _ -> Icons.ENVIRONMENT;
            case RuleSubject.Guest _ -> Icons.RULES;
            case RuleSubject.OfMember(UUID player) -> Icon.head(player);
        };
    }
}
