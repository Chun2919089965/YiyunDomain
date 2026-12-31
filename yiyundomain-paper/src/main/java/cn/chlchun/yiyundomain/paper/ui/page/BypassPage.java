package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.session.AccessSettings;
import cn.chlchun.yiyundomain.paper.session.AccessSettings.Preset;
import cn.chlchun.yiyundomain.paper.session.BypassState.Grant;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.jspecify.annotations.Nullable;

final class BypassPage extends Page {
    private final boolean custom;
    private final Set<String> selected = new HashSet<>();
    private boolean active;

    BypassPage() { this(false); }
    BypassPage(boolean custom) { this.custom = custom; }
    @Override public String id() { return custom ? "bypass_custom" : "bypass"; }
    @Override protected boolean refreshOnTick(View view) { return active || view.isBypassing(); }

    private record Target(@Nullable UUID world, @Nullable DomainId domain) {
        static Target here(View view, String scope) {
            if (scope.equals("server")) { return new Target(null, null); }
            var spot = view.here();
            var current = scope.equals("domain") ? view.snapshot().at(spot.world(), spot.x(), spot.y(), spot.z()) : null;
            return new Target(spot.world(), current == null ? null : current.id());
        }

        Component label(View view) {
            if (domain != null) {
                var record = view.snapshot().domain(domain);
                return text("ui.bypass.domain_name", arg("name", record == null ? domain.value() : record.name()));
            }
            if (world == null) { return text("ui.bypass.server"); }
            return text("ui.bypass.world_name", arg("name", Objects.requireNonNullElse(view.world(world), world.toString())));
        }
    }

    private static boolean permitted(View view, String category) {
        return view.has(Permissions.ADMIN_BYPASS) || view.has(Permissions.ADMIN_BYPASS + "." + category);
    }

    private static @Nullable Component unavailable(View view) {
        if (!view.accessSettings().enabled()) { return text("ui.bypass.disabled"); }
        return AccessSettings.CATEGORIES.stream().anyMatch(category -> permitted(view, category)) ? null : text("ui.need.permission");
    }

    private static List<Component> categories(Set<String> values) {
        var names = AccessSettings.CATEGORY_ORDER.stream().filter(values::contains).map(name -> text("ui.bypass.category." + name)).toList();
        var lines = new ArrayList<Component>();
        for (int start = 0; start < names.size(); start += 3) {
            lines.add(Component.join(JoinConfiguration.separator(Component.text(" · ")), names.subList(start, Math.min(start + 3, names.size()))));
        }
        return lines;
    }

    private static List<Component> status(View view, @Nullable Grant grant) {
        if (grant == null) { return List.of(text("ui.bypass.off")); }
        var here = Target.here(view, "domain");
        var target = new Target(grant.world(), grant.domain());
        long seconds = Math.max(0, (grant.until() - view.now().toEpochMilli() + 999) / 1000);
        var lines = new ArrayList<Component>();
        lines.add(text(grant.inRange(here.world(), here.domain()) ? "ui.bypass.active" : "ui.bypass.outside"));
        Component name = grant.preset() != null ? Component.text(grant.preset())
                : text(grant.categories().equals(AccessSettings.CATEGORIES) ? "ui.bypass.full" : "ui.bypass.custom");
        lines.add(text("ui.bypass.plan", arg("name", name)));
        lines.add(target.label(view));
        lines.add(text("ui.bypass.remaining", arg("minutes", seconds / 60), arg("seconds", seconds % 60)));
        lines.addAll(categories(grant.categories()));
        return lines;
    }

    static boolean summary(View view, Screen.Builder screen) {
        var grant = view.bypassGrant();
        var item = screen.button("bypass", Icons.WAND).state(grant != null).blocked(unavailable(view)).opens(BypassPage::new);
        status(view, grant).forEach(item::line);
        item.shortcut(view, "bypass", grant == null ? null : "disable", (next, _) -> disable(next));
        if (view.dialog()) { disableButton(screen, grant); }
        return grant != null;
    }

    private static void disableButton(Screen.Builder screen, @Nullable Grant grant) {
        screen.button("disable", Icons.REMOVE).blocked(grant == null ? text("ui.bypass.off") : null).danger().on((next, _) -> disable(next));
    }

    private static void disable(View view) {
        view.act((platform, player) -> {
            platform.sessions().disableBypass(player);
            view.notice(text("bypass.disabled"));
        });
    }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui." + id() + ".title"), Icons.WAND);
        var reason = unavailable(view);
        if (reason != null) { return screen.info(reason).build(); }
        var grant = view.bypassGrant();
        active = grant != null;
        status(view, grant).forEach(screen::info);
        screen.info(text(custom ? "ui.bypass.pick" : "ui.bypass.hint"));
        var policy = view.accessSettings();
        screen.choice("scope", Icons.MAP, "default", List.of("default", "domain", "world", "server").stream()
                .map(scope -> new Input.Option(scope, text("ui.bypass." + scope))).toList());
        screen.number("minutes", Icons.TIME, 0, 0, policy.maximum(), 1);
        if (custom) { custom(view, screen); }
        else {
            disableButton(screen, grant);
            screen.button("custom", Icon.of("COMPARATOR")).opens(() -> {
                var page = new BypassPage(true);
                page.form().set("scope", form().text("scope"));
                page.form().set("minutes", form().text("minutes"));
                return page;
            });
            screen.list(text("ui.bypass.empty"));
            policy.presets().keySet().stream().sorted(Comparator.<String>comparingInt(key -> policy.presets().get(key).display().order())
                    .thenComparing(Comparator.naturalOrder())).forEach(key -> preset(view, screen, key, policy.presets().get(key)));
        }
        return screen.build();
    }

    private void preset(View view, Screen.Builder screen, String key, Preset preset) {
        var display = preset.display();
        var label = Component.text(display.name());
        var item = screen.entry("scope_" + key, display.icon().isEmpty() ? Icons.WAND : Icon.of(display.icon()), label);
        display.description().forEach(line -> item.about(Component.text(line)));
        preview(view, item, preset);
        item.hint(text(view.dialog() || preset.confirm() || active ? "ui.bypass.review" : "ui.bypass.enable"))
                .on((next, _) -> request(next, key, label, preset));
    }

    private void custom(View view, Screen.Builder screen) {
        selected.removeIf(category -> !permitted(view, category));
        screen.info(text("ui.bypass.selected", arg("count", selected.size()))).list(Component.empty());
        for (String category : AccessSettings.CATEGORY_ORDER) {
            boolean allowed = permitted(view, category);
            boolean checked = selected.contains(category);
            var item = screen.entry("category_" + category, Icon.of(!allowed ? "GRAY_DYE" : checked ? "LIME_DYE" : "RED_DYE"),
                    text("ui.bypass.category." + category)).state(checked).blocked(allowed ? null : text("ui.need.permission"));
            if (view.accessSettings().resolve(category).confirm()) { item.line(text("ui.bypass.sensitive")); }
            item.line(text(checked ? "ui.bypass.checked" : "ui.bypass.unchecked")).hint(text("ui.bypass.toggle"))
                    .on((next, _) -> {
                        if (!permitted(next, category)) { next.fail(text("ui.need.permission")); return; }
                        if (!selected.add(category)) { selected.remove(category); }
                        next.refresh();
                    });
        }
        screen.button("clear", Icons.RESET).on((next, _) -> { selected.clear(); next.refresh(); });
        var apply = screen.button("apply", Icons.CONFIRM).primary();
        if (selected.isEmpty()) { apply.blocked(text("ui.bypass.none")); return; }
        var key = String.join(",", AccessSettings.CATEGORY_ORDER.stream().filter(selected::contains).toList());
        var preset = view.accessSettings().resolve(key);
        preview(view, apply, preset);
        apply.on((next, _) -> request(next, key, text("ui.bypass.custom"), preset));
    }

    private String scope(Preset preset) { return form().text("scope").equals("default") ? preset.scope() : form().text("scope"); }
    private int minutes(Preset preset) { return form().number("minutes") == 0 ? preset.minutes() : Math.toIntExact(form().number("minutes")); }

    private @Nullable Component invalid(View view, Preset preset, String scope, int minutes, Target target) {
        if (!view.accessSettings().enabled()) { return text("ui.bypass.disabled"); }
        if (!preset.categories().stream().allMatch(category -> permitted(view, category))) { return text("ui.need.permission"); }
        if (!preset.scopes().contains(scope)) { return text(preset.scopes().size() == 1 && preset.scopes().contains("server")
                ? "ui.bypass.server_only" : "ui.bypass.bad_scope"); }
        if (scope.equals("domain") && target.domain() == null) { return text("ui.bypass.wilderness"); }
        if (minutes < 1 || minutes > view.accessSettings().maximum()) { return text("ui.bypass.bad_time", arg("max", view.accessSettings().maximum())); }
        return null;
    }

    private void preview(View view, Screen.Builder.Item item, Preset preset) {
        String scope = scope(preset);
        int minutes = minutes(preset);
        var target = Target.here(view, scope);
        item.line(text("ui.bypass.duration", arg("scope", text("ui.bypass." + scope)), arg("minutes", minutes)));
        if (scope.equals("world") || target.domain() != null) { item.line(target.label(view)); }
        categories(preset.categories()).forEach(item::line);
        if (active) { item.line(text("ui.bypass.replace")); }
        if (preset.confirm()) { item.line(text("ui.bypass.confirm")); }
        if (!view.dialog() || !preset.categories().stream().allMatch(category -> permitted(view, category))) {
            item.blocked(invalid(view, preset, scope, minutes, target));
        }
    }

    private void request(View view, String key, Component label, Preset preset) {
        String scope = scope(preset);
        int minutes = minutes(preset);
        var target = Target.here(view, scope);
        var problem = invalid(view, preset, scope, minutes, target);
        if (problem != null) { view.fail(problem); return; }
        var old = view.bypassGrant();
        boolean review = custom || preset.confirm() || old != null || view.dialog();
        var summary = text("ui.bypass.duration", arg("scope", target.label(view)), arg("minutes", minutes));
        java.util.function.Consumer<View> apply = next -> next.act((platform, player) -> {
            if (review) { next.back(); }
            var error = invalid(next, preset, scope, minutes, target);
            if (error != null) { next.fail(error); return; }
            if (!target.equals(Target.here(next, scope)) || !Objects.equals(old, next.bypassGrant())
                    || !platform.sessions().configure(player, key, preset, minutes, scope)) {
                next.fail(text("ui.bypass.changed")); return;
            }
            next.notice(text("ui.bypass.enabled", arg("name", label), arg("target", summary)));
        });
        if (!review) { apply.accept(view); return; }
        var lines = new ArrayList<Component>();
        lines.add(summary);
        lines.addAll(categories(preset.categories()));
        if (preset.confirm()) { lines.add(text("ui.bypass.confirm")); }
        if (old != null) { lines.add(text("ui.bypass.replace")); }
        view.open(new ConfirmPage(label, lines, text("ui.bypass.accept"), apply));
    }
}
