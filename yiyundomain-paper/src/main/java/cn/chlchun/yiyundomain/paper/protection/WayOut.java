/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.presence.Teleports;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 进不去、又没有地方站的玩家：送到领地外最近的地面。
///
/// 从高处落到禁止进入的领地顶上时，只取消移动会让玩家一直停在半空。从侧面撞上的弹开就会自己落地，见 [Rebound]。
final class WayOut {

    /// 落点离领地的边多远，由近到远。
    private static final int[] MARGINS = {2, 6, 12, 24};
    /// 最近的地方不能站时，沿着边再试这么远的几处。
    private static final int[] ALONG = {0, 4, -4, 10, -10, 24, -24};
    /// 比玩家所在的地面高出、低下这么多格以内都算差不多高；再多的（深坑、别人的屋顶）宁可走远一点。
    private static final int LEVEL = 8;
    private static final double LEVEL_COST = 2;
    /// 比地表低这么多格以上，算在地下（或者高楼里）。
    private static final int DEEP = 8;
    /// 这时：站的地方是空的就往下找到底，是实心的就在上下这么多格里找一条缝。
    private static final int FALL = 128;
    private static final int UP = 6;
    private static final int DOWN = 8;
    private static final long COOLDOWN_MILLIS = 2000;

    private final YiyunDomainPlatform platform;
    private final Guard guard;
    private final int enter;

    WayOut(Guard guard) {
        this.guard = guard;
        this.platform = guard.platform();
        enter = guard.id("movement.enter");
    }

    /// 玩家在 `from` 被 `target` 拦下之后，是不是停在它的顶上下不来。在玩家所在的线程上调用。
    static boolean isStuck(Player player, Location from, Domain target) {
        // 飞着的玩家可以自己走开。
        if (target.isFlat() || player.isFlying() || ((Entity) player).isOnGround()) {
            return false;
        }
        Block feet = from.getBlock();
        if (feet.isLiquid() || Tag.CLIMBABLE.isTagged(feet.getType())) {
            return false;
        }
        Cuboid nearest = target.shape().nearest(from.getBlockX(), from.getBlockY(), from.getBlockZ());
        return from.getBlockY() > nearest.maxY() && Rebound.away(nearest, from).isZero()
                && feet.isPassable() && feet.getRelative(0, -1, 0).isPassable();
    }

    /// 在玩家所在的线程上调用。短时间内重复调用时只处理一次。
    void lead(Player player, Location from, Domain target) {
        PlayerSession session = platform.sessions().find(player.getUniqueId());
        if (session != null && session.tryUse("way-out", COOLDOWN_MILLIS)) {
            World world = from.getWorld();
            int surface = surface(world, from.getBlockX(), from.getBlockZ());
            boolean buried = world.hasCeiling() || surface - from.getBlockY() > DEEP;
            // 顶上是虚空时没有地面可以比较。
            int level = buried || surface <= world.getMinHeight() ? from.getBlockY() : surface;
            new Search(player, target, from, columns(from, target), buried, level).run();
        }
    }

    /// 可能的落点，由近到远，都在领地的四周外面。上级领地也不让进时，最后会落到上级领地外面。
    private List<int[]> columns(Location from, Domain target) {
        int x = from.getBlockX();
        int z = from.getBlockZ();
        DomainSnapshot snapshot = platform.snapshot();
        List<int[]> columns = new ArrayList<>();
        for (Domain level = target; level != null; level = level.parentId() == null ? null : snapshot.domain(level.parentId())) {
            Cuboid bounds = level.shape().nearest(x, from.getBlockY(), z);
            for (int margin : MARGINS) {
                for (int along : ALONG) {
                    int sideX = Math.clamp(x + along, bounds.minX(), bounds.maxX());
                    int sideZ = Math.clamp(z + along, bounds.minZ(), bounds.maxZ());
                    columns.add(new int[] {bounds.minX() - margin, sideZ});
                    columns.add(new int[] {bounds.maxX() + margin, sideZ});
                    columns.add(new int[] {sideX, bounds.minZ() - margin});
                    columns.add(new int[] {sideX, bounds.maxZ() + margin});
                }
            }
        }
        columns.sort(Comparator.comparingDouble(column -> distance(column, from)));
        return columns;
    }

    private static double distance(int[] column, Location from) {
        return Math.hypot(column[0] - from.getBlockX(), column[1] - from.getBlockZ());
    }

    /// 从近到远看每一处，选又近又和原来差不多高的。
    private final class Search {

        private final Player player;
        private final Domain target;
        private final Location from;
        private final World world;
        private final List<int[]> columns;
        private final boolean buried;
        private final int level;
        private int next;
        private @Nullable Location best;
        private double cost = Double.MAX_VALUE;

        /// @param buried 在玩家所在的那一层找，不送到地表上
        /// @param level  和什么高度比较
        Search(Player player, Domain target, Location from, List<int[]> columns, boolean buried, int level) {
            this.player = player;
            this.target = target;
            this.from = from;
            this.world = from.getWorld();
            this.columns = columns;
            this.buried = buried;
            this.level = level;
        }

        void run() {
            while (next < columns.size() && distance(columns.get(next), from) < cost) {
                int[] column = columns.get(next);
                Location at = new Location(world, column[0] + 0.5, from.getY(), column[1] + 0.5);
                if (!world.isChunkLoaded(column[0] >> 4, column[1] >> 4) || !Bukkit.isOwnedByCurrentRegion(at)) {
                    // 可能在别的区域，要先加载区块，再到那个区域的线程上看。
                    world.getChunkAtAsync(at).thenRun(() -> platform.schedulers().region(at, this::run));
                    return;
                }
                next++;
                Block feet = buried ? sameStorey(world.getBlockAt(at)) : ground(world, column[0], column[1]);
                if (feet != null && mayStand(player, feet.getLocation())) {
                    double cost = distance(column, from) + LEVEL_COST * Math.max(0, Math.abs(feet.getY() - level) - LEVEL);
                    if (cost < this.cost) {
                        this.cost = cost;
                        best = feet.getLocation().add(0.5, 0, 0.5);
                    }
                }
            }
            if (best != null) {
                go(player, target, best);
            } else if (buried && !world.hasCeiling()) {
                // 四周都是实心的，只能到地面上去。
                new Search(player, target, from, columns, false, level).run();
            } else if (mayStand(player, world.getSpawnLocation())) {
                go(player, target, world.getSpawnLocation());
            }
        }
    }

    private void go(Player player, Domain target, Location to) {
        platform.schedulers().entity(player, () -> {
            to.setYaw(player.getYaw());
            to.setPitch(player.getPitch());
            player.leaveVehicle();
            player.setGliding(false);
            player.setFallDistance(0);
            platform.guard().teleport(player, to).thenAccept(success -> platform.schedulers().entity(player, () -> {
                if (success) {
                    player.setFallDistance(0);
                    platform.messages().send(player, "denied.sent_out", arg("domain", platform.titles().of(target)));
                }
            }));
        });
    }

    /// 地表上面的那一格。树叶不算地表。
    private static int surface(World world, int x, int z) {
        return world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
    }

    /// 只看地表，不能站就换一处：再往下找会找到矿洞里去。掉进水里不会受伤，所以水面也可以。
    private static @Nullable Block ground(World world, int x, int z) {
        int y = surface(world, x, z);
        return y > world.getMinHeight() && y < world.getMaxHeight() - 1 ? standable(world.getBlockAt(x, y, z)) : null;
    }

    /// 和 `start` 同一层的地面。
    private static @Nullable Block sameStorey(Block start) {
        World world = start.getWorld();
        if (start.isPassable()) {
            for (int down = 0; down <= FALL && start.getY() - down > world.getMinHeight(); down++) {
                Block feet = start.getRelative(0, -down, 0);
                if (standable(feet) != null) {
                    return feet;
                }
                if (!feet.isPassable() || feet.isLiquid()) {
                    return null;
                }
            }
            return null;
        }
        for (int distance = 1; distance <= DOWN; distance++) {
            for (int step : new int[] {distance, -distance}) {
                int y = start.getY() + step;
                if (step <= UP && y > world.getMinHeight() && y < world.getMaxHeight() - 1) {
                    Block feet = standable(start.getRelative(0, step, 0));
                    if (feet != null) {
                        return feet;
                    }
                }
            }
        }
        return null;
    }

    private static @Nullable Block standable(Block feet) {
        return Teleports.isSafe(feet) || Teleports.isWaterSurface(feet) ? feet : null;
    }

    private boolean mayStand(Player player, Location at) {
        return guard.allows(player.getUniqueId(), at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), enter);
    }
}
