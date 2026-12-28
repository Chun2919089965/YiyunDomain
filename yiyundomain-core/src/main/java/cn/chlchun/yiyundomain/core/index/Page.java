/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.index;

import org.jspecify.annotations.Nullable;

/// 一个区域（32×32 区块 = 512×512 方块）的索引页。不可变。
///
/// - `tiles`：每个区块一格（共 1024 格），列出与这个区块相交、但**没有完全覆盖整个区域**的领地；
///   没有任何条目时整个数组为 `null`，某个区块没有条目时对应格为 `null`。
/// - `coverage`：在水平方向上完全覆盖整个区域的领地（例如主城），挂在区域级，
///   避免为它们生成上千个格子条目。
///
/// 条目格式见 [WorldIndex]，每个数组内按深度从深到浅排列。
///
/// 正确性依据：同一个点上所有包含它的领地构成一条嵌套链。如果覆盖层里的领地 C 和格子里的领地 T
/// 都包含某点，而 C 比 T 深，那么 T 包含 C、也就覆盖整个区域，T 应当在覆盖层里，矛盾。
/// 所以格子里命中的领地一定比覆盖层里的更深，查询时先查格子、再查覆盖层即可。
final class Page {

    static final int[] NO_ENTRIES = new int[0];

    final int @Nullable [][] tiles;
    final int[] coverage;

    Page(int @Nullable [][] tiles, int[] coverage) {
        this.tiles = tiles;
        this.coverage = coverage;
    }
}
