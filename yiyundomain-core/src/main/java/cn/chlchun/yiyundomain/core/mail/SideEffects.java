/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.mail;

import cn.chlchun.yiyundomain.core.model.Quota;
import cn.chlchun.yiyundomain.core.model.Template;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/// 和一次修改在**同一个事务**里保存的其他数据：收件箱、申请、模板。
///
/// @param inbox            新增或更新的收件箱条目
/// @param removedInbox     删除的收件箱条目
/// @param requests         新增或更新的申请
/// @param removedRequests  删除的申请
/// @param templates        新增或更新的模板
/// @param removedTemplates 删除的模板
/// @param quotas           管理员单独给玩家的额度；为空的额度表示取消
public record SideEffects(
        List<InboxEntry> inbox,
        List<InboxEntry> removedInbox,
        List<DomainRequest> requests,
        Set<UUID> removedRequests,
        List<Template> templates,
        List<Template> removedTemplates,
        List<Quota> quotas) {

    public static final SideEffects NONE = builder().build();

    public SideEffects {
        inbox = List.copyOf(inbox);
        removedInbox = List.copyOf(removedInbox);
        requests = List.copyOf(requests);
        removedRequests = Set.copyOf(removedRequests);
        templates = List.copyOf(templates);
        removedTemplates = List.copyOf(removedTemplates);
        quotas = List.copyOf(quotas);
    }

    public boolean isEmpty() {
        return inbox.isEmpty() && removedInbox.isEmpty() && requests.isEmpty() && removedRequests.isEmpty()
                && templates.isEmpty() && removedTemplates.isEmpty() && quotas.isEmpty();
    }

    public static Builder builder() {
        return new Builder();
    }

    public record Scope(Set<UUID> players, Set<UUID> requests, Set<UUID> owners, Set<UUID> quotas) {
        public Scope {
            players = Set.copyOf(players);
            requests = Set.copyOf(requests);
            owners = Set.copyOf(owners);
            quotas = Set.copyOf(quotas);
        }
    }

    public Scope scope() {
        Set<UUID> players = new HashSet<>();
        Set<UUID> ids = new HashSet<>(removedRequests);
        Set<UUID> owners = new HashSet<>();
        Set<UUID> balances = new HashSet<>();
        inbox.forEach(entry -> players.add(entry.player()));
        removedInbox.forEach(entry -> players.add(entry.player()));
        requests.forEach(request -> ids.add(request.id()));
        templates.forEach(template -> owners.add(template.owner()));
        removedTemplates.forEach(template -> owners.add(template.owner()));
        quotas.forEach(quota -> balances.add(quota.player()));
        return new Scope(players, ids, owners, balances);
    }

    /// [SideEffects] 的构建器。
    public static final class Builder {
        private final List<InboxEntry> inbox = new ArrayList<>();
        private final List<InboxEntry> removedInbox = new ArrayList<>();
        private final List<DomainRequest> requests = new ArrayList<>();
        private final Set<UUID> removedRequests = new HashSet<>();
        private final List<Template> templates = new ArrayList<>();
        private final List<Template> removedTemplates = new ArrayList<>();
        private final List<Quota> quotas = new ArrayList<>();

        private Builder() {
        }

        public Builder send(InboxEntry entry) {
            inbox.add(entry);
            return this;
        }

        public Builder remove(InboxEntry entry) {
            removedInbox.add(entry);
            return this;
        }

        public Builder request(DomainRequest request) {
            requests.add(request);
            return this;
        }

        public Builder removeRequest(UUID request) {
            removedRequests.add(request);
            return this;
        }

        public Builder template(Template template) {
            templates.add(template);
            return this;
        }

        public Builder removeTemplate(Template template) {
            removedTemplates.add(template);
            return this;
        }

        public Builder quota(Quota quota) {
            quotas.add(quota);
            return this;
        }

        /// 加上另一组变化。
        public Builder all(SideEffects other) {
            inbox.addAll(other.inbox());
            removedInbox.addAll(other.removedInbox());
            requests.addAll(other.requests());
            removedRequests.addAll(other.removedRequests());
            templates.addAll(other.templates());
            removedTemplates.addAll(other.removedTemplates());
            quotas.addAll(other.quotas());
            return this;
        }

        public SideEffects build() {
            return new SideEffects(inbox, removedInbox, requests, removedRequests, templates, removedTemplates, quotas);
        }
    }
}
