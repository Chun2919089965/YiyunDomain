package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.core.flag.BuiltinFlags.FLY;
import static cn.chlchun.yiyundomain.core.flag.BuiltinFlags.GRANT_FLIGHT;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.DomainFlight.Policy;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.paper.ui.Click;
import cn.chlchun.yiyundomain.paper.ui.OptionWindow;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class FlightEntry {
    private FlightEntry() {}

    enum Mode {
        INHERIT(null, "inherit", "inherit"),
        GRANT(Policy.GRANT, "grant", "allow"),
        EXISTING(Policy.PASS_THROUGH, "existing", "existing"),
        DENY(Policy.DENY, "deny", "deny");

        final @Nullable Policy policy;
        final String key;
        final String state;

        Mode(@Nullable Policy policy, String key, String state) {
            this.policy = policy;
            this.key = key;
            this.state = state;
        }

        Component label() { return text("ui.flight.mode." + key); }
        Component detail() { return text("ui.flight.detail." + key); }
        Component summary() { return text("ui.flight.summary", arg("mode", label())); }

        static Mode resolve(boolean permit, boolean grant) {
            return switch (Policy.resolve(permit, grant)) {
                case GRANT -> GRANT;
                case PASS_THROUGH -> EXISTING;
                case DENY -> DENY;
            };
        }
    }

    private record Options(boolean permit, boolean grant, boolean resume) {
        static Options forTarget(View view, RuleTarget target) {
            var table = view.snapshot().flags();
            boolean permit = target.visible(view, FLY) && !table.locked(table.requireId(FLY));
            boolean grant = target.visible(view, GRANT_FLIGHT) && !table.locked(table.requireId(GRANT_FLIGHT))
                    && (permit || target.result(view, FLY) == TriState.ALLOW);
            return new Options(permit, grant, !grant && target.result(view, GRANT_FLIGHT) == TriState.ALLOW);
        }

        Mode configured(RuleSet rules) {
            TriState gate = permit ? rules.get(FLY) : TriState.INHERIT;
            TriState ability = grant ? rules.get(GRANT_FLIGHT) : TriState.INHERIT;
            if (!gate.isSet() && !ability.isSet()) { return Mode.INHERIT; }
            return Mode.resolve(gate != TriState.DENY, ability == TriState.ALLOW);
        }

        Component choice(Mode mode) {
            return resume && mode == Mode.EXISTING ? text("ui.flight.resume") : mode.label();
        }

        Mode next(Mode own, Click click) {
            if (click == Click.SHIFT_LEFT) { return Mode.INHERIT; }
            List<Mode> modes = !grant ? List.of(Mode.INHERIT, Mode.EXISTING, Mode.DENY)
                    : !permit ? List.of(Mode.INHERIT, Mode.GRANT, Mode.EXISTING)
                    : List.of(Mode.INHERIT, Mode.GRANT, Mode.EXISTING, Mode.DENY);
            return modes.get(OptionWindow.next(modes.indexOf(own), modes.size(), click));
        }

        void save(View view, RuleTarget target, Mode mode) {
            if (permit && grant && target instanceof RuleTarget.InDomain domain) {
                RuleTarget.run(view, () -> domain.setFlight(view, mode.policy), view::refresh);
            } else {
                TriState value = mode == Mode.INHERIT ? TriState.INHERIT : TriState.of(permit ? mode != Mode.DENY : mode == Mode.GRANT);
                RuleTarget.run(view, () -> target.set(view, List.of(permit ? FLY : GRANT_FLIGHT), value), view::refresh);
            }
        }
    }

    static boolean listed(View view, RuleTarget target, FlagKey key) {
        if (key.equals(GRANT_FLIGHT)) { return false; }
        return target.visible(view, key) || key.equals(FLY) && target.visible(view, GRANT_FLIGHT);
    }

    static Mode effective(View view, RuleTarget target) {
        TriState permit = target.result(view, FLY);
        return permit == TriState.INHERIT ? Mode.INHERIT
                : Mode.resolve(permit == TriState.ALLOW, target.result(view, GRANT_FLIGHT) == TriState.ALLOW);
    }

    static Component stored(RuleSet rules) {
        TriState gate = rules.get(FLY);
        TriState ability = rules.get(GRANT_FLIGHT);
        if (gate == TriState.INHERIT) {
            return switch (ability) {
                case INHERIT -> Mode.INHERIT.label();
                case ALLOW -> text("ui.flight.conditional");
                case DENY -> text("ui.flight.no_grant");
            };
        }
        if (gate == TriState.DENY) {
            return ability == TriState.ALLOW ? text("ui.flight.suspended") : Mode.DENY.label();
        }
        return ability == TriState.INHERIT ? text("ui.flight.release") : Mode.resolve(true, ability == TriState.ALLOW).label();
    }

    static boolean duplicate(FlagKey key, RuleSet rules) {
        return key.equals(GRANT_FLIGHT) && rules.get(FLY).isSet();
    }

    static Component preview(FlagKey key, RuleSet rules, Component other) {
        if (!key.equals(FLY) && !key.equals(GRANT_FLIGHT)) { return other; }
        return text("ui.flight.summary", arg("mode", stored(rules)));
    }

    static void toggle(View view, RuleTarget target, @Nullable Component denied, Screen.Builder screen) {
        var options = Options.forTarget(view, target);
        var rules = Objects.requireNonNullElse(target.rules(view), RuleSet.EMPTY);
        var own = options.configured(rules);
        var selected = options.permit() && options.grant() ? stored(rules) : options.choice(own);
        var result = effective(view, target);
        boolean locked = !options.permit() && !options.grant();
        Component name = text("ui.flight.name");
        var item = screen.entry("flag_" + FLY.path(), RuleEntries.display(view, FLY), name)
                .argument("flag", name).argument("flag_key", FLY.asString()).argument("choice", selected)
                .state(locked ? "locked" : own.state);
        if (!locked) { item.line("ui.choice.selected", selected); }
        item.line("ui.rule.now", result.label()).line(result.detail());
        if (target instanceof RuleTarget.OfRole) {
            if (result == Mode.EXISTING) { item.line(text("ui.flight.role")); }
        } else {
            item.line(target.effective(view, result == Mode.GRANT ? GRANT_FLIGHT : FLY).source());
            if (!locked && !options.permit()) { item.line(text("ui.flight.fixed_gate")); }
            if (!locked && !options.grant()) {
                var flags = view.snapshot().flags();
                item.line(text(options.resume() ? "ui.flight.protected" : flags.locked(flags.requireId(GRANT_FLIGHT))
                        ? "ui.flight.fixed_ability" : "ui.flight.restricted"));
            }
        }
        if (locked || denied != null) {
            item.blocked(locked ? text("ui.rule.locked") : denied);
            return;
        }
        Component left = options.choice(options.next(own, Click.LEFT));
        if (view.dialog()) {
            item.line("ui.rule.next", left);
        } else {
            item.hint(text("ui.hint.rule_cycle", arg("left", left), arg("right", options.choice(options.next(own, Click.RIGHT)))));
            if (own != Mode.INHERIT) { item.hint(text("ui.hint.rule_reset")); }
        }
        item.on((current, click) -> {
            Mode next = options.next(own, click);
            if (next == own) { return; }
            if (!rules.equals(target.rules(current)) || !options.equals(Options.forTarget(current, target))) { current.refresh(); return; }
            options.save(current, target, next);
        });
    }
}
