package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;

final class MyPermissionsPage extends Page {
    private final DomainId domain;

    MyPermissionsPage(DomainId domain) { this.domain = domain; }

    @Override public String id() { return "simulation"; }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui.simulation.mine"), Icons.RULES);
        var snapshot = view.snapshot();
        var current = snapshot.domain(domain);
        if (current == null) { return screen.info(text("ui.gone.text")).build(); }
        screen.info(Texts.domain(current)).list(text("ops.empty"));
        String query = searchList(view, screen);
        var flags = snapshot.flags();
        var keys = FlagChoices.leaves(view, FlagKind.PRIVILEGE).filter(key -> {
            int index = flags.requireId(key);
            if (key.equals(BuiltinFlags.GRANT_FLIGHT)) { return false; }
            if (key.equals(BuiltinFlags.FLY)) {
                return (!flags.isDisabled(index) || !flags.isDisabled(flags.requireId(BuiltinFlags.GRANT_FLIGHT)))
                        && FlagChoices.matchesFlag(view, key, query);
            }
            return !flags.isDisabled(index)
                    && flags.spec(index).visibility() != FlagVisibility.ADMIN && FlagChoices.matchesFlag(view, key, query);
        }).toList();
        screen.rows(keys, (rows, key) -> {
            boolean allowed = snapshot.explainPrivilege(current, view.player(), key).allowed();
            if (key.equals(BuiltinFlags.FLY)) {
                var mode = FlightEntry.Mode.resolve(allowed, snapshot.explainPrivilege(current, view.player(), BuiltinFlags.GRANT_FLIGHT).allowed());
                rows.entry("flag_" + flags.requireId(key), RuleEntries.display(view, key), text("ui.flight.name"))
                        .line(mode.label()).about(mode.detail()).state(mode.state);
                return;
            }
            rows.entry("flag_" + flags.requireId(key), FlagChoices.icon(view, key), RuleEntries.label(view, key))
                    .line(text(allowed ? "value.allow" : "value.deny")).state(allowed);
        });
        return screen.build();
    }
}
