package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class ChildPage extends DomainPage {
    ChildPage(DomainId parent) { super(parent); }

    @Override public String id() { return "child"; }

    static @Nullable Component blocked(View view, DomainRecord record, Role role) {
        Component reason = denied(view, record, cn.chlchun.yiyundomain.api.Management.CHILD_CREATE);
        if (reason != null) { return reason; }
        if (!view.has(Permissions.CREATE)) { return text("ui.need.permission"); }
        if (view.isRemote(record.domain()) || !record.domain().world().equals(view.here().world())) { return text("network.on_site"); }
        return null;
    }

    @Override
    protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        Component reason = blocked(view, record, role);
        if (reason != null) { screen.info(reason); return; }
        Domain parent = record.domain();
        screen.info("ui.card.parent", Texts.domain(parent));
        screen.info(text("ui.child.hint"));
        screen.button("wand", Icons.WAND).primary().on((next, _) -> start(next, parent, null, true));
        var draft = view.draft();
        if (draft != null && draft.session().domain() == null && !draft.staged() && parent.world().equals(draft.session().world())) {
            screen.button("selection", Icons.CONFIRM).on((next, _) -> start(next, parent, draft.session().draft(), false));
        }
        screen.button("around", Icons.HERE).on((next, _) -> start(next, parent, null, false));
        screen.button("floors", Icons.HEIGHT).opens(() -> new FloorsPage(domain));
        if (parent.shape().regions().size() > 1) {
            screen.list(text("ui.regions.empty"));
            for (var region : parent.shape().regions()) {
                screen.entry("part_" + region.id(), Icons.BORDER, text("ui.child.region", arg("id", region.id()), arg("name", region.name())))
                        .line(Texts.size(region.bounds())).on((next, _) -> start(next, parent, region.bounds(), false));
            }
        }
    }

    private static void start(View view, Domain parent, @Nullable Cuboid bounds, boolean wand) {
        view.act((platform, player) -> {
            if (!platform.editor().bind(player, parent, bounds)) { view.fail(text("ui.regions.busy")); return; }
            if (!wand) { view.replace(new CreatePage()); return; }
            view.close();
            platform.editor().focus(player, () -> platform.ui().open(player, new CreatePage()));
        });
    }
}
