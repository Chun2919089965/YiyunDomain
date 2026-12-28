/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.snapshot;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一批要同时生效的修改。快照按批应用、一次发布，读者要么看到全旧，要么看到全新。
///
/// 删除一块领地时，它的子领地必须在同一批里删除或改挂到别处，否则应用时报错。
public final class ChangeSet {

    private final Map<DomainId, DomainRecord> upserts;
    private final Set<DomainId> removals;
    private final Map<UUID, WorldRules> worldRules;
    private final Map<UUID, RoleBook> roles;

    private ChangeSet(Map<DomainId, DomainRecord> upserts, Set<DomainId> removals, Map<UUID, WorldRules> worldRules,
                      Map<UUID, RoleBook> roles) {
        this.upserts = upserts;
        this.removals = removals;
        this.worldRules = worldRules;
        this.roles = roles;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static ChangeSet upsert(DomainRecord record) {
        return builder().upsert(record).build();
    }

    public static ChangeSet upsertAll(Collection<DomainRecord> records) {
        Builder builder = builder();
        records.forEach(builder::upsert);
        return builder.build();
    }

    public Collection<DomainRecord> upserts() {
        return upserts.values();
    }

    public @Nullable DomainRecord upserted(DomainId id) {
        return upserts.get(id);
    }

    public Set<DomainId> removals() {
        return removals;
    }

    public boolean touches(DomainId id) {
        return upserts.containsKey(id) || removals.contains(id);
    }

    public Map<UUID, WorldRules> worldRules() {
        return worldRules;
    }

    /// 改动过的身份，按玩家。
    public Map<UUID, RoleBook> roles() {
        return roles;
    }

    public boolean isEmpty() {
        return upserts.isEmpty() && removals.isEmpty() && worldRules.isEmpty() && roles.isEmpty();
    }

    /// [ChangeSet] 的构建器。同一块领地多次 upsert 时以最后一次为准；同时 upsert 和 remove 时以 remove 为准。
    public static final class Builder {
        private final Map<DomainId, DomainRecord> upserts = new LinkedHashMap<>();
        private final Set<DomainId> removals = new LinkedHashSet<>();
        private final Map<UUID, WorldRules> worldRules = new LinkedHashMap<>();
        private final Map<UUID, RoleBook> roles = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder upsert(DomainRecord record) {
            upserts.put(record.domain().id(), record);
            return this;
        }

        /// 加上另一组修改。同一块领地以后加入的为准。
        public Builder all(ChangeSet other) {
            other.upserts().forEach(this::upsert);
            other.removals().forEach(this::remove);
            other.worldRules().forEach(this::worldRules);
            roles(other.roles().values());
            return this;
        }

        public Builder remove(DomainId id) {
            removals.add(id);
            return this;
        }

        public Builder worldRules(UUID world, WorldRules rules) {
            worldRules.put(world, rules);
            return this;
        }

        public Builder roles(Collection<RoleBook> books) {
            books.forEach(this::roles);
            return this;
        }

        public Builder roles(RoleBook book) {
            roles.put(book.owner(), book);
            return this;
        }

        public ChangeSet build() {
            Map<DomainId, DomainRecord> finalUpserts = new LinkedHashMap<>(upserts);
            finalUpserts.keySet().removeAll(removals);
            return new ChangeSet(Collections.unmodifiableMap(finalUpserts),
                    Set.copyOf(removals), Map.copyOf(worldRules), Map.copyOf(roles));
        }
    }
}
