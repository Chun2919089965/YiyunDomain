/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.mail;

import cn.chlchun.yiyundomain.core.model.Quota;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/// 收件箱、申请和模板的内存副本：启动时加载，之后只由写线程在提交成功后更新，任何线程都可以读取。
///
/// 已读条目会按保留期清理，所以数据量很小，界面可以直接读取，不需要等数据库。
public final class Mailbox {

    private final Map<UUID, List<InboxEntry>> inbox = new ConcurrentHashMap<>();
    private final Map<UUID, DomainRequest> requests = new ConcurrentHashMap<>();
    private final Map<UUID, List<Template>> templates = new ConcurrentHashMap<>();
    private final Map<UUID, Quota> quotas = new ConcurrentHashMap<>();

    /// 只在写线程（或启动时）调用。
    public void apply(SideEffects effects) {
        effects.requests().forEach(request -> requests.put(request.id(), request));
        effects.removedRequests().forEach(requests::remove);
        effects.removedInbox().forEach(entry -> inbox.computeIfPresent(entry.player(),
                (_, list) -> without(list, other -> other.id().equals(entry.id()))));
        effects.inbox().forEach(entry -> inbox.merge(entry.player(), List.of(entry), (list, _) -> {
            List<InboxEntry> copy = new ArrayList<>(without(list, other -> other.id().equals(entry.id())));
            copy.add(entry);
            copy.sort(Comparator.comparing(InboxEntry::createdAt).thenComparing(InboxEntry::id).reversed());
            return List.copyOf(copy);
        }));
        effects.removedTemplates().forEach(template -> templates.computeIfPresent(template.owner(),
                (_, list) -> without(list, other -> other.id().equals(template.id()))));
        effects.templates().forEach(template -> templates.merge(template.owner(), List.of(template), (list, _) -> {
            List<Template> copy = new ArrayList<>(without(list, other -> other.id().equals(template.id())));
            copy.add(template);
            copy.sort(Comparator.comparing(Template::name));
            return List.copyOf(copy);
        }));
        effects.quotas().forEach(quota -> {
            if (quota.isEmpty()) {
                quotas.remove(quota.player());
            } else {
                quotas.put(quota.player(), quota);
            }
        });
    }

    /// 用数据库里的内容整体替换：删除的条目也要消失。只在写线程上调用。
    ///
    /// 逐个玩家替换，读取方不会看到清空后的中间状态。
    public void replace(SideEffects all) {
        Mailbox loaded = loaded(all);
        sync(inbox, loaded.inbox);
        sync(requests, loaded.requests);
        sync(templates, loaded.templates);
        sync(quotas, loaded.quotas);
    }

    private static Mailbox loaded(SideEffects snapshot) {
        Mailbox loaded = new Mailbox();
        snapshot.inbox().forEach(entry -> loaded.inbox.computeIfAbsent(entry.player(), _ -> new ArrayList<>()).add(entry));
        loaded.inbox.replaceAll((_, entries) -> entries.stream().sorted(Comparator.comparing(InboxEntry::createdAt)
                .thenComparing(InboxEntry::id).reversed()).toList());
        snapshot.templates().forEach(entry -> loaded.templates.computeIfAbsent(entry.owner(), _ -> new ArrayList<>()).add(entry));
        loaded.templates.replaceAll((_, entries) -> entries.stream().sorted(Comparator.comparing(Template::name)).toList());
        snapshot.requests().forEach(request -> loaded.requests.put(request.id(), request));
        snapshot.quotas().forEach(quota -> loaded.quotas.put(quota.player(), quota));
        return loaded;
    }

    public void replace(SideEffects.Scope scope, SideEffects snapshot) {
        Mailbox loaded = loaded(snapshot);
        scope.players().forEach(player -> inbox.compute(player, (_, _) -> loaded.inbox.get(player)));
        scope.requests().forEach(id -> requests.compute(id, (_, _) -> loaded.requests.get(id)));
        scope.owners().forEach(owner -> templates.compute(owner, (_, _) -> loaded.templates.get(owner)));
        scope.quotas().forEach(player -> quotas.compute(player, (_, _) -> loaded.quotas.get(player)));
    }

    private static <K, V> void sync(Map<K, V> target, Map<K, V> source) {
        target.keySet().retainAll(source.keySet());
        target.putAll(source);
    }

    /// 全部内容，用于导出。
    public SideEffects export() {
        SideEffects.Builder all = SideEffects.builder();
        inbox.values().forEach(list -> list.forEach(all::send));
        requests.values().forEach(all::request);
        templates.values().forEach(list -> list.forEach(all::template));
        quotas.values().forEach(all::quota);
        return all.build();
    }

    /// 管理员单独给这名玩家的额度。
    public Quota quota(UUID player) {
        return quotas.getOrDefault(player, Quota.none(player));
    }

    public Collection<Quota> quotas() {
        return Collections.unmodifiableCollection(quotas.values());
    }

    private static <T> List<T> without(List<T> list, Predicate<T> removed) {
        return list.stream().filter(removed.negate()).toList();
    }

    /// 玩家的收件箱，最新的在前。
    public List<InboxEntry> inbox(UUID player) {
        return inbox.getOrDefault(player, List.of());
    }

    public @Nullable DomainRequest request(UUID id) {
        return requests.get(id);
    }

    public Collection<DomainRequest> requests() {
        return Collections.unmodifiableCollection(requests.values());
    }

    /// 需要这名玩家注意的条目：没有读过的通知，和还没处理的申请。
    public List<InboxEntry> attention(UUID player) {
        return inbox(player).stream().filter(this::needsAttention).toList();
    }

    public boolean needsAttention(InboxEntry entry) {
        DomainRequest request = entry.request() == null ? null : requests.get(entry.request());
        return entry.request() == null ? !entry.read() : request != null && request.isPending();
    }

    public Collection<List<InboxEntry>> all() {
        return Collections.unmodifiableCollection(inbox.values());
    }

    public List<Template> templates(UUID owner) {
        return templates.getOrDefault(owner, List.of());
    }

    /// 所有玩家的模板。
    public List<Template> templates() {
        return templates.values().stream().flatMap(List::stream).toList();
    }

    public @Nullable Template template(TemplateId id) {
        return templates.values().stream().flatMap(List::stream).filter(template -> template.id().equals(id))
                .findFirst().orElse(null);
    }
}
