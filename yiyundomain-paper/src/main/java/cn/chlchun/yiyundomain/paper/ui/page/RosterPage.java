package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import net.kyori.adventure.text.Component;

abstract class RosterPage<Key> extends Page {
    final Set<Key> selected = new LinkedHashSet<>();

    record Row(String id, Icon icon, Component name, List<Component> facts) { }

    @Override protected void changed(View view, String field) {
        if (field.equals("selection")) { firstPage(); }
        super.changed(view, field);
    }

    final <Target> void choices(View view, Screen.Builder screen, int capacity, List<Target> candidates,
                                Function<Target, Key> key, BiPredicate<View, Target> editable, Function<Target, Row> card) {
        screen.choice("selection", Icons.FILTER, "all", List.of("all", "inside", "outside").stream()
                .map(option -> new Input.Option(option, text("ui." + id() + ".selection." + option))).toList());
        var limit = text("ui." + id() + ".capacity", arg("max", capacity));
        var choices = candidates.stream().filter(candidate -> switch (form().text("selection")) {
            case "inside" -> selected.contains(key.apply(candidate));
            case "outside" -> !selected.contains(key.apply(candidate));
            default -> true;
        }).toList();
        screen.button("select_page", Icons.ADD).desc().blocked(selected.size() >= capacity ? limit : null).on((next, _) -> {
            for (var candidate : visibleRows(choices)) {
                if (selected.size() >= capacity) { break; }
                if (editable.test(next, candidate)) { selected.add(key.apply(candidate)); }
            }
            next.refresh();
        });
        screen.button("clear_page", Icons.REMOVE).desc().on((next, _) -> {
            for (var candidate : visibleRows(choices)) {
                if (editable.test(next, candidate)) { selected.remove(key.apply(candidate)); }
            }
            next.refresh();
        });
        screen.rows(choices, (rows, candidate) -> {
            var value = key.apply(candidate);
            boolean inside = selected.contains(value);
            var row = card.apply(candidate);
            var item = rows.entry(row.id(), row.icon(), row.name()).state(inside ? "selected" : "")
                    .line(text(inside ? "ui.selection.yes" : "ui.selection.no"));
            row.facts().forEach(item::line);
            item.blocked(!editable.test(view, candidate) ? text("ui.grant.locked") : null)
                    .blocked(!inside && selected.size() >= capacity ? limit : null)
                    .hint(text(view.dialog() ? "ui.selection.toggle" : "ui.selection.shortcut"))
                    .on((next, click) -> {
                        if (!editable.test(next, candidate)) { next.fail(text("ui.grant.locked")); return; }
                        if (click.isRight()) { next.open(detail(id(), row)); return; }
                        if (!selected.remove(value)) {
                            if (selected.size() >= capacity) { next.fail(limit); return; }
                            selected.add(value);
                        }
                        next.refresh();
                    });
        });
    }

    static Page detail(String page, Row row) {
        return new Page() {
            @Override public String id() { return page; }
            @Override public Screen render(View view) {
                var screen = Screen.of(this, row.name(), row.icon()).variant("detail").info(row.name());
                row.facts().forEach(screen::fact);
                screen.fact(Component.text(row.id().substring(row.id().indexOf('_') + 1)));
                return screen.build();
            }
        };
    }
}
