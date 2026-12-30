package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.session.AccessSettings;
import cn.chlchun.yiyundomain.paper.ui.Input;
import java.util.Set;

final class BypassPage extends Page {
    @Override public String id() { return "bypass"; }
    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui.bypass.title"), Icons.WAND);
        if (!view.has(Permissions.ADMIN_BYPASS) && AccessSettings.CATEGORIES.stream().noneMatch(category -> view.has(Permissions.ADMIN_BYPASS + "." + category))) {
            return screen.info(text("ui.need.permission")).build();
        }
        screen.info(text("ui.bypass.hint"));
        screen.number("minutes", Icons.TIME, 0, 0, view.accessSettings().maximum(), 1);
        screen.choice("scope", Icons.MAP, "default", List.of("default", "domain", "world", "server").stream()
                .map(scope -> new Input.Option(scope, text("ui.bypass." + scope))).toList());
        screen.button("disable", Icons.REMOVE).state(view.isBypassing()).on((next, _) -> next.act((platform, player) -> {
            platform.sessions().disableBypass(player);
            next.refresh();
        }));
        screen.list(Component.empty());
        var policy = view.accessSettings();
        var choices = new java.util.TreeSet<>(policy.presets().keySet());
        choices.addAll(AccessSettings.CATEGORIES);
        for (String name : choices.stream().sorted(java.util.Comparator.comparingInt(key -> policy.resolve(key).display().order())).toList()) {
            var preset = policy.resolve(name);
            var display = preset.display();
            var categories = preset.categories();
            var label = policy.presets().containsKey(name) ? Component.text(display.name()) : text("ui.bypass.category." + name);
            var item = screen.entry("scope_" + name, display.icon().isEmpty() ? Icons.WAND : cn.chlchun.yiyundomain.paper.ui.Icon.of(display.icon()), label);
            display.description().forEach(line -> item.line(Component.text(line)));
            var details = text("ui.bypass." + preset.scope()).append(Component.text(" · " + preset.minutes() + "m"));
            item.line(details).line(Component.text(String.join(", ", new java.util.TreeSet<>(categories))))
                    .blocked(policy.enabled() && (view.has(Permissions.ADMIN_BYPASS) || categories.stream().allMatch(category -> view.has(Permissions.ADMIN_BYPASS + "." + category)))
                            ? null : text("ui.need.permission"))
                    .on((next, _) -> {
                        int requested = Integer.parseInt(form().text("minutes"));
                        int minutes = requested == 0 ? preset.minutes() : requested;
                        String scope = form().text("scope").equals("default") ? preset.scope() : form().text("scope");
                        java.util.function.Consumer<View> apply = target -> target.act((platform, player) -> {
                            if (!platform.sessions().configure(player, name, preset, minutes, scope)) { target.fail(text("access.help.bypass")); }
                            else { target.notice(text("bypass.enabled")); }
                        });
                        if (preset.confirm()) {
                            next.open(new ConfirmPage(label, List.of(text("ui.bypass." + scope), Component.text(minutes + "m"),
                                    Component.text(String.join(", ", categories))), label, apply));
                        } else { apply.accept(next); }
                    });
        }
        return screen.build();
    }
}
