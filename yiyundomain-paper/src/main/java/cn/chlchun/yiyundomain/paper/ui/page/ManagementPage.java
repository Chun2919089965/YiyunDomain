package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;
import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.service.RoleService;
import java.util.Map;
import org.jspecify.annotations.Nullable;

final class ManagementPage extends Page {
    private final @Nullable RoleId role;
    private final @Nullable Member member;

    ManagementPage(RoleId role) { this.role = role; this.member = null; }
    ManagementPage(Member member) { this.member = member; this.role = null; }
    @Override public String id() { return "management"; }

    @Override public Screen render(View view) {
        var book = view.snapshot().roles(view.player());
        var screen = Screen.of(this, text("ui.management.title"), Icons.MANAGER);
        int uses = 1;
        String key;
        if (member != null) {
            var domain = view.snapshot().domain(member.domain());
            if (domain == null || !domain.owner().equals(view.player()) || !member.equals(view.snapshot().member(member.domain(), member.player()))) {
                return screen.info(text("ui.gone.text")).build();
            }
            key = Authority.personal(domain, member);
            screen.info(Component.text(view.name(member.player())));
        } else if (role != null && book.find(role) != null) {
            key = role.value();
            uses = RoleService.uses(view.snapshot(), view.player(), role);
            screen.info(Roles.name(book.find(role)));
            boolean delegated = book.authority().delegable().contains(key);
            screen.button("delegate", Icons.SEND).desc().state(delegated).on((next, _) -> next.run(() -> next.services().roles()
                    .authority(next.actor(), book.version(), current -> current.delegate(role, !delegated)), _ -> next.refresh()));
        } else { return screen.info(text("failure.no_role")).build(); }
        var impact = text("ui.management.impact", arg("count", uses));
        screen.info(impact).list(Component.empty());
        for (var operation : Management.values()) {
            var value = book.authority().powers().getOrDefault(key, Map.of()).get(operation);
            var nextValue = value == null ? TriState.ALLOW : value ? TriState.DENY : TriState.INHERIT;
            String state = value == null ? "inherit" : value ? "allow" : "deny";
            var label = text("ui.management." + operation.key());
            var change = text("ui.management.change", arg("from", text("ui.management." + state)),
                    arg("to", text("ui.management." + nextValue.name().toLowerCase(java.util.Locale.ROOT))));
            screen.entry(operation.name().toLowerCase(java.util.Locale.ROOT), Icons.RULES, label).state(state).line(change)
                    .on((next, _) -> next.open(new ConfirmPage(label, List.of(change, impact), label, confirm -> confirm.run(() ->
                            confirm.services().roles().authority(confirm.actor(), book.version(), current -> current.power(key, operation, nextValue)),
                            _ -> confirm.back()))));
        }
        return screen.build();
    }
}
