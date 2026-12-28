/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.Face;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Levelled;
import org.jspecify.annotations.Nullable;

/// 世界里真实的地面，以及玩家从哪里看过去。只在玩家所在的线程上使用。
///
/// 平时线贴着地表，玩家怎么走都不变。进了地下（或者在有顶的世界里），地表看不见，才换成他所在的那一层。
///
/// 地面是看得见的那一层：树、竹子、大蘑菇不算，雪和地毯算在内，水面按真实的高度。
final class WorldGround implements GroundPath.Ground {

    /// 走出这么远，或者上下这么多格，才重新决定线的粗细和文字的位置，来回走几步什么都不变。
    static final double MOVED = 6;
    private static final double CLIMBED = 3;
    /// 头上比这更厚、又照不到天光，算进了地下；比较薄，或者照得到天光了，才算出来。
    /// 进去和出来的条件不一样，在洞口来回走不会反复变。
    private static final double DEEP = 8;
    private static final double SHALLOW = 4;
    private static final int DAYLIGHT = 6;
    /// 在地下时，上下走出这么多格才换一层。
    private static final double STOREY = 6;
    /// 在地下时，从那一层往上、往下各找多远。
    private static final int UP = 6;
    private static final int DOWN = 8;
    /// 飞在空中时往下找多远。
    private static final int FALL = 64;
    /// 更远的地方不看。
    private static final int FAR = 256;
    /// 看过的地方分成这么多次重新看一遍，地形变了线才跟着变。每次 [BorderCues#STEP_TICKS] tick，一遍 4 秒。
    private static final int ROUND = 40;
    private static final int MOST_AT_ONCE = 200;
    private static final int MAX_KEPT = 20_000;
    /// 比这更厚的是实心的地，不是悬在头上的东西。
    private static final int THICK = 6;
    /// 悬着的东西底下，最多往下找多远，至少空几格才算另一层。
    private static final int DEPTH = 128;
    private static final int ROOM = 2;
    /// 满格的水面有多高。
    private static final double WATER = 8 / 9.0;
    /// 长在地上、不会当作地面的东西。树干另外判断，见 [#isTrunk]。
    private static final Set<Material> PLANTS = Set.of(Material.BAMBOO, Material.CACTUS, Material.BROWN_MUSHROOM_BLOCK,
            Material.RED_MUSHROOM_BLOCK, Material.MUSHROOM_STEM, Material.MANGROVE_ROOTS, Material.AZALEA,
            Material.FLOWERING_AZALEA, Material.CHORUS_PLANT, Material.CHORUS_FLOWER);
    private static final Set<Material> WATER_PLANTS = Set.of(Material.KELP, Material.KELP_PLANT, Material.SEAGRASS, Material.TALL_SEAGRASS);
    private static final Column UNLOADED = new Column(GroundPath.UNKNOWN, null);

    /// @param below 见 [GroundPath.Ground#below]；还没有用到时为空
    private record Column(double top, @Nullable List<Double> below) {
    }

    private World world;
    private boolean underground;
    private final Map<Long, Column> surface = new HashMap<>();
    final Map<BorderLines.Edge, Double> widths = new HashMap<>();
    /// 地下的那一层。
    private final Map<Long, Column> layer = new HashMap<>();
    private Iterator<Long> round = Collections.emptyIterator();

    private double level;
    private double x;
    private double z;
    private double footing;
    private GroundPath path;
    private Object stamp = new Object();
    private final BorderStats stats;
    private static final ThreadLocal<long[]> SHARED = ThreadLocal.withInitial(() -> new long[2048 * 5]);
    private long checkedTick = Long.MIN_VALUE;
    private double lastX, lastY, lastZ;
    private int reads, reused;

    WorldGround(Location at, BorderStats stats) {
        this.stats = stats;
        world = at.getWorld();
        remember(at, Bukkit.getCurrentTick());
        arrive(at);
    }

    private void remember(Location at, long tick) {
        checkedTick = tick;
        lastX = at.getX();
        lastY = at.getY();
        lastZ = at.getZ();
    }

    void report() {
        if (reads > 0) {
            stats.columns.add(reads);
            reads = 0;
        }
        if (reused > 0) {
            stats.reused.add(reused);
            reused = 0;
        }
    }

    private void arrive(Location at) {
        world = at.getWorld();
        surface.clear();
        widths.clear();
        double now = below(at);
        underground = isUnderground(at, now, false);
        enter(now);
        look(at, now);
    }

    /// 每次使用之前调用。
    void follow(Location at) {
        long tick = Bukkit.getCurrentTick();
        if (tick == checkedTick && lastX == at.getX() && lastY == at.getY() && lastZ == at.getZ() && at.getWorld() == world) {
            return;
        }
        remember(at, tick);
        if (!at.getWorld().equals(world)) {
            arrive(at);
            return;
        }
        double now = below(at);
        boolean inside = isUnderground(at, now, underground);
        if (inside != underground || Math.abs(now - level) > STOREY) {
            underground = inside;
            enter(now);
        }
        if (Math.hypot(at.getX() - x, at.getZ() - z) > MOVED || Math.abs(now - footing) > CLIMBED) {
            look(at, now);
        }
    }

    private void enter(double now) {
        level = now;
        layer.clear();
        round = Collections.emptyIterator();
        redraw();
    }

    private void look(Location at, double now) {
        x = at.getX();
        z = at.getZ();
        footing = now;
        stamp = new Object();
    }

    private void redraw() {
        path = new GroundPath(this, level);
        stamp = new Object();
    }

    /// 每次 tick 重新看一小部分。
    void refresh() {
        Map<Long, Column> columns = columns();
        if (!round.hasNext()) {
            boolean evicted = columns.keySet().removeIf(key -> isFar(blockX(key), blockZ(key)));
            if (columns.size() > MAX_KEPT) {
                columns.clear();
                evicted = true;
            }
            if (evicted) {
                path = new GroundPath(this, level);
            }
            round = List.copyOf(columns.keySet()).iterator();
        }
        int changed = 0;
        for (int i = Math.min(columns.size() / ROUND + 1, MOST_AT_ONCE); i > 0 && round.hasNext(); i--) {
            long key = round.next();
            // 区块卸载之后保留原来的高度。
            Column before = columns.get(key);
            if (before != null && canRead(blockX(key), blockZ(key))) {
                Column now = read(blockX(key), blockZ(key), before.below() != null);
                columns.put(key, now);
                if (!before.equals(now)) {
                    if (++changed <= 16) {
                        path.invalidate(blockX(key), blockZ(key));
                    }
                }
            }
        }
        if (changed > 16) {
            redraw();
        } else if (changed != 0) {
            stamp = new Object();
        }
    }

    /// 地面、玩家的位置变了之后换成另一个，没有变就不用重新画。
    Object stamp() {
        return stamp;
    }

    GroundPath path() {
        return path;
    }

    /// 从哪里看过去，决定粗细和文字的位置。
    double x() {
        return x;
    }

    double z() {
        return z;
    }

    /// 玩家脚下地面的高度。跳起来、飞起来都不变。
    double footing() {
        return footing;
    }

    private Map<Long, Column> columns() {
        return underground ? layer : surface;
    }

    @Override
    public double at(int x, int z) {
        return isFar(x, z) ? GroundPath.UNKNOWN
                : columns().computeIfAbsent(key(x, z), _ -> canRead(x, z) ? read(x, z, false) : UNLOADED).top();
    }

    @Override
    public List<Double> below(int x, int z) {
        Column column = columns().get(key(x, z));
        if (column != null && column.below() != null) {
            return column.below();
        }
        if (!canRead(x, z)) {
            return List.of();
        }
        Column read = read(x, z, true);
        columns().put(key(x, z), read);
        return Objects.requireNonNull(read.below());
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    private static int blockX(long key) {
        return (int) (key >> 32);
    }

    private static int blockZ(long key) {
        return (int) key;
    }

    private boolean isFar(int x, int z) {
        return Math.abs(x - this.x) > FAR || Math.abs(z - this.z) > FAR;
    }

    /// 远处没有加载的区块不读；Folia 上属于别的区域的也不能读。
    private boolean canRead(int x, int z) {
        return world.isChunkLoaded(x >> 4, z >> 4) && Bukkit.isOwnedByCurrentRegion(world, x >> 4, z >> 4);
    }

    /// 面上的一点看不看得见：两侧都是实心方块时看不见。
    boolean isOpen(Face face, double x, double y, double z) {
        double dx = face == Face.EAST || face == Face.WEST ? 0.5 : 0;
        double dy = face == Face.UP || face == Face.DOWN ? 0.5 : 0;
        double dz = face == Face.NORTH || face == Face.SOUTH ? 0.5 : 0;
        return !isSolid(x - dx, y - dy, z - dz) || !isSolid(x + dx, y + dy, z + dz);
    }

    private boolean isSolid(double x, double y, double z) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        return canRead(blockX, blockZ) && world.getBlockAt(blockX, (int) Math.floor(y), blockZ).getType().isOccluding();
    }

    /// @param below 要不要看悬着的东西底下。在地下时只看玩家所在的那一层
    private Column read(int x, int z, boolean below) {
        reads++;
        double top = underground ? find(x, z, (int) Math.floor(level)) : sharedSurface(x, z);
        return new Column(top, !below ? null : underground || Double.isNaN(top) ? List.of() : beneath(x, z, top));
    }

    private double sharedSurface(int east, int south) {
        long[] cache = SHARED.get();
        int base = ((east * 131 + south) & 2047) * 5;
        long stamp = Integer.toUnsignedLong(Bukkit.getCurrentTick()) + 1;
        long column = key(east, south);
        long high = world.getUID().getMostSignificantBits();
        long low = world.getUID().getLeastSignificantBits();
        if (cache[base] == stamp && cache[base + 1] == column && cache[base + 2] == high && cache[base + 3] == low) {
            reads--;
            reused++;
            return Double.longBitsToDouble(cache[base + 4]);
        }
        double height = surface(east, south);
        cache[base] = stamp;
        cache[base + 1] = column;
        cache[base + 2] = high;
        cache[base + 3] = low;
        cache[base + 4] = Double.doubleToRawLongBits(height);
        return height;
    }

    private boolean isUnderground(Location at, double below, boolean before) {
        // 下界的地表是顶上的基岩。
        if (world.hasCeiling()) {
            return true;
        }
        double cover = surface(at.getBlockX(), at.getBlockZ()) - below;
        int light = world.hasSkyLight() ? at.getBlock().getRelative(BlockFace.UP).getLightFromSky() : 0;
        return before ? cover > SHALLOW && light < DAYLIGHT : cover > DEEP && light == 0;
    }

    private double below(Location at) {
        double found = Double.NaN;
        for (int y = at.getBlockY(); Double.isNaN(found) && y > at.getBlockY() - FALL && y > world.getMinHeight(); y -= DOWN) {
            found = find(at.getBlockX(), at.getBlockZ(), y);
        }
        return Double.isNaN(found) ? at.getY() : found;
    }

    private double find(int x, int z, int feet) {
        if (isGround(world.getBlockAt(x, feet, z))) {
            for (int y = feet + 1; y <= feet + UP; y++) {
                if (!isGround(world.getBlockAt(x, y, z))) {
                    return top(world.getBlockAt(x, y - 1, z));
                }
            }
            return Double.NaN;
        }
        for (int y = feet - 1; y >= feet - DOWN; y--) {
            if (isGround(world.getBlockAt(x, y, z))) {
                return top(world.getBlockAt(x, y, z));
            }
        }
        return Double.NaN;
    }

    /// 虚空上什么都没有。
    private double surface(int x, int z) {
        for (int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES); y >= world.getMinHeight(); y--) {
            Block block = world.getBlockAt(x, y, z);
            if (isGround(block) && !isTrunk(block)) {
                return top(block);
            }
        }
        return Double.NaN;
    }

    /// 上面长着树叶的原木是树干、树枝；用原木盖的房子上面没有树叶。
    private boolean isTrunk(Block block) {
        return Tag.LOGS.isTagged(block.getType()) && world.getHighestBlockYAt(block.getX(), block.getZ(), HeightMap.MOTION_BLOCKING)
                > world.getHighestBlockYAt(block.getX(), block.getZ(), HeightMap.MOTION_BLOCKING_NO_LEAVES);
    }

    private List<Double> beneath(int x, int z, double top) {
        List<Double> found = new ArrayList<>();
        int y = (int) Math.ceil(top) - 1;
        int bottom = Math.max(world.getMinHeight(), y - DEPTH);
        while (true) {
            for (int thick = 0; y >= bottom && isGround(world.getBlockAt(x, y, z)); y--) {
                if (++thick > THICK) {
                    return List.copyOf(found);
                }
            }
            int room = 0;
            for (; y >= bottom && !isGround(world.getBlockAt(x, y, z)); y--) {
                room++;
            }
            if (y < bottom) {
                return List.copyOf(found);
            }
            if (room >= ROOM) {
                found.add(top(world.getBlockAt(x, y, z)));
            }
        }
    }

    private static boolean isGround(Block block) {
        Material type = block.getType();
        return (block.isLiquid() || !block.isPassable() || WATER_PLANTS.contains(type)) && !PLANTS.contains(type) && !Tag.LEAVES.isTagged(type);
    }

    /// 看得见的顶面有多高。
    private static double top(Block block) {
        if (block.isLiquid() || block.isPassable()) {
            int level = block.getBlockData() instanceof Levelled liquid ? liquid.getLevel() : 0;
            // 1 到 7 是越流越浅，8 以上是从上面落下来的。
            return block.getY() + (level > 0 && level < 8 ? (8 - level) / 9.0 : WATER);
        }
        Block above = block.getRelative(BlockFace.UP);
        while (above.getType() == Material.POWDER_SNOW) {
            block = above;
            above = block.getRelative(BlockFace.UP);
        }
        // 薄雪和地毯会盖住贴在方块上的线。
        boolean covered = above.getType() == Material.SNOW || above.getType() == Material.MOSS_CARPET || Tag.WOOL_CARPETS.isTagged(above.getType());
        return covered ? above.getBoundingBox().getMaxY() : block.getType() == Material.POWDER_SNOW ? block.getY() + 1.0 : block.getBoundingBox().getMaxY();
    }
}
