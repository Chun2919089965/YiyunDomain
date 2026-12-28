package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.UUID;
import net.kyori.adventure.text.Component;

public final class SimulationPage extends Page {
    private final DomainId domain;
    private final UUID target;
    private static final UUID VISITOR = new UUID(0, 0);

    public SimulationPage(DomainId domain, UUID target) {
        this.domain = domain;
        this.target = target;
    }

    @Override public String id() { return "simulation"; }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui.simulation.title"), Icons.RULES);
        var snapshot = view.snapshot();
        var current = snapshot.domain(domain);
        if (current == null || !view.has(Permissions.ADMIN) || !view.administers(current)) {
            return screen.info(text("ui.need.permission")).build();
        }
        screen.info(Texts.domain(current)).info(target.equals(VISITOR) ? text("ui.simulation.guest") : Component.text(view.name(target)));
        screen.button("owner", Icons.HOME).on((next, _) -> next.replace(new SimulationPage(domain, current.owner())));
        screen.button("guest", Icons.HERE).on((next, _) -> next.replace(new SimulationPage(domain, VISITOR)));
        screen.button("player", Icons.MEMBERS).opens(() -> new PlayerPicker(text("ui.simulation.player"), _ -> true,
                (next, selected) -> next.replace(new SimulationPage(domain, selected))).withSelf());
        var flags = snapshot.flags();
        screen.list(text("ops.empty"));
        for (var key : flags.keys()) {
            int index = flags.requireId(key);
            if (flags.isCategory(index) || flags.isDisabled(index)) { continue; }
            boolean environment = flags.kind(index) == FlagKind.ENVIRONMENT;
            var decision = environment ? snapshot.explainEnvironment(current, key) : snapshot.explainPrivilege(current, target, key);
            screen.entry("flag_" + index, environment ? Icons.ENVIRONMENT : Icons.RULES, Texts.flag(key))
                    .line(Component.text(key.asString())).line(text(decision.allowed() ? "value.allow" : "value.deny"))
                    .line(Texts.reason(snapshot, decision)).state(decision.allowed());
        }
        return screen.build();
    }
}
