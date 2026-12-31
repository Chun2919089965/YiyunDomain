package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.FlagMenus;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.jspecify.annotations.Nullable;

final class FlagChoices {
    private FlagChoices() {}

    static Stream<FlagKey> leaves(View view, FlagKind kind) {
        var flags = view.snapshot().flags();
        if (view.flagMenus() == FlagMenus.EMPTY) {
            return flags.keys().stream().filter(key -> flags.kind(flags.requireId(key)) == kind && !flags.isCategory(flags.requireId(key)));
        }
        return view.flagMenus().groups().stream().filter(group -> group.kind() == kind)
                .flatMap(group -> group.flags().stream()).distinct();
    }

    static Icon icon(View view, FlagKey key) {
        Icon icon = view.flagMenus().icons().get(key);
        return icon == null ? RuleEntries.icon(view.snapshot().flags(), key) : icon;
    }

    static boolean matches(View view, String query, Object... terms) {
        if (query.isEmpty()) { return true; }
        for (Object term : terms) {
            String label = term instanceof Component component ? view.plain(component) : term.toString();
            if (label.toLowerCase(Locale.ROOT).contains(query)) { return true; }
        }
        return false;
    }

    private static boolean named(View view, FlagKey key, String query) {
        if (matches(view, query, key.asString(), RuleEntries.label(view, key))) { return true; }
        var group = view.flagMenus().byKey().get(key);
        var label = group == null ? Component.translatable(view.snapshot().flags().spec(view.snapshot().flags().requireId(key)).translationKey())
                : Texts.flag(FlagKey.builtin(group.id()));
        for (Locale locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.US)) {
            var rendered = GlobalTranslator.render(label, locale);
            if (PlainTextComponentSerializer.plainText().serialize(rendered).toLowerCase(Locale.ROOT).contains(query)) { return true; }
        }
        return false;
    }

    static boolean matchesFlag(View view, FlagKey key, String query) {
        if (query.isEmpty() || named(view, key, query)) { return true; }
        var flags = view.snapshot().flags();
        for (int parent = flags.parent(flags.requireId(key)); parent >= 0; parent = flags.parent(parent)) {
            if (named(view, flags.key(parent), query)) { return true; }
        }
        return view.flagMenus().groups().stream().anyMatch(group -> group.flags().contains(key) && named(view, group.key(), query));
    }

    static void show(View view, Screen.Builder screen, @Nullable FlagKey category, String query, Predicate<FlagKey> include,
                     Function<FlagKey, Page> open, BiConsumer<FlagKey, Screen.Builder.Item> choose) {
        var flags = view.snapshot().flags();
        var available = new LinkedHashSet<FlagKey>();
        leaves(view, FlagKind.PRIVILEGE).forEach(key -> {
            int index = flags.requireId(key);
            if (!flags.locked(index) && !flags.isCategory(index) && !flags.spec(index).grant()
                    && flags.spec(index).visibility() != FlagVisibility.ADMIN && include.test(key)) {
                available.add(key);
            }
        });
        if (query.isEmpty()) {
            var groups = new LinkedHashMap<FlagKey, List<FlagKey>>();
            for (var group : view.flagMenus().groups()) {
                if (group.kind() == FlagKind.PRIVILEGE) { groups.put(group.key(), group.flags()); }
            }
            if (groups.isEmpty()) {
                for (var root : Cards.roots(view, FlagKind.PRIVILEGE)) {
                    if (flags.isCategory(flags.requireId(root))) { groups.put(root, flags.leaves(root)); }
                }
            }
            if (category == null) {
                groups.forEach((key, leaves) -> {
                    long count = leaves.stream().filter(available::contains).count();
                    if (count == 0) { return; }
                    screen.entry("category_" + key.path(), RuleEntries.display(view, key), RuleEntries.label(view, key))
                            .line(text("ui.pick.count", arg("count", count))).hint(text("ui.hint.category")).opens(() -> open.apply(key));
                });
                groups.values().forEach(available::removeAll);
            } else {
                screen.info(RuleEntries.label(view, category));
                available.retainAll(groups.getOrDefault(category, List.of()));
            }
        }
        for (var key : available) {
            if (!matchesFlag(view, key, query)) { continue; }
            boolean flight = key.equals(BuiltinFlags.FLY);
            var row = screen.entry("flag_" + flags.requireId(key), icon(view, key), flight ? text("ui.flight.name") : RuleEntries.label(view, key))
                    .line(flight ? text("ui.flight.release") : Component.text(key.asString()));
            view.flagMenus().descriptions().getOrDefault(key, List.of()).forEach(line -> row.about(Component.text(line)));
            choose.accept(key, row);
        }
    }
}
