package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import net.kyori.adventure.text.Component;

final class FloorsPage extends DomainPage {
    private DomainService.Floors preview;
    private DomainService.FloorQuote quote;

    FloorsPage(DomainId parent) { super(parent); }
    @Override public String id() { return "floors"; }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Component reason = ChildPage.blocked(view, record, role);
        if (reason != null) { screen.info(reason); return; }
        Domain parent = record.domain();
        screen.info("ui.card.owner", Component.text(view.name(parent.owner())));
        if (preview != null && preview.parent().version() != parent.version()) {
            preview = null;
            screen.info(text("ui.regions.stale"));
        }
        if (preview != null) {
            screen.info(text("ui.floors.total", arg("count", quote.floors().size()), arg("price", view.money(quote.total().amount()))));
            screen.argument("price", view.money(quote.total().amount())).argument("floor_count", Component.text(quote.floors().size()));
            screen.list(text("ui.regions.empty"));
            for (var item : quote.floors()) {
                Domain floor = item.domain();
                screen.entry("floor_" + floor.bounds().minY(), Icons.SUBDOMAIN, Component.text(floor.name()))
                        .argument("name", floor.name()).argument("price", view.money(item.spent().amount()))
                        .argument("from", floor.bounds().minY()).argument("to", floor.bounds().maxY())
                        .line(text("ui.card.from_to", arg("from", floor.bounds().minY()), arg("to", floor.bounds().maxY())))
                        .line(RegionsPage.summary(floor.shape())).line("ui.create.price", view.money(item.spent().amount()));
            }
            screen.button("edit", Icons.EDIT).on((next, _) -> { preview = null; firstPage(); next.refresh(); });
            screen.button("world", Icons.WAND).on((next, _) -> next.act((platform, player) -> {
                platform.sessions().of(player).editor().previewFloors(parent, quote);
                next.leave();
            }));
            screen.button("confirm", Icons.CONFIRM).primary().on((next, _) -> {
                var plan = preview;
                var total = quote.total();
                if (!next.has(Permissions.CREATE)) { next.fail(text("ui.need.permission")); return; }
                if (!next.here().world().equals(parent.world())) { next.fail(text("network.on_site")); return; }
                next.run(() -> next.services().domains().createFloors(next.actor(), plan, next.limits(parent), next.height(), total), updated -> {
                    preview = null;
                    next.replace(new SubdomainsPage(updated.id()));
                    next.celebrate(text("ui.floors.done"));
                });
            });
            return;
        }
        var bounds = parent.isFlat() ? parent.bounds().withHeight(view.height().minY(), view.height().maxY()) : parent.bounds();
        screen.info(text("ui.floors.hint"));
        screen.number("bottom", Icons.HERE, Math.clamp(view.here().y(), bounds.minY(), bounds.maxY()), bounds.minY(), bounds.maxY(), 1);
        screen.number("height", Icons.HEIGHT, Math.min(5, bounds.sizeY()), 1, bounds.sizeY(), 1);
        screen.number("count", Icons.ADD, 2, 1, 32, 1);
        screen.number("gap", Icons.BORDER, 0, 0, bounds.sizeY(), 1);
        screen.input("pattern", Icons.EDIT, parent.name().substring(0, Math.min(27, parent.name().length())) + "_{n}", 33);
        boolean configure = view.can(parent, cn.chlchun.yiyundomain.api.Management.SETTINGS);
        if (configure) {
            screen.toggle("members", Icons.MEMBERS, true);
            screen.toggle("rules", Icons.RULES, true);
        }
        screen.button("preview", Icons.MAP).primary().on((next, _) -> {
            if (!next.has(Permissions.CREATE)) { next.fail(text("ui.need.permission")); return; }
            if (!next.here().world().equals(parent.world())) { next.fail(text("network.on_site")); return; }
            if (!form().text("pattern").contains("{n}")) { next.fail(text("ui.floors.hint")); return; }
            var input = new DomainService.Floors(Draft.Parent.of(parent), (int) form().number("bottom"), (int) form().number("height"),
                    (int) form().number("count"), (int) form().number("gap"), form().text("pattern"),
                    configure ? new DomainSettings(form().on("members"), form().on("rules")) : DomainSettings.DEFAULT);
            var result = next.services().domains().previewFloors(next.snapshot(), next.actor(), input, next.limits(parent), next.height(), next.now());
            if (!result.isOk()) { next.fail(next.failures(result.error())); return; }
            quote = result.value();
            preview = input;
            next.refresh();
        });
    }
}
