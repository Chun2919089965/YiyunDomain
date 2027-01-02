/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.presence;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.paper.border.Paint;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.text.Titles;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import org.jspecify.annotations.Nullable;

/// 进出、靠近领地时写什么。只拼文字，什么时候显示由调用的人决定。
///
/// 名字的颜色和进出时的光点一样，按看的人和领地的关系来。
///
/// @param viewer 看的人
/// @param name   看的人的名称
/// @param render 换成看的人的语言。渐变要逐字上色，所以名字得先变成普通文字
public record Greetings(Titles titles, UUID viewer, String name, UnaryOperator<Component> render) {

    /// 一次提示的两种样式。
    ///
    /// @param line     快捷栏上方的一行
    /// @param title    屏幕中央的大字
    /// @param subtitle 大字下面的小字
    public record Greeting(Component line, Component title, Component subtitle) {
    }

    /// 从 `from` 走到了 `to`，在荒野里时为空。
    ///
    /// @param wilderness 回到荒野、主人又没有写消息时，要不要提示
    /// @return 没有要说的时为空
    public @Nullable Greeting moved(@Nullable Domain from, @Nullable Domain to, boolean wilderness) {
        // 从里到外。两边都在的上级领地没有进出。
        List<Domain> left = chain(from);
        List<Domain> entered = chain(to);
        List<Domain> stayed = left.stream().filter(entered::contains).toList();
        left.removeAll(stayed);
        entered.removeAll(stayed);
        if (to == null) {
            if (left.isEmpty()) {
                return null;
            }
            Component message = custom(left, Appearance::leaveMessage);
            return message == null && !wilderness ? null : greeting(text("greeting.mark.outside"), "wilderness", List.of(),
                    text("greeting.wilderness"), message == null ? left(left.getLast()) : message);
        }
        Component message;
        if (entered.isEmpty()) {
            // 从子领地回到上级，不算重新进来。
            message = left.isEmpty() ? null : Objects.requireNonNullElseGet(custom(left, Appearance::leaveMessage), () -> left(left.getLast()));
        } else {
            message = custom(entered, Appearance::enterMessage);
            // 走进同一个主人的子领地，只说到了哪里。
            if (message == null && (stayed.isEmpty() || !stayed.getFirst().owner().equals(to.owner()))) {
                message = welcome(to);
            }
        }
        List<Domain> outer = chain(to);
        outer.removeFirst();
        return greeting(text("greeting.mark.inside"), paint(to), outer.stream().map(this::called).toList(), called(to), message);
    }

    /// 走近别人的领地。
    public Component near(Domain domain) {
        Component title = painted(paint(domain), called(domain));
        return titles.isNamed(domain) && !isPart(domain)
                ? text("border.near.named", arg("domain", title), arg("owner", owner(domain))) : text("border.near", arg("domain", title));
    }

    private Greeting greeting(Component mark, String paint, List<Component> outer, Component called, @Nullable Component message) {
        Component title = painted(paint, called);
        Component path = title;
        for (Component parent : outer) {
            path = text("greeting.path", arg("parent", parent), arg("domain", path));
        }
        Component below = message != null ? message : outer.isEmpty() ? null : outer.getFirst();
        return new Greeting(message == null ? text("greeting.line.short", arg("mark", painted(paint, mark)), arg("title", path))
                : text("greeting.line", arg("mark", painted(paint, mark)), arg("title", path), arg("message", message)),
                title, below == null ? Component.empty() : text("greeting.subtitle", arg("message", below)));
    }

    private String paint(Domain domain) {
        return Paint.of(titles.snapshot(), domain, viewer).name().toLowerCase(Locale.ROOT);
    }

    private Component painted(String paint, Component called) {
        Component original = render.apply(called);
        Component styled = render.apply(text("greeting.paint." + paint, arg("name", original)));
        return styled instanceof TranslatableComponent ? original : styled;
    }

    /// 前面已经写着上级领地时的称呼。
    private Component called(Domain domain) {
        return titles.isNamed(domain) ? Texts.domain(domain) : isPart(domain) ? text("title.sub")
                : domain.owner().equals(viewer) ? text("title.own") : titles.of(domain);
    }

    private Component left(Domain domain) {
        return titles.isNamed(domain) ? text("greeting.left", arg("domain", Texts.domain(domain)))
                : isPart(domain) ? text("greeting.left.sub")
                : domain.owner().equals(viewer) ? text("greeting.left.own") : text("greeting.left", arg("domain", titles.of(domain)));
    }

    /// 称呼里已经写了主人是谁的，不再写一遍。
    private Component welcome(Domain domain) {
        if (domain.owner().equals(viewer)) {
            return text("greeting.back");
        }
        Role role = Role.of(titles.snapshot(), domain, viewer);
        Component known = text("role." + role.name().toLowerCase(Locale.ROOT));
        if (tellsOwner(domain)) {
            return role == Role.GUEST ? text("greeting.visit") : text("greeting.role", arg("role", known));
        }
        return role == Role.GUEST ? text("title.of", arg("owner", owner(domain)))
                : text("greeting.owner_role", arg("owner", owner(domain)), arg("role", known));
    }

    private boolean tellsOwner(Domain domain) {
        Domain parent = titles.parent(domain);
        return parent != null && isPart(domain) ? tellsOwner(parent) : !titles.isNamed(domain);
    }

    /// 和上级领地是同一个主人的子领地。
    private boolean isPart(Domain domain) {
        Domain parent = titles.parent(domain);
        return parent != null && parent.owner().equals(domain.owner());
    }

    private String owner(Domain domain) {
        return titles.names().name(domain.owner());
    }

    /// 领地和它的各级上级，从里到外。
    private List<Domain> chain(@Nullable Domain domain) {
        List<Domain> chain = new ArrayList<>();
        for (Domain at = domain; at != null; at = titles.parent(at)) {
            chain.add(at);
        }
        return chain;
    }

    /// 主人填写的消息，由最里面的一块决定。可以用 `{player}`、`{owner}`、`{domain}`；
    /// 先替换再解析会让名字里的标签生效，所以解析之后再替换。
    private @Nullable Component custom(List<Domain> domains, Function<Appearance, @Nullable String> message) {
        for (Domain domain : domains) {
            String source = message.apply(domain.appearance());
            if (source != null) {
                return Texts.playerText(source)
                        .replaceText(builder -> builder.matchLiteral("{player}").replacement(Component.text(name)))
                        .replaceText(builder -> builder.matchLiteral("{owner}").replacement(Component.text(owner(domain))))
                        .replaceText(builder -> builder.matchLiteral("{domain}").replacement(render.apply(titles.of(domain))));
            }
        }
        return null;
    }
}
