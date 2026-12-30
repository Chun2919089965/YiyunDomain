/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.Decision.Reason;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/// 逐层解释一次判定，返回结果和原因（[Decision]）。
///
/// 和 [AccessCompiler] 实现同一套判定顺序，但不用位集、逐个 flag 计算，
/// 所以既用来生成拒绝提示和调试信息，也在性质测试中作为编译结果的对照。
public final class PermissionEvaluator {

    private final FlagTable table;

    public PermissionEvaluator(FlagTable table) {
        this.table = table;
    }

    /// 解释权限类 flag 的判定。
    ///
    /// @param at 位置所在的（最深一层）领地；荒野传 `null`
    public Decision privilege(DomainGraph graph, @Nullable Domain at, WorldRules world, UUID player, FlagKey flag) {
        return privilege(graph, at, world, player, flag, null, null);
    }

    public record Step(Decision decision, Authority.@Nullable Binding binding) { }
    public record Report(Decision result, List<Step> steps) { }

    private record Inspection(Chain chain, @Nullable Affiliations affiliations) { }

    public Function<FlagKey, Report> inspection(DomainGraph graph, Domain at, WorldRules world, UUID player,
                                                Authority.@Nullable Binding omitted) {
        Chain chain = Chain.of(at, graph);
        var inspection = new Inspection(chain, Affiliations.compile(graph, chain, table, omitted));
        return flag -> {
            if (table.isCategory(table.requireId(flag))) { throw new IllegalArgumentException("Expected leaf"); }
            List<Step> steps = new java.util.ArrayList<>();
            Decision result = privilege(graph, at, world, player, flag, inspection, steps);
            return new Report(result, List.copyOf(steps));
        };
    }

    private Decision privilege(DomainGraph graph, @Nullable Domain at, WorldRules world, UUID player, FlagKey flag,
                               @Nullable Inspection inspection, @Nullable List<Step> steps) {
        int id = table.id(flag);
        if (id < 0) {
            return Decision.of(true, Reason.UNKNOWN_FLAG);
        }
        boolean grant = table.spec(id).grant();
        if (table.isDisabled(id)) {
            return Decision.of(!grant, Reason.FLAG_DISABLED);
        }
        if (table.isCategory(id)) {
            return category(id, leaf -> privilege(graph, at, world, player, leaf));
        }
        if (at == null) {
            return wilderness(world, id);
        }
        Boolean forced = table.forced(id);
        if (forced != null) {
            return Decision.of(forced, Reason.FORCED);
        }
        Chain chain = inspection == null ? Chain.of(at, graph) : inspection.chain();
        boolean locked = chain.lockedOwners().contains(player);

        Decision winner = null;
        Domain owned = chain.ownedLevel(player);
        if (owned != null && (!grant || table.grantsOwner(id))) {
            winner = new Decision(true, Reason.OWNER, owned.id(), null, null, false);
            if (steps == null) { return winner; }
            steps.add(new Step(winner, null));
        }
        List<Member> records = chain.memberRecords(player, graph);
        for (Member member : records) {
            Decision decision = layer(member.overrides(), id, Reason.MEMBER_OVERRIDE, member.domain(), null, locked);
            if (decision == null) { continue; }
            if (steps == null) { return decision; }
            if (winner == null) { winner = decision; }
            steps.add(new Step(decision, null));
        }
        for (Member member : records) {
            MemberRole role = graph.role(member);
            if (role == null) { continue; }
            Decision decision = layer(role.rules(), id, Reason.ROLE_RULE, member.domain(), role.id(), locked);
            if (decision == null) { continue; }
            if (steps == null) { return decision; }
            if (winner == null) { winner = decision; }
            steps.add(new Step(decision, null));
        }
        var affiliations = inspection == null ? Affiliations.compile(graph, chain, table) : inspection.affiliations();
        if (affiliations != null) {
            var details = new java.util.ArrayList<String>();
            var candidates = steps == null ? null : new java.util.ArrayList<Affiliations.Layer>();
            var match = affiliations.match(player, id, details, candidates);
            if (match != null) {
                var decision = affiliation(match, id, locked, details);
                if (steps == null) { return decision; }
                if (winner == null) { winner = decision; }
                for (var candidate : Objects.requireNonNull(candidates)) {
                    steps.add(new Step(candidate == match ? decision : affiliation(candidate, id, locked, List.of()), candidate.binding()));
                }
            }
        }
        for (Domain level : chain.ruleLevels()) {
            Decision decision = layer(level.guestRules(), id, Reason.GUEST_RULE, level.id(), null, locked);
            if (decision == null) { continue; }
            if (steps == null) { return decision; }
            if (winner == null) { winner = decision; }
            steps.add(new Step(decision, null));
        }
        Decision fallback = worldThenDefault(world, id, locked);
        if (steps != null) {
            steps.add(new Step(fallback, null));
            if (fallback.reason() == Reason.WORLD_DEFAULT) {
                steps.add(new Step(new Decision(table.defaultValue(id), Reason.FLAG_DEFAULT, null, flag, null, locked), null));
            }
        }
        return winner == null ? fallback : winner;
    }

    private Decision affiliation(Affiliations.Layer match, int id, boolean locked, List<String> details) {
        Reason reason = match.player() != null ? Reason.PERSONAL : match.team() == null ? Reason.EXTERNAL : Reason.TEAM;
        return new Decision(!cn.chlchun.yiyundomain.core.flag.Bits.test(match.rules().deny(), id), reason,
                match.domain(), table.key(id), match.binding().role(), locked, details);
    }

    /// 解释环境类 flag 的判定。
    public Decision environment(DomainGraph graph, @Nullable Domain at, WorldRules world, FlagKey flag) {
        int id = table.id(flag);
        if (id < 0) {
            return Decision.of(true, Reason.UNKNOWN_FLAG);
        }
        if (table.isDisabled(id)) {
            return Decision.of(!table.spec(id).grant(), Reason.FLAG_DISABLED);
        }
        if (table.isCategory(id)) {
            return category(id, leaf -> environment(graph, at, world, leaf));
        }
        if (at == null) {
            return wilderness(world, id);
        }
        Boolean forced = table.forced(id);
        if (forced != null) {
            return Decision.of(forced, Reason.FORCED);
        }
        for (Domain level : Chain.of(at, graph).ruleLevels()) {
            Decision decision = layer(level.envRules(), id, Reason.ENVIRONMENT_RULE, level.id(), null, false);
            if (decision != null) {
                return decision;
            }
        }
        return worldThenDefault(world, id, false);
    }

    /// 分类：返回第一个被拒绝的子项的判定；全部允许时返回第一个子项的判定。
    private Decision category(int id, Function<FlagKey, Decision> decide) {
        Decision first = null;
        for (FlagKey leaf : table.leaves(table.key(id))) {
            Decision decision = decide.apply(leaf);
            if (!decision.allowed()) {
                return decision;
            }
            if (first == null || first.reason() == Reason.FLAG_DISABLED) {
                first = decision;
            }
        }
        return Objects.requireNonNull(first);
    }

    private Decision wilderness(WorldRules world, int id) {
        int deciding = table.decidingAncestor(world.wilderness(), id);
        if (deciding >= 0) {
            boolean allowed = world.wilderness().get(table.key(deciding)) == TriState.ALLOW;
            return new Decision(allowed, Reason.WORLD_DEFAULT, null, table.key(deciding), null, false);
        }
        return Decision.of(!table.spec(id).grant(), Reason.WILDERNESS);
    }

    private Decision worldThenDefault(WorldRules world, int id, boolean locked) {
        Decision decision = layer(world.domains(), id, Reason.WORLD_DEFAULT, null, null, locked);
        if (decision != null) {
            return decision;
        }
        return new Decision(table.defaultValue(id), Reason.FLAG_DEFAULT, null, table.key(id), null, locked);
    }

    private @Nullable Decision layer(RuleSet rules, int id, Reason reason, @Nullable DomainId domain,
                                     @Nullable RoleId role, boolean locked) {
        int deciding = table.decidingAncestor(rules, id);
        if (deciding < 0) {
            return null;
        }
        FlagKey key = table.key(deciding);
        return new Decision(rules.get(key) == TriState.ALLOW, reason, domain, key, role, locked);
    }
}
