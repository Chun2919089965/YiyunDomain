/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.DomainFlight;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.Decision;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.AdminScope;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 正在设置谁的权限：领地里的一个对象，或者玩家自己的一种身份。几个权限页共用。
sealed interface RuleTarget {

    record Effective(TriState value, Component source) {}

    /// 领地里的访客、环境或一名成员。
    record InDomain(DomainId domain, RuleSubject subject) implements RuleTarget {

        @Override
        public @Nullable RuleSet rules(View view) {
            DomainRecord record = view.snapshot().record(domain);
            return record == null ? null : DomainService.rulesOf(record, subject);
        }

        @Override
        public FlagKind kind() {
            return subject instanceof RuleSubject.Environment ? FlagKind.ENVIRONMENT : FlagKind.PRIVILEGE;
        }

        @Override
        public Component name(View view) {
            return Cards.subject(view, subject);
        }

        @Override
        public Icon icon(View view) {
            return Cards.subjectIcon(subject);
        }

        @Override
        public Component about() {
            return text("ui.rules." + switch (subject) {
                case RuleSubject.Environment _ -> "environment";
                case RuleSubject.Guest _ -> "guest";
                case RuleSubject.OfMember _ -> "member";
            });
        }

        @Override
        public TriState result(View view, FlagKey flag) {
            return TriState.of(explain(view, flag).allowed());
        }

        private Decision explain(View view, FlagKey flag) {
            Domain at = Objects.requireNonNull(view.snapshot().domain(domain));
            return switch (subject) {
                case RuleSubject.Environment _ -> view.snapshot().explainEnvironment(at, flag);
                case RuleSubject.Guest _ -> view.snapshot().explainPrivilege(at, Cards.GUEST, flag);
                case RuleSubject.OfMember(UUID player) -> view.snapshot().explainPrivilege(at, player, flag);
            };
        }

        @Override
        public Effective effective(View view, FlagKey flag) {
            Decision decision = explain(view, flag);
            Component source = Texts.reason(view.snapshot(), Objects.requireNonNull(view.snapshot().domain(domain)), decision);
            return new Effective(TriState.of(decision.allowed()), text("ui.rule.from", arg("source", source)));
        }

        @Override
        public @Nullable Component denied(View view) {
            DomainRecord record = Objects.requireNonNull(view.snapshot().record(domain));
            return DomainPage.denied(view, record, switch (subject) {
                case RuleSubject.Guest _ -> cn.chlchun.yiyundomain.api.Management.RULE_GUEST;
                case RuleSubject.Environment _ -> cn.chlchun.yiyundomain.api.Management.RULE_ENVIRONMENT;
                case RuleSubject.OfMember _ -> cn.chlchun.yiyundomain.api.Management.RULE_MEMBER;
            });
        }

        private @Nullable Actor editor(View view, List<FlagKey> flags) {
            var table = view.snapshot().flags();
            if (flags.stream().mapToInt(table::id).noneMatch(index -> index >= 0 && table.spec(index).visibility() == FlagVisibility.ADMIN)) {
                return view.actor();
            }
            Domain current = view.snapshot().domain(domain);
            if (current == null || !view.administers(current)) { return null; }
            return view.isRemote(current) ? view.actor()
                    : view.actor().withScope(new AdminScope(false, Set.of(view.services().domains().server())));
        }

        private static CompletableFuture<Result<Domain, List<Failure>>> adminOnly() {
            return CompletableFuture.completedFuture(Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.flag_admin_only"))));
        }

        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> set(View view, List<FlagKey> flags, TriState value) {
            Actor actor = flags.size() == 1 ? editor(view, flags) : view.actor();
            return actor == null ? adminOnly() : view.services().domains().setRules(actor, domain, subject, flags, value);
        }

        CompletableFuture<Result<Domain, List<Failure>>> setFlight(View view, DomainFlight.@Nullable Policy policy) {
            Actor actor = editor(view, List.of(BuiltinFlags.FLY, BuiltinFlags.GRANT_FLIGHT));
            return actor == null ? adminOnly() : view.services().domains().setFlight(actor, domain, subject, policy);
        }

        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> clear(View view) {
            return view.services().domains().applyRules(view.actor(), domain, subject, RuleSet.EMPTY);
        }
    }

    /// 玩家自己的一种身份。没有设置的权限按各块领地的访客权限，所以没有确定的结果。
    record OfRole(RoleId role) implements RuleTarget {

        @Nullable MemberRole find(View view) {
            return view.snapshot().roles(view.player()).find(role);
        }

        @Override
        public @Nullable RuleSet rules(View view) {
            MemberRole found = find(view);
            return found == null ? null : found.rules();
        }

        @Override
        public FlagKind kind() {
            return FlagKind.PRIVILEGE;
        }

        @Override
        public Component name(View view) {
            return Roles.name(find(view));
        }

        @Override
        public Icon icon(View view) {
            return Roles.icon(find(view));
        }

        @Override
        public Component about() {
            return text("ui.role.everywhere");
        }

        @Override
        public TriState result(View view, FlagKey flag) {
            var table = view.snapshot().flags();
            int index = table.requireId(flag);
            if (table.isDisabled(index)) { return TriState.of(!table.spec(index).grant()); }
            Boolean forced = table.forced(index);
            if (forced != null) {
                return TriState.of(forced);
            }
            RuleSet rules = rules(view);
            return rules == null ? TriState.INHERIT : rules.get(flag);
        }

        @Override
        public Effective effective(View view, FlagKey flag) {
            TriState value = result(view, flag);
            return new Effective(value, text(value.isSet() ? "ui.rule.own" : "ui.rule.guest"));
        }

        @Override
        public @Nullable Component denied(View view) {
            return null;
        }

        @Override
        public CompletableFuture<Result<RoleBook, List<Failure>>> set(View view, List<FlagKey> flags, TriState value) {
            return view.services().roles().setRules(view.actor(), role, flags, value);
        }

        @Override
        public CompletableFuture<Result<RoleBook, List<Failure>>> clear(View view) {
            return view.services().roles().clearRules(view.actor(), role);
        }
    }

    /// 单独设置的权限；对象已经不存在时为空。
    @Nullable RuleSet rules(View view);

    FlagKind kind();

    default boolean visible(View view, FlagKey key) {
        var table = view.snapshot().flags();
        int index = table.requireId(key);
        var spec = table.spec(index);
        if (table.isDisabled(index) || !(this instanceof InDomain) && spec.grant()) { return false; }
        if (spec.visibility() != FlagVisibility.ADMIN) { return true; }
        if (!(this instanceof InDomain in)) { return false; }
        Domain current = view.snapshot().domain(in.domain());
        return current != null && view.administers(current);
    }

    Component name(View view);

    Icon icon(View view);

    /// 这组设置对谁生效。
    Component about();

    /// 一项权限实际的结果；取决于在哪块领地时返回 [TriState#INHERIT]。
    TriState result(View view, FlagKey flag);

    Effective effective(View view, FlagKey flag);

    /// 现在不能修改的原因。
    @Nullable Component denied(View view);

    CompletableFuture<? extends Result<?, List<Failure>>> set(View view, List<FlagKey> flags, TriState value);

    /// 清除全部设置。
    CompletableFuture<? extends Result<?, List<Failure>>> clear(View view);

    /// 执行 [#set] 或 [#clear]。
    static void run(View view, Supplier<CompletableFuture<? extends Result<?, List<Failure>>>> change, Runnable success) {
        view.run(() -> change.get().thenApply(result -> result.map(_ -> true)), _ -> success.run());
    }
}
