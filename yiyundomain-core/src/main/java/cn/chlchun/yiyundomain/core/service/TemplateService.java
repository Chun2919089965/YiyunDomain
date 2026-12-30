/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.DomainNames;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/// 玩家自己的权限模板。
public final class TemplateService {

    /// 每名玩家最多保存多少个模板。
    public static final int MAX_TEMPLATES = 27;

    private volatile java.util.function.ToIntFunction<UUID> quotas = _ -> MAX_TEMPLATES;
    public void quotas(java.util.function.ToIntFunction<UUID> provider) { quotas = provider; }
    private final DomainService service;
    private final DomainWriter writer;

    public TemplateService(DomainService service) {
        this.service = service;
        this.writer = service.writer();
    }

    public List<Template> of(UUID owner) {
        return writer.mailbox().templates(owner);
    }

    /// 保存模板。同名的模板会被覆盖，所以可以用来更新。
    public CompletableFuture<Result<Template, List<Failure>>> save(UUID owner, String name, RuleSet rules) {
        return writer.submit((_, now) -> {
            List<Failure> failures = new ArrayList<>();
            service.rules().names().validate(name).ifPresent(reason ->
                    failures.add(new Failure.NameInvalid(name, reason)));
            Template existing = find(owner, name);
            if (existing == null && of(owner).size() >= Math.min(MAX_TEMPLATES, quotas.applyAsInt(owner))) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.template_limit"));
            }
            if (rules.isEmpty()) {
                failures.add(new Failure.InvalidRequest("yiyundomain.failure.template_empty"));
            }
            if (!failures.isEmpty()) {
                return Result.err(failures);
            }
            Template template = new Template(existing == null ? TemplateId.random() : existing.id(), owner, name, rules);
            return Result.ok(new DomainWriter.Plan<>(ChangeSet.builder().build(), HistoryEntry.none(now),
                    _ -> template).with(SideEffects.builder().template(template).build()));
        });
    }

    public CompletableFuture<Result<Boolean, List<Failure>>> delete(UUID owner, TemplateId id) {
        return writer.submit((_, now) -> {
            Template template = writer.mailbox().template(id);
            if (template == null || !template.owner().equals(owner)) {
                return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.no_template")));
            }
            return Result.ok(new DomainWriter.Plan<>(ChangeSet.builder().build(), HistoryEntry.none(now), _ -> true)
                    .with(SideEffects.builder().removeTemplate(template).build()));
        });
    }

    public @Nullable Template find(UUID owner, String name) {
        String key = DomainNames.normalize(name);
        return of(owner).stream().filter(template -> DomainNames.normalize(template.name()).equals(key))
                .findFirst().orElse(null);
    }
}
