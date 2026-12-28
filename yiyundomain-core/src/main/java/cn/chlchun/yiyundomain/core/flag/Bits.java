/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.flag;

/// `long[]` 位集的小工具。flag 的运行时编号就是位下标。
public final class Bits {

    private Bits() {
    }

    /// 容纳 `size` 位需要的 `long` 个数。
    public static int words(int size) {
        return (size + 63) >>> 6;
    }

    /// 测试一位。热路径上调用：不分配对象。
    public static boolean test(long[] bits, int index) {
        return (bits[index >>> 6] & (1L << index)) != 0;
    }

    public static void set(long[] bits, int index) {
        bits[index >>> 6] |= 1L << index;
    }

    public static void clear(long[] bits, int index) {
        bits[index >>> 6] &= ~(1L << index);
    }

    /// 低 `size` 位全为 1 的位集。
    public static long[] ones(int size) {
        long[] bits = new long[words(size)];
        for (int i = 0; i < size; i++) {
            set(bits, i);
        }
        return bits;
    }
}
