package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.permission.Decision;
import cn.chlchun.yiyundomain.core.permission.ManagementAccess;
import cn.chlchun.yiyundomain.core.permission.PermissionEvaluator;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import org.jspecify.annotations.Nullable;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import java.util.Locale;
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

    private final Authority.@Nullable Binding preview;
    private final @Nullable Page review;

    public SimulationPage(DomainId domain, UUID target) { this(domain, target, null, null); }

    SimulationPage(DomainId domain, UUID target, Authority.@Nullable Binding preview, @Nullable Page review) {
        this.review = review;
        this.preview = preview;
        this.domain = domain;
        this.target = target;
    }

    @Override public String id() { return "simulation"; }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui.simulation.title"), Icons.RULES);
        var snapshot = view.snapshot();
        var current = snapshot.domain(domain);
        boolean admin = current != null && view.has(Permissions.ADMIN) && view.administers(current);
        boolean own = current != null && current.owner().equals(view.player()) && !snapshot.isLeased(domain);
        if (current == null || !own && !admin) { return screen.info(text("ui.need.permission")).build(); }
        var book = snapshot.roles(view.player());
        var omitted = preview == null ? null : book.authority().bindings().stream().filter(preview::equals).findFirst().orElse(null);
        if (preview != null && (!own || omitted == null || !omitted.applies(current, book.authority()))) {
            return screen.info(text("ui.gone.text")).build();
        }
        screen.info(Texts.domain(current)).info(target.equals(VISITOR) ? text("ui.simulation.guest") : Component.text(view.name(target)));
        if (omitted != null) {
            screen.info(text("ui.simulation.preview")).info(GrantsPage.audience(view, book.authority(), omitted.source()));
            screen.button("revoke", Icons.REMOVE).danger().on((next, _) -> GrantsPage.revoke(next, book, omitted, review == null ? this : review));
        } else {
            screen.button("owner", Icons.HOME).on((next, _) -> next.replace(new SimulationPage(domain, current.owner())));
            screen.button("guest", Icons.HERE).on((next, _) -> next.replace(new SimulationPage(domain, VISITOR)));
        }
        screen.info(text("ui.simulation.order"));
        screen.button("player", Icons.MEMBERS).opens(() -> new PlayerPicker(text("ui.simulation.player"), _ -> true,
                (next, selected) -> next.replace(new SimulationPage(domain, selected, preview, review))).withSelf());
        var flags = snapshot.flags();
        var evaluator = new PermissionEvaluator(flags);
        var world = snapshot.worldRules(current.world());
        var inspection = evaluator.inspection(snapshot, current, world, target, null);
        var remaining = omitted == null ? null : evaluator.inspection(snapshot, current, world, target, omitted);
        screen.search(view, Icons.SEARCH, 64);
        if (view.dialog()) { screen.button("search", Icons.SEARCH).on((next, _) -> changed(next, "query")); }
        String query = form().text("query").strip().toLowerCase(Locale.ROOT);
        var checks = new java.util.ArrayList<Object>();
        if (omitted == null) { checks.addAll(java.util.List.of(Management.values())); }
        for (var key : flags.keys()) {
            int index = flags.requireId(key);
            if (flags.isCategory(index) || key.equals(BuiltinFlags.GRANT_FLIGHT)
                    || !admin && flags.spec(index).visibility() == FlagVisibility.ADMIN) { continue; }
            if (omitted != null && (flags.kind(index) != FlagKind.PRIVILEGE || flags.spec(index).grant()
                    || omitted.flag() != null && !key.equals(omitted.flag()))) { continue; }
            if (omitted != null && omitted.role() != null) {
                var role = book.find(omitted.role());
                if (role == null || flags.decidingAncestor(role.rules(), index) < 0) { continue; }
            }
            checks.add(key);
        }
        if (!query.isEmpty()) {
            checks.removeIf(check -> {
                if (BuiltinFlags.FLY.equals(check)) {
                    return !FlagChoices.matchesFlag(view, BuiltinFlags.FLY, query)
                            && !(admin && FlagChoices.matchesFlag(view, BuiltinFlags.GRANT_FLIGHT, query));
                }
                String key = check instanceof Management operation ? operation.key() : ((FlagKey) check).asString();
                var name = check instanceof Management ? text("ui.management." + key) : Texts.flag((FlagKey) check);
                return !key.contains(query) && !view.plain(name).toLowerCase(Locale.ROOT).contains(query);
            });
        }
        screen.list(text("ops.empty"));
        screen.rows(checks, (rows, check) -> {
            if (check instanceof Management operation) {
                var decision = ManagementAccess.explain(snapshot, current, target, operation);
                var entry = rows.entry("management_" + operation.name(), Icons.MANAGER, text("ui.management." + operation.key()))
                        .line(text(decision.allowed() ? "value.allow" : "value.deny")).state(decision.allowed());
                String layer = decision.source().split(":", 2)[0];
                entry.line(text("ui.simulation.source." + layer));
                if (admin) { entry.line(Component.text(decision.source())); }
                return;
            }
            var key = (FlagKey) check;
            int index = flags.requireId(key);
            boolean environment = flags.kind(index) == FlagKind.ENVIRONMENT;
            var report = environment ? null : inspection.apply(key);
            var decision = report == null ? snapshot.explainEnvironment(current, key) : report.result();
            if (key.equals(BuiltinFlags.FLY)) {
                var ability = inspection.apply(BuiltinFlags.GRANT_FLIGHT);
                var mode = FlightEntry.Mode.resolve(decision.allowed(), ability.result().allowed());
                var source = mode == FlightEntry.Mode.GRANT ? ability.result() : decision;
                var entry = rows.entry("flag_" + index, RuleEntries.display(view, key), text("ui.flight.name"))
                        .state(mode.state).line(mode.label()).line(mode.detail()).line(Texts.reason(snapshot, source));
                if (remaining != null) {
                    var after = remaining.apply(key);
                    var afterMode = FlightEntry.Mode.resolve(after.result().allowed(), ability.result().allowed());
                    var afterSource = afterMode == FlightEntry.Mode.GRANT ? ability.result() : after.result();
                    entry.line(text("ui.simulation.after", arg("result", afterMode.label()), arg("reason", Texts.reason(snapshot, afterSource))));
                    describe(view, entry, after);
                } else { describe(view, entry, mode == FlightEntry.Mode.GRANT ? ability : report); }
                if (admin) {
                    entry.line(Component.text(BuiltinFlags.FLY.asString() + " · " + BuiltinFlags.GRANT_FLIGHT.asString()));
                    source.sources().forEach(detail -> entry.line(Component.text(detail)));
                }
                return;
            }
            var entry = rows.entry("flag_" + index, environment ? Icons.ENVIRONMENT : Icons.RULES, Texts.flag(key))
                    .line(text(decision.allowed() ? "value.allow" : "value.deny")).line(Texts.reason(snapshot, decision)).state(decision.allowed());
            if (remaining != null) {
                var after = remaining.apply(key);
                entry.line(text("ui.simulation.after", arg("result", text(after.result().allowed() ? "value.allow" : "value.deny")),
                        arg("reason", Texts.reason(snapshot, after.result()))));
                describe(view, entry, after);
            } else if (report != null) { describe(view, entry, report); }
            if (admin) {
                entry.line(Component.text(key.asString()));
                decision.sources().forEach(source -> entry.line(Component.text(source)));
            }
        });
        return screen.build();
    }

    @Override protected void changed(View view, String field) {
        firstPage();
        view.refresh();
    }

    private static void describe(View view, Screen.Builder.Item entry, PermissionEvaluator.Report report) {
        var snapshot = view.snapshot();
        for (var step : report.steps()) {
            Decision decision = step.decision();
            var source = Texts.reason(snapshot, decision);
            var domain = decision.domain() == null ? null : snapshot.domain(decision.domain());
            if (domain != null && domain.owner().equals(view.player())) {
                var book = snapshot.roles(view.player());
                if (step.binding() != null) {
                    var binding = step.binding();
                    source = GrantsPage.audience(view, book.authority(), binding.source());
                    if (binding.group() != null) { source = source.append(Component.text(" · " + book.authority().group(binding.group()).name())); }
                }
                if (decision.role() != null) { source = source.append(Component.text(" · ")).append(Roles.name(book.find(decision.role()))); }
            }
            entry.line(text(decision == report.result() ? "ui.simulation.winner" : "ui.simulation.masked",
                    arg("source", source), arg("value", text(decision.allowed() ? "value.allow" : "value.deny"))));
        }
    }
}
