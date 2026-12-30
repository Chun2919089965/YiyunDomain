/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 这里和附近：自己站的这块地，以及周围由近到远的领地。
public final class NearbyPage extends Page {

    private static final List<Integer> RANGES = List.of(128, 256, 512);
    /// 从南开始顺时针，每 45 度一个，和 `atan2(-dx, dz)` 的顺序相同。
    private static final List<String> DIRECTIONS = List.of("south", "southwest", "west", "northwest", "north", "northeast", "east", "southeast");

    @Override
    public String id() {
        return "nearby";
    }

    @Override
    public Screen render(View view) {
        View.Spot at = view.here();
        int reach = RANGES.stream().filter(value -> value.toString().equals(form().text("range"))).findFirst().orElse(RANGES.getFirst());
        Domain here = view.snapshot().at(at.world(), at.x(), at.y(), at.z());
        List<Domain> found = around(view, reach).filter(domain -> !domain.equals(here)).toList();
        Screen.Builder screen = Screen.of(this, text("ui.nearby.title"), Icons.MAP).list(text("ui.nearby.empty", arg("range", reach)));
        screen.argument("range", Component.text(reach)).argument("count", Component.text(found.size()));
        screen.info("ui.nearby.at", text("ui.regions.point", arg("x", at.x()), arg("y", at.y()), arg("z", at.z())));
        screen.info("ui.nearby.found", Component.text(found.size()));
        standing(view, here, screen);
        screen.rows(found, (rows, domain) -> row(view, rows, at, domain));
        screen.choice("range", Icons.SEARCH, Integer.toString(reach), RANGES.stream()
                .map(value -> new Input.Option(value.toString(), text("ui.nearby.range_now", arg("range", value)))).toList());
        if (view.dialog()) {
            screen.button("apply", Icons.CONFIRM).label(text("ui.choice.apply")).on((current, _) -> changed(current, "range"));
        }
        screen.button("show", Icons.BORDER).desc().blocked(here == null && found.isEmpty() ? text("ui.nearby.none", arg("range", reach)) : null).on((v, _) -> {
            v.close();
            v.act((platform, player) -> platform.borders().survey(player));
        });
        return screen.build();
    }

    @Override
    protected void changed(View view, String field) {
        firstPage();
        view.refresh();
    }

    /// 自己站的这块地：是领地就打开它，是荒野就从这里圈地。
    private static void standing(View view, @Nullable Domain here, Screen.Builder screen) {
        if (here == null) {
            screen.button("here", Icons.CREATE).label(text("ui.nearby.here.wilderness")).about(text("ui.nearby.here.wilderness.desc")).primary()
                    .blocked(view.has(Permissions.CREATE) ? null : text("ui.need.permission")).opens(CreatePage::new);
            return;
        }
        Screen.Builder.Item item = screen.button("here", Icons.of(here)).label(text("ui.nearby.here", arg("domain", Texts.domain(here)))).state("selected")
                .line(Cards.whose(view, here)).line(text("ui.card.size_place", arg("size", Texts.footprint(here.shape())), arg("place", Cards.place(view, here))));
        Component trade = Cards.trade(view, Objects.requireNonNull(view.snapshot().record(here.id())));
        if (trade != null) {
            item.line(trade);
        }
        item.opens(() -> new ManagePage(here.id()));
    }

    /// 由近到远。
    private static Stream<Domain> around(View view, int reach) {
        View.Spot at = view.here();
        Cuboid around = new Cuboid(at.x() - reach, -4096, at.z() - reach, at.x() + reach, 4096, at.z() + reach);
        return view.snapshot().intersecting(at.world(), around).stream().filter(domain -> domain.isTopLevel() && distance(at, domain) <= reach)
                .sorted(Comparator.comparingInt((Domain domain) -> distance(at, domain)).thenComparing(Domain::name));
    }

    /// 一句话：最近的领地在哪边、多远。
    static Component nearest(View view) {
        int reach = RANGES.getLast();
        return around(view, reach).findFirst().<Component>map(domain -> text("ui.nearby.nearest", arg("domain", Texts.domain(domain)),
                arg("where", where(view.here(), domain)))).orElseGet(() -> text("ui.nearby.none", arg("range", reach)));
    }

    private static Component where(View.Spot at, Domain domain) {
        int distance = distance(at, domain);
        return distance == 0 ? text("ui.nearby.inside")
                : text("ui.nearby.away", arg("direction", text("direction." + direction(at, domain.shape().nearestHorizontal(at.x(), at.z())))), arg("distance", distance));
    }

    private static void row(View view, Screen.Builder rows, View.Spot at, Domain domain) {
        DomainRecord record = Objects.requireNonNull(view.snapshot().record(domain.id()));
        Cards.domain(view, rows, record, where(at, domain)).argument("distance", distance(at, domain))
                .state(distance(at, domain) == 0 ? "selected" : direction(at, domain.shape().nearestHorizontal(at.x(), at.z())))
                .opens(() -> new ManagePage(domain.id()))
                .shortcut(view, "details", view.isRemote(domain) ? null : "border", (next, _) -> ManagePage.showBorder(next, domain));
    }

    /// 水平方向上离领地边缘多少格；站在上面或里面时为 0。
    static int distance(View.Spot here, Domain domain) {
        Cuboid closest = domain.shape().nearestHorizontal(here.x(), here.z());
        double x = gap(here.x(), closest.minX(), closest.maxX());
        double z = gap(here.z(), closest.minZ(), closest.maxZ());
        return (int) Math.ceil(Math.hypot(x, z));
    }

    static String direction(View.Spot here, Cuboid bounds) {
        double x = gap(here.x(), bounds.minX(), bounds.maxX());
        double z = gap(here.z(), bounds.minZ(), bounds.maxZ());
        return DIRECTIONS.get(Math.floorMod(Math.round(Math.toDegrees(Math.atan2(-x, z)) / 45), DIRECTIONS.size()));
    }

    private static int gap(int at, int min, int max) {
        return at < min ? min - at : at > max ? max - at : 0;
    }
}
