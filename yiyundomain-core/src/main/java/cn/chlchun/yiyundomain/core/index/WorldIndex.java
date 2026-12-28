/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.index;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/// 一个世界的区块瓦片空间索引。不可变：更新返回新实例，由快照整体发布。
///
/// 结构：`区域坐标 → Page`，每页 1024 个格子（每个区块一格）加一个区域级覆盖层。
/// 每个条目占 8 个 `int`：`minX, minY, minZ, maxX, maxY, maxZ, slot, depth`，同一数组内按深度从深到浅排列，
/// 所以第一个包含查询点的条目就是最深的领地。
///
/// 查询 [#lookup] 只做一次哈希探测和极少量比较，不分配对象，任何线程都可以无锁调用。
public final class WorldIndex {

    public static final WorldIndex EMPTY = new WorldIndex(LongPageMap.EMPTY, 0);

    static final int REGION_SHIFT = 9;
    static final int REGION_CHUNK_SHIFT = 5;
    static final int TILES_PER_PAGE = 1 << (REGION_CHUNK_SHIFT * 2);
    static final int ENTRY = 8;
    private static final int SLOT = 6;
    private static final int DEPTH = 7;

    private final LongPageMap pages;
    private final Object revision = new Object();
    private final long version;

    private WorldIndex(LongPageMap pages, long version) {
        this.pages = pages;
        this.version = version;
    }

    /// 每次更新加 1。玩家位置缓存用它判断索引是否变化。
    public long version() {
        return version;
    }

    public Object revision() {
        return revision;
    }

    /// 查询包含该点的最深一层领地的 slot；不在任何领地时返回 -1。热路径：零分配。
    public int lookup(int x, int y, int z) {
        Page page = pages.get(regionKey(x >> REGION_SHIFT, z >> REGION_SHIFT));
        if (page == null) {
            return -1;
        }
        int[][] tiles = page.tiles;
        if (tiles != null) {
            int[] tile = tiles[tileIndex(x >> 4, z >> 4)];
            if (tile != null) {
                int hit = scan(tile, x, y, z);
                if (hit >= 0) {
                    if (page.coverage.length > 0 && page.coverage[DEPTH] > tile[hit + DEPTH]) {
                        int covering = scan(page.coverage, x, y, z);
                        if (covering >= 0 && page.coverage[covering + DEPTH] > tile[hit + DEPTH]) {
                            return page.coverage[covering + SLOT];
                        }
                    }
                    return tile[hit + SLOT];
                }
            }
        }
        int covering = scan(page.coverage, x, y, z);
        return covering < 0 ? -1 : page.coverage[covering + SLOT];
    }

    public int strictlyEnclosing(Cuboid box) {
        Page page = pages.get(regionKey(box.minX() >> REGION_SHIFT, box.minZ() >> REGION_SHIFT));
        if (page == null) {
            return -1;
        }
        int[] tile = page.tiles == null ? null : page.tiles[tileIndex(box.minChunkX(), box.minChunkZ())];
        int best = -1;
        int depth = -1;
        for (int layer = 0; layer < 2; layer++) {
            int[] entries = layer == 0 ? tile : page.coverage;
            if (entries == null) {
                continue;
            }
            for (int offset = 0; offset < entries.length; offset += ENTRY) {
                int candidate = entries[offset + DEPTH];
                if (candidate < depth) {
                    break;
                }
                int slot = entries[offset + SLOT];
                if ((candidate > depth || slot < best)
                        && entries[offset] <= box.minX() && entries[offset + 1] <= box.minY() && entries[offset + 2] <= box.minZ()
                        && entries[offset + 3] >= box.maxX() && entries[offset + 4] >= box.maxY() && entries[offset + 5] >= box.maxZ()
                        && (entries[offset] < box.minX() || entries[offset + 1] < box.minY() || entries[offset + 2] < box.minZ()
                        || entries[offset + 3] > box.maxX() || entries[offset + 4] > box.maxY() || entries[offset + 5] > box.maxZ())) {
                    best = slot;
                    depth = candidate;
                }
            }
        }
        return best;
    }

    /// 这个区块柱是否不与任何领地相交。荒野里的事件据此在一次哈希探测后直接退出。
    public boolean isWilderness(int chunkX, int chunkZ) {
        Page page = pages.get(regionKey(chunkX >> REGION_CHUNK_SHIFT, chunkZ >> REGION_CHUNK_SHIFT));
        if (page == null) {
            return true;
        }
        if (page.coverage.length > 0) {
            return false;
        }
        return page.tiles == null || page.tiles[tileIndex(chunkX, chunkZ)] == null;
    }

    /// 与给定范围相交的所有领地的 slot（去重、升序）。用于重叠检查、邻居查询和显示附近的边界。
    public int[] query(Cuboid box) {
        int minRx = box.minX() >> REGION_SHIFT;
        int maxRx = box.maxX() >> REGION_SHIFT;
        int minRz = box.minZ() >> REGION_SHIFT;
        int maxRz = box.maxZ() >> REGION_SHIFT;
        if (pages.size() == 0) {
            return Page.NO_ENTRIES;
        }
        if (minRx == maxRx && minRz == maxRz) {
            Page page = pages.get(regionKey(minRx, minRz));
            if (page == null) {
                return Page.NO_ENTRIES;
            }
            Slots single = new Slots();
            collect(page, minRx, minRz, box, single);
            return single.sorted();
        }
        Slots found = new Slots();
        long regionCount = (long) (maxRx - minRx + 1) * (maxRz - minRz + 1);
        if (regionCount > pages.size()) {
            // 范围很大时，遍历已有的页比遍历范围内的每个区域更快。
            pages.forEach((key, page) -> {
                int rx = (int) (key >> 32);
                int rz = (int) (long) key;
                if (rx >= minRx && rx <= maxRx && rz >= minRz && rz <= maxRz) {
                    collect(page, rx, rz, box, found);
                }
            });
        } else {
            for (int rx = minRx; rx <= maxRx; rx++) {
                for (int rz = minRz; rz <= maxRz; rz++) {
                    Page page = pages.get(regionKey(rx, rz));
                    if (page != null) {
                        collect(page, rx, rz, box, found);
                    }
                }
            }
        }
        return found.sorted();
    }

    /// 应用一批变更，返回新的索引；本实例不变。先处理所有移除，再处理所有新增，
    /// 所以同一批里释放并复用同一个 slot 也是安全的。
    ///
    /// 约定：同一批里每块领地最多一条变更（快照的 `ChangeSet` 保证这一点）。
    ///
    /// 成本只和这批领地覆盖的区块数有关，和世界里的领地总数无关。
    public WorldIndex apply(Collection<IndexChange> changes) {
        if (changes.isEmpty()) {
            return this;
        }
        Map<Long, PageBuilder> builders = new HashMap<>();
        for (IndexChange change : changes) {
            if (change.oldBounds() != null) {
                forEachRegion(change.oldBounds(), (rx, rz) -> builder(builders, rx, rz).remove(change.oldBounds(), change.slot()));
            }
        }
        for (IndexChange change : changes) {
            if (change.newBounds() != null) {
                Cuboid bounds = change.newBounds();
                int[] entry = {bounds.minX(), bounds.minY(), bounds.minZ(),
                        bounds.maxX(), bounds.maxY(), bounds.maxZ(), change.slot(), change.depth()};
                forEachRegion(bounds, (rx, rz) -> builder(builders, rx, rz).add(bounds, entry));
            }
        }
        LongPageMap.Builder map = pages.toBuilder();
        builders.forEach((key, builder) -> {
            Page page = builder.build();
            if (page == null) {
                map.remove(key);
            } else {
                map.put(key, page);
            }
        });
        return new WorldIndex(map.build(), version + 1);
    }

    public IndexStats stats() {
        int[] counts = new int[2];
        long[] entries = new long[2];
        long[] bytes = {0};
        Map<int[], Boolean> shared = new IdentityHashMap<>();
        pages.forEach((_, page) -> {
            counts[0]++;
            bytes[0] += 16 + 8 + 16;
            entries[1] += page.coverage.length / ENTRY;
            bytes[0] += arrayBytes(page.coverage, shared);
            if (page.tiles != null) {
                bytes[0] += 16 + 4L * TILES_PER_PAGE;
                for (int[] tile : page.tiles) {
                    if (tile != null) {
                        counts[1]++;
                        entries[0] += tile.length / ENTRY;
                        bytes[0] += arrayBytes(tile, shared);
                    }
                }
            }
        });
        bytes[0] += 16L * Math.max(4, pages.size() * 2);
        return new IndexStats(counts[0], counts[1], entries[0], entries[1], bytes[0]);
    }

    private static long arrayBytes(int[] values, Map<int[], Boolean> shared) {
        if (values.length == 0 || values.length == ENTRY && shared.put(values, Boolean.TRUE) != null) {
            return 0;
        }
        return (16 + 4L * values.length + 7) & ~7L;
    }

    static long regionKey(int regionX, int regionZ) {
        return ((long) regionX << 32) | (regionZ & 0xFFFF_FFFFL);
    }

    static int tileIndex(int chunkX, int chunkZ) {
        return (chunkX & 31) | ((chunkZ & 31) << REGION_CHUNK_SHIFT);
    }

    private static int scan(int[] entries, int x, int y, int z) {
        for (int i = 0; i < entries.length; i += ENTRY) {
            if (x >= entries[i] && y >= entries[i + 1] && z >= entries[i + 2]
                    && x <= entries[i + 3] && y <= entries[i + 4] && z <= entries[i + 5]) {
                return i;
            }
        }
        return -1;
    }

    private static void collect(Page page, int rx, int rz, Cuboid box, Slots found) {
        collectEntries(page.coverage, box, found);
        if (page.tiles == null) {
            return;
        }
        int minCx = Math.max(box.minChunkX(), rx << REGION_CHUNK_SHIFT);
        int maxCx = Math.min(box.maxChunkX(), (rx << REGION_CHUNK_SHIFT) + 31);
        int minCz = Math.max(box.minChunkZ(), rz << REGION_CHUNK_SHIFT);
        int maxCz = Math.min(box.maxChunkZ(), (rz << REGION_CHUNK_SHIFT) + 31);
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                int[] tile = page.tiles[tileIndex(cx, cz)];
                if (tile != null) {
                    collectEntries(tile, box, found);
                }
            }
        }
    }

    private static void collectEntries(int[] entries, Cuboid box, Slots found) {
        for (int i = 0; i < entries.length; i += ENTRY) {
            if (entries[i] <= box.maxX() && entries[i + 3] >= box.minX()
                    && entries[i + 1] <= box.maxY() && entries[i + 4] >= box.minY()
                    && entries[i + 2] <= box.maxZ() && entries[i + 5] >= box.minZ()) {
                found.add(entries[i + SLOT]);
            }
        }
    }

    /// 查询过程中找到的 slot。附近通常只有几块领地，逐个比较去重就够了；多了才换成位集，它的大小和领地总数有关。
    private static final class Slots {

        private int[] few = new int[8];
        private int count;
        private @Nullable BitSet many;

        void add(int slot) {
            if (many != null) {
                many.set(slot);
                return;
            }
            // 同一块领地跨多个瓦片，重复的多半是刚加入的那个。
            for (int i = count - 1; i >= 0; i--) {
                if (few[i] == slot) {
                    return;
                }
            }
            if (count == few.length) {
                BitSet all = new BitSet();
                for (int known : few) {
                    all.set(known);
                }
                all.set(slot);
                many = all;
                return;
            }
            few[count++] = slot;
        }

        int[] sorted() {
            if (many != null) {
                return many.stream().toArray();
            }
            if (count == 0) {
                return Page.NO_ENTRIES;
            }
            int[] result = Arrays.copyOf(few, count);
            Arrays.sort(result);
            return result;
        }
    }

    private PageBuilder builder(Map<Long, PageBuilder> builders, int rx, int rz) {
        return builders.computeIfAbsent(regionKey(rx, rz), key -> new PageBuilder(rx, rz, pages.get(key)));
    }

    private interface RegionVisitor {
        void visit(int regionX, int regionZ);
    }

    private static void forEachRegion(Cuboid bounds, RegionVisitor visitor) {
        for (int rx = bounds.minX() >> REGION_SHIFT; rx <= bounds.maxX() >> REGION_SHIFT; rx++) {
            for (int rz = bounds.minZ() >> REGION_SHIFT; rz <= bounds.maxZ() >> REGION_SHIFT; rz++) {
                visitor.visit(rx, rz);
            }
        }
    }

    /// 一个区域页的写时复制编辑器：只复制被改动的部分，旧页保持不变（旧快照的读者不受影响）。
    private static final class PageBuilder {
        private final int minX;
        private final int maxX;
        private final int minZ;
        private final int maxZ;
        private final int chunkBaseX;
        private final int chunkBaseZ;
        private int @Nullable [][] tiles;
        private boolean tilesCopied;
        private int[] coverage;

        PageBuilder(int rx, int rz, @Nullable Page existing) {
            this.minX = rx << REGION_SHIFT;
            this.maxX = minX + (1 << REGION_SHIFT) - 1;
            this.minZ = rz << REGION_SHIFT;
            this.maxZ = minZ + (1 << REGION_SHIFT) - 1;
            this.chunkBaseX = rx << REGION_CHUNK_SHIFT;
            this.chunkBaseZ = rz << REGION_CHUNK_SHIFT;
            this.tiles = existing == null ? null : existing.tiles;
            this.coverage = existing == null ? Page.NO_ENTRIES : existing.coverage;
        }

        private boolean covers(Cuboid b) {
            return b.minX() <= minX && b.maxX() >= maxX && b.minZ() <= minZ && b.maxZ() >= maxZ;
        }

        void remove(Cuboid bounds, int slot) {
            if (covers(bounds)) {
                coverage = without(coverage, slot, bounds);
                return;
            }
            if (tiles == null) {
                return;
            }
            forEachTile(bounds, index -> {
                int[] tile = tiles[index];
                if (tile != null) {
                    int[] updated = without(tile, slot, bounds);
                    mutableTiles()[index] = updated.length == 0 ? null : updated;
                }
            });
        }

        void add(Cuboid bounds, int[] entry) {
            if (covers(bounds)) {
                coverage = insert(coverage, entry);
                return;
            }
            forEachTile(bounds, index -> {
                int[][] mutable = mutableTiles();
                int[] tile = mutable[index];
                mutable[index] = insert(tile == null ? Page.NO_ENTRIES : tile, entry);
            });
        }

        @Nullable Page build() {
            int[][] result = tiles;
            if (result != null && tilesCopied) {
                boolean any = false;
                for (int[] tile : result) {
                    if (tile != null) {
                        any = true;
                        break;
                    }
                }
                if (!any) {
                    result = null;
                }
            }
            if (result == null && coverage.length == 0) {
                return null;
            }
            return new Page(result, coverage);
        }

        private int[][] mutableTiles() {
            if (!tilesCopied) {
                tiles = tiles == null ? new int[TILES_PER_PAGE][] : tiles.clone();
                tilesCopied = true;
            }
            return tiles;
        }

        private interface TileVisitor {
            void visit(int index);
        }

        private void forEachTile(Cuboid bounds, TileVisitor visitor) {
            int fromX = Math.max(bounds.minChunkX(), chunkBaseX);
            int toX = Math.min(bounds.maxChunkX(), chunkBaseX + 31);
            int fromZ = Math.max(bounds.minChunkZ(), chunkBaseZ);
            int toZ = Math.min(bounds.maxChunkZ(), chunkBaseZ + 31);
            for (int cx = fromX; cx <= toX; cx++) {
                for (int cz = fromZ; cz <= toZ; cz++) {
                    visitor.visit(tileIndex(cx, cz));
                }
            }
        }

        private static boolean matches(int[] entries, int offset, int slot, Cuboid bounds) {
            return entries[offset + SLOT] == slot && entries[offset] == bounds.minX() && entries[offset + 1] == bounds.minY()
                    && entries[offset + 2] == bounds.minZ() && entries[offset + 3] == bounds.maxX()
                    && entries[offset + 4] == bounds.maxY() && entries[offset + 5] == bounds.maxZ();
        }

        private static int[] without(int[] entries, int slot, Cuboid bounds) {
            if (entries.length == ENTRY) {
                return matches(entries, 0, slot, bounds) ? Page.NO_ENTRIES : entries;
            }
            int matches = 0;
            for (int i = 0; i < entries.length; i += ENTRY) {
                if (matches(entries, i, slot, bounds)) {
                    matches++;
                }
            }
            if (matches == 0) {
                return entries;
            }
            int[] result = new int[entries.length - matches * ENTRY];
            int out = 0;
            for (int i = 0; i < entries.length; i += ENTRY) {
                if (!matches(entries, i, slot, bounds)) {
                    System.arraycopy(entries, i, result, out, ENTRY);
                    out += ENTRY;
                }
            }
            return result.length == 0 ? Page.NO_ENTRIES : result;
        }

        /// 插入后仍按深度从深到浅排列。
        private static int[] insert(int[] entries, int[] entry) {
            if (entries.length == 0) {
                return entry;
            }
            int depth = entry[DEPTH];
            int position = entries.length;
            for (int i = 0; i < entries.length; i += ENTRY) {
                if (entries[i + DEPTH] < depth) {
                    position = i;
                    break;
                }
            }
            int[] result = new int[entries.length + ENTRY];
            System.arraycopy(entries, 0, result, 0, position);
            System.arraycopy(entry, 0, result, position, ENTRY);
            System.arraycopy(entries, position, result, position + ENTRY, entries.length - position);
            return result;
        }
    }
}
