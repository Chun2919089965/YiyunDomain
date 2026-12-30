package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Appearance.MapLook;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.DomainAction;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;

final class MapPage extends DomainPage {
    private long version = -1;
    private boolean privateMode;
    MapPage(DomainId domain) { super(domain); }
    @Override public String id() { return "webmap"; }

    @Override protected void fill(View view, DomainRecord record, Role role, Screen.Builder screen) {
        var look = record.domain().appearance().map();
        if (version < 0) { version = record.domain().version(); }
        if (privateMode != view.privateMap()) {
            privateMode = view.privateMap();
            form().clear();
        }
        screen.input("label", Icons.EDIT, look.label(), 64).desc();
        if (view.allowMapColors()) {
            screen.input("fill", Icons.APPEARANCE, look.fill(), 7).desc();
            screen.input("stroke", Icons.BORDER, look.stroke(), 7).desc();
            screen.number("opacity", Icons.HEIGHT, look.opacity(), -1, 100, 1).desc();
        }
        boolean optIn = privateMode;
        boolean hidden = look.hidden() || optIn && !record.domain().owner().equals(look.publishedBy());
        if (optIn && view.hasText(id(), "ui.webmap.private")) { screen.info(text("ui.webmap.private")); }
        if (view.allowMapHide() || hidden) { screen.toggle("hidden", Icons.MAP, hidden).desc(); }
        screen.toggle("hide_owner", Icons.MANAGER, look.hideOwner());
        screen.toggle("hide_description", Icons.HELP, look.hideDescription());
        screen.toggle("hide_members", Icons.MEMBERS, look.hideMembers());
        var denied = denied(view, record, role, Role.OWNER);
        screen.button("reset", Icons.RESET).blocked(denied).on((next, _) -> {
            for (String key : java.util.List.of("label", "fill", "stroke")) { form().set(key, ""); }
            form().set("opacity", "-1");
            next.refresh();
        });
        screen.button("save", Icons.SAVE).primary().blocked(denied).on((next, _) -> {
            if (optIn != next.privateMap()) { next.replace(new MapPage(domain)); return; }
            try {
                var changed = new MapLook(form().text("label"), next.allowMapColors() ? form().text("fill") : look.fill(),
                        next.allowMapColors() ? form().text("stroke") : look.stroke(),
                        next.allowMapColors() ? (int) form().number("opacity") : look.opacity(), form().on("hidden"),
                        form().on("hide_owner"), form().on("hide_description"), form().on("hide_members"),
                        form().on("hidden") ? null : optIn ? record.domain().owner() : look.publishedBy());
                var request = new DomainAction.MapAppearance(domain, version, changed);
                next.run(() -> next.services().domains().mapAppearance(next.actor(), request), saved -> {
                    version = saved.version();
                    next.notice(text("ui.saved"));
                });
            } catch (IllegalArgumentException error) { next.fail(text("ui.webmap.invalid")); }
        });
    }
}
