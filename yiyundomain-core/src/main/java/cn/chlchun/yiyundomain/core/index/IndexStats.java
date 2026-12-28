/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.index;

/// 索引的规模统计，供调试面板和基准报告使用。
///
/// @param pages           索引页（区域）数
/// @param tiles           非空格子（区块）数
/// @param tileEntries     格子中的条目总数
/// @param coverageEntries 覆盖层中的条目总数
/// @param estimatedBytes  按对象布局粗略估算的内存占用（64 位 JVM，压缩指针）
public record IndexStats(int pages, int tiles, long tileEntries, long coverageEntries, long estimatedBytes) {
}
