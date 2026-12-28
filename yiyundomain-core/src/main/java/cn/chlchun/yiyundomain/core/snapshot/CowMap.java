/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.snapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/// 分片的写时复制映射：发布后不可变；修改通过 [#edit()] 进行，只复制被改动的分片。
///
/// 快照每次修改只改动少数几块领地。如果整张表复制一遍，1 万块领地时每次要碰几万个散落在堆里的对象，
/// 内存访问成本会到毫秒级（基准实测约 9 ms）。分成 256 片后，一次修改只复制几十个条目。
final class CowMap<K, V> {

    private static final int SHARDS = 256;

    private final Map<K, V>[] shards;
    private final int size;

    private CowMap(Map<K, V>[] shards, int size) {
        this.shards = shards;
        this.size = size;
    }

    @SuppressWarnings("unchecked")
    static <K, V> CowMap<K, V> empty() {
        Map<K, V>[] shards = (Map<K, V>[]) new Map<?, ?>[SHARDS];
        for (int i = 0; i < SHARDS; i++) {
            shards[i] = Map.of();
        }
        return new CowMap<>(shards, 0);
    }

    private static int shard(Object key) {
        int h = key.hashCode();
        return (h ^ (h >>> 16)) & (SHARDS - 1);
    }

    @Nullable V get(Object key) {
        return shards[shard(key)].get(key);
    }

    int size() {
        return size;
    }

    void forEachValue(Consumer<? super V> action) {
        for (Map<K, V> shard : shards) {
            shard.values().forEach(action);
        }
    }

    List<V> values() {
        List<V> result = new ArrayList<>(size);
        forEachValue(result::add);
        return result;
    }

    Editor<K, V> edit() {
        return new Editor<>(this);
    }

    /// 一次修改的可变工作区。第一次写某个分片时复制它，之后在副本上修改。
    static final class Editor<K, V> {
        private final CowMap<K, V> source;
        private Map<K, V>[] shards;
        private boolean @Nullable [] copied;
        private int size;

        private Editor(CowMap<K, V> source) {
            this.source = source;
            this.shards = source.shards;
            this.size = source.size;
        }

        @Nullable V get(Object key) {
            return shards[shard(key)].get(key);
        }

        @Nullable V put(K key, V value) {
            Objects.requireNonNull(value, "value");
            V previous = writable(key).put(key, value);
            if (previous == null) {
                size++;
            }
            return previous;
        }

        @Nullable V remove(Object key) {
            int index = shard(key);
            if (!shards[index].containsKey(key)) {
                return null;
            }
            V previous = writable(key).remove(key);
            size--;
            return previous;
        }

        /// 只有当前值等于 `expected` 时才删除。
        void remove(Object key, Object expected) {
            if (Objects.equals(get(key), expected)) {
                remove(key);
            }
        }

        @Nullable V putIfAbsent(K key, V value) {
            V existing = get(key);
            if (existing != null) {
                return existing;
            }
            put(key, value);
            return null;
        }

        void forEachValue(Consumer<? super V> action) {
            for (Map<K, V> shard : shards) {
                shard.values().forEach(action);
            }
        }

        private Map<K, V> writable(Object key) {
            int index = shard(key);
            if (copied == null) {
                shards = shards.clone();
                copied = new boolean[SHARDS];
            }
            if (!copied[index]) {
                shards[index] = new HashMap<>(shards[index]);
                copied[index] = true;
            }
            return shards[index];
        }

        CowMap<K, V> build() {
            return copied == null ? source : new CowMap<>(shards, size);
        }
    }
}
