/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Failure.LimitExceeded.Limit;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.DomainNames;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/// 玩家自己的身份：新建、改名、改权限、删除。
///
/// 身份跟着玩家走，修改后他名下的全部领地立刻生效，所以只有本人能改。在哪台服务器上都可以修改。
public final class RoleService {

    private static final DomainId NONE = new DomainId(new UUID(0, 0));

    private final DomainService service;
    private final DomainWriter writer;

    public RoleService(DomainService service) {
        this.service = service;
        this.writer = service.writer();
    }

    /// 修改一本身份册。
    @FunctionalInterface
    private interface Change {
        /// @param failures 不能修改时把原因加进来
        RoleBook apply(RoleBook book, List<Failure> failures);
    }

    /// 新建身份。
    ///
    /// @param rules 一开始的权限，通常复制自另一个身份
    /// @param max   最多有多少个身份
    /// @return 新建的身份
    public CompletableFuture<Result<MemberRole, List<Failure>>> create(Actor actor, String name, String icon, RuleSet rules, int max) {
        RoleId id = RoleId.random();
        return edit(actor, (book, failures) -> {
            checkName(book, id, name, failures);
            if (book.roles().size() >= max) {
                failures.add(new Failure.LimitExceeded(Limit.ROLES, book.roles().size(), max));
            }
            return book.with(new MemberRole(id, name, icon, DomainService.replace(writer.snapshot().flags(), RuleSet.EMPTY, rules)));
        }).thenApply(result -> result.map(book -> Objects.requireNonNull(book.find(id))));
    }

    public CompletableFuture<Result<RoleBook, List<Failure>>> rename(Actor actor, RoleId id, String name) {
        return edit(actor, (book, failures) -> {
            MemberRole role = require(book, id, failures);
            if (role == null || role.name().equals(name)) {
                return book;
            }
            checkName(book, id, name, failures);
            return book.with(role.withName(name));
        });
    }

    public CompletableFuture<Result<RoleBook, List<Failure>>> setIcon(Actor actor, RoleId id, String icon) {
        return edit(actor, (book, failures) -> {
            MemberRole role = require(book, id, failures);
            return role == null ? book : book.with(role.withIcon(icon));
        });
    }

    /// 把几项权限一起设为同一个值，见 [DomainService#setRules]。
    public CompletableFuture<Result<RoleBook, List<Failure>>> setRules(Actor actor, RoleId id, List<FlagKey> targets, TriState value) {
        return edit(actor, (book, failures) -> {
            MemberRole role = require(book, id, failures);
            Set<FlagKey> changed = DomainService.open(writer.snapshot().flags(), actor, targets);
            failures.addAll(DomainService.flagFailures(writer.snapshot().flags(), actor, changed, FlagKind.PRIVILEGE, NONE));
            if (role == null || !failures.isEmpty()) {
                return book;
            }
            RuleSet rules = role.rules();
            for (FlagKey flag : changed) {
                rules = rules.with(flag, value);
            }
            return book.with(role.withRules(rules));
        });
    }

    /// 清除一个身份的全部权限。
    public CompletableFuture<Result<RoleBook, List<Failure>>> clearRules(Actor actor, RoleId id) {
        return edit(actor, (book, failures) -> {
            MemberRole role = require(book, id, failures);
            return role == null ? book : book.with(role.withRules(
                    DomainService.replace(writer.snapshot().flags(), role.rules(), RuleSet.EMPTY)));
        });
    }

    /// 删除一个身份。有这个身份的成员留在领地里，按访客处理。
    public CompletableFuture<Result<RoleBook, List<Failure>>> delete(Actor actor, RoleId id) {
        return edit(actor, (book, failures) -> {
            MemberRole role = require(book, id, failures);
            if (role == null) {
                return book;
            }
            // 服务器设置的新成员身份也可能是它，写明没有身份，结果才不会随配置变化。
            RoleBook rest = book.without(id);
            return role.equals(service.newcomer(writer.snapshot(), book.owner())) ? rest.withNewcomer(RoleId.VISITOR) : rest;
        });
    }

    /// 选择新成员的身份；[RoleId#VISITOR] 表示没有身份。
    public CompletableFuture<Result<RoleBook, List<Failure>>> setNewcomer(Actor actor, RoleId id) {
        return edit(actor, (book, failures) -> id.equals(RoleId.VISITOR) || require(book, id, failures) != null
                ? book.withNewcomer(id) : book);
    }

    /// 把自带的身份恢复成原来的名称、图标和权限，删除过的加回来。自己新建的不变。
    public CompletableFuture<Result<RoleBook, List<Failure>>> restore(Actor actor) {
        return edit(actor, (book, _) -> {
            List<MemberRole> stock = writer.snapshot().stockRoles();
            List<MemberRole> roles = new ArrayList<>(stock);
            book.roles().stream().filter(role -> stock.stream().noneMatch(own -> own.id().equals(role.id()))).forEach(roles::add);
            return book.withRoles(roles);
        });
    }

    /// 有这个身份的成员数，按"领地 × 成员"计算。
    public static int uses(DomainSnapshot snapshot, UUID owner, RoleId id) {
        return (int) snapshot.ownedBy(owner).stream()
                .flatMap(domain -> snapshot.members(domain.id()).stream()).filter(member -> id.equals(member.role())).count();
    }

    private void checkName(RoleBook book, RoleId id, String name, List<Failure> failures) {
        service.rules().names().validate(name).ifPresent(reason -> failures.add(new Failure.NameInvalid(name, reason)));
        if (failures.isEmpty() && MemberRole.isStockName(name)) {
            failures.add(new Failure.NameInvalid(name, "yiyundomain.name.invalid_characters"));
        }
        String key = DomainNames.normalize(name);
        if (key.equals("visitor") || key.equals("manager")) {
            // 命令用这两个词表示访客和管理者。
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.role_exists"));
        }
        MemberRole existing = book.byName(name);
        if (existing != null && !existing.id().equals(id)) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.role_exists"));
        }
    }

    private static @Nullable MemberRole require(RoleBook book, RoleId id, List<Failure> failures) {
        MemberRole role = book.find(id);
        if (role == null) {
            failures.add(new Failure.InvalidRequest("yiyundomain.failure.no_role"));
        }
        return role;
    }

    private CompletableFuture<Result<RoleBook, List<Failure>>> edit(Actor actor, Change change) {
        UUID owner = actor.player();
        if (owner == null) {
            return CompletableFuture.completedFuture(Result.err(List.of(new Failure.NoPermission(NONE, true))));
        }
        return writer.submit((snapshot, now) -> {
            RoleBook book = snapshot.roles(owner);
            List<Failure> failures = new ArrayList<>();
            RoleBook changed = change.apply(book, failures);
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            ChangeSet changes = changed.sameContent(book) ? ChangeSet.builder().build() : ChangeSet.builder().roles(changed).build();
            return Result.ok(new DomainWriter.Plan<>(changes, new HistoryEntry(NONE, actor, "roles", now), after -> after.roles(owner)));
        });
    }
}
