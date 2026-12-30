package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public final class ManagementAccess {
    public record Result(boolean allowed, String source) { }

    private ManagementAccess() { }

    public static boolean allows(DomainGraph graph, Domain domain, UUID player, Management operation) {
        return explain(graph, domain, player, operation).allowed();
    }

    public static Result explain(DomainGraph graph, Domain domain, UUID player, Management operation) {
        Chain chain = Chain.of(domain, graph);
        if (chain.lockedOwners().contains(player)) { return new Result(false, "lease"); }
        if (chain.ownedLevel(player) != null) { return new Result(true, "owner"); }
        var members = chain.memberRecords(player, graph);
        for (Member member : members) {
            Domain level = graph.domain(member.domain());
            if (level == null) { continue; }
            var personal = rule(graph, member, Authority.personal(level, member), operation);
            if (personal != null) { return new Result(personal, "member:" + member.domain()); }
        }
        for (Member member : members) {
            if (member.manager()) { return new Result(true, "management:" + member.domain()); }
            if (member.role() == null || graph.role(member) == null) { continue; }
            var role = rule(graph, member, member.role().value(), operation);
            if (role != null) { return new Result(role, "role:" + member.role()); }
        }
        return new Result(false, "default");
    }

    private static @Nullable Boolean rule(DomainGraph graph, Member member, String target, Management operation) {
        Domain level = graph.domain(member.domain());
        RoleBook book = level == null ? null : graph.book(level.owner());
        return book == null || graph.isLeased(member.domain()) ? null
                : book.authority().powers().getOrDefault(target, Map.of()).get(operation);
    }

    public static boolean protectedMember(RoleBook book, Domain domain, Member member) {
        return member.manager() || book.authority().powers().containsKey(Authority.personal(domain, member))
                || member.role() != null && book.authority().powers().containsKey(member.role().value());
    }

    public static boolean delegable(RoleBook book, @Nullable RoleId role) {
        if (role == null || role.equals(RoleId.VISITOR)) { return true; }
        return book.authority().powers().getOrDefault(role.value(), Map.of()).isEmpty()
                && book.authority().delegable().contains(role.value());
    }
}
