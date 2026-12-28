/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.index;

import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;

/// 不可变的 `long → Page` 开放寻址哈希表（线性探测）。`long` 键不装箱，查询不分配对象。
///
/// 修改通过 [#toBuilder()] 复制出一份再改，然后整体发布。
final class LongPageMap {

    static final LongPageMap EMPTY = new LongPageMap(new long[4], new Page[4], 0);

    private final long[] keys;
    private final Page[] values;
    private final int size;
    private final int mask;
    private final int shift;

    private LongPageMap(long[] keys, Page[] values, int size) {
        this.keys = keys;
        this.values = values;
        this.size = size;
        this.mask = keys.length - 1;
        this.shift = 64 - Integer.numberOfTrailingZeros(keys.length);
    }

    int size() {
        return size;
    }

    /// 查询；不存在时返回 `null`。热路径：不分配对象。
    @Nullable Page get(long key) {
        long[] keys = this.keys;
        Page[] values = this.values;
        int i = slot(key, shift);
        while (true) {
            Page value = values[i];
            if (value == null) {
                return null;
            }
            if (keys[i] == key) {
                return value;
            }
            i = (i + 1) & mask;
        }
    }

    void forEach(BiConsumer<Long, Page> action) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) {
                action.accept(keys[i], values[i]);
            }
        }
    }

    Builder toBuilder() {
        return new Builder(keys.clone(), values.clone(), size);
    }

    /// Fibonacci 哈希：乘以黄金比例常数后取高位。
    private static int slot(long key, int shift) {
        return (int) ((key * 0x9E3779B97F4A7C15L) >>> shift);
    }

    /// 可变的副本，只在一次索引更新内使用。
    static final class Builder {
        private long[] keys;
        private Page[] values;
        private int size;

        private Builder(long[] keys, Page[] values, int size) {
            this.keys = keys;
            this.values = values;
            this.size = size;
        }

        void put(long key, Page value) {
            if ((size + 1) * 2 > keys.length) {
                resize(keys.length * 2);
            }
            int mask = keys.length - 1;
            int shift = 64 - Integer.numberOfTrailingZeros(keys.length);
            int i = slot(key, shift);
            while (values[i] != null) {
                if (keys[i] == key) {
                    values[i] = value;
                    return;
                }
                i = (i + 1) & mask;
            }
            keys[i] = key;
            values[i] = value;
            size++;
        }

        void remove(long key) {
            int mask = keys.length - 1;
            int shift = 64 - Integer.numberOfTrailingZeros(keys.length);
            int i = slot(key, shift);
            while (values[i] != null && keys[i] != key) {
                i = (i + 1) & mask;
            }
            if (values[i] == null) {
                return;
            }
            values[i] = null;
            size--;
            // 线性探测的回移删除：把后面属于同一探测链的条目往前挪，保证查询不会提前遇到空位。
            int j = i;
            while (true) {
                j = (j + 1) & mask;
                if (values[j] == null) {
                    return;
                }
                int home = slot(keys[j], shift);
                boolean between = i <= j ? (i < home && home <= j) : (i < home || home <= j);
                if (!between) {
                    keys[i] = keys[j];
                    values[i] = values[j];
                    values[j] = null;
                    i = j;
                }
            }
        }

        private void resize(int capacity) {
            long[] oldKeys = keys;
            Page[] oldValues = values;
            keys = new long[capacity];
            values = new Page[capacity];
            size = 0;
            for (int i = 0; i < oldValues.length; i++) {
                if (oldValues[i] != null) {
                    put(oldKeys[i], oldValues[i]);
                }
            }
        }

        LongPageMap build() {
            int capacity = keys.length;
            // 删除较多时收缩，保持装载因子在 1/8 到 1/2 之间。
            while (capacity > 4 && size * 8 < capacity) {
                capacity >>= 1;
            }
            if (capacity != keys.length) {
                resize(capacity);
            }
            return new LongPageMap(keys, values, size);
        }
    }
}
