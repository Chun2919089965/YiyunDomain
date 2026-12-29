/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import io.papermc.paper.event.entity.EntityLungeEvent;
import io.papermc.paper.event.entity.EntityMoveEvent;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HappyGhast;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRiptideEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;

/// 进入领地（走路、骑乘、上线、重生）、鞘翅、激流，以及末影珍珠、紫颂果等传送。
final class MovementModule implements Listener {

    private final Guard guard;
    private final int portal;
    private final int teleport;
    private final Passage passage;
    private final WayOut wayOut;
    private final int enter;
    private final int elytra;
    private final int riptide;
    private final int lunge;
    private final int pearl;
    private final int chorus;

    MovementModule(Guard guard, Passage passage) {
        this.guard = guard;
        portal = guard.id("movement.portal");
        teleport = guard.id("movement.teleport");
        this.passage = passage;
        wayOut = new WayOut(guard);
        enter = guard.id("movement.enter");
        elytra = guard.id("movement.elytra");
        riptide = guard.id("movement.riptide");
        lunge = guard.id("movement.lunge");
        pearl = guard.id("movement.ender_pearl");
        chorus = guard.id("movement.chorus_fruit");
    }

    private static final int RESPAWN_CHECK_TICKS = 10;
    /// 紫颂果的最大传送距离。
    private static final int CHORUS_RANGE = 8;

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent) {
            return;
        }
        Player player = event.getPlayer();
        if (player.isInsideVehicle()) {
            onDrive(event, player);
            return;
        }
        if (!event.hasChangedBlock()) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        PlayerSession session = guard.platform().sessions().find(player.getUniqueId());
        DomainSnapshot snapshot = guard.platform().snapshot();
        Domain target = session == null ? snapshot.at(to.getWorld().getUID(), to.getBlockX(), to.getBlockY(), to.getBlockZ())
                : session.cursor().at(snapshot, to.getWorld().getUID(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
        if (target != null && (session == null || !session.cursor().staysInside(snapshot, target, from.getWorld().getUID(),
                from.getBlockX(), from.getBlockY(), from.getBlockZ())) && guard.deniesEntry(snapshot, player, from, to, target, enter)) {
            event.setCancelled(true);
            block(player, from, to, target);
            return;
        }
        if (player.isGliding() && guard.denies(player, to, elytra)) {
            player.setGliding(false);
        }
        if (session != null) {
            guard.platform().greeter().arrived(player, session, to, target);
        }
    }

    /// 从侧面撞上的往外弹开，自己会落地；停在领地顶上下不来的，送到外面的地面。
    private void block(Player player, Location from, Location to, Domain target) {
        if (WayOut.isStuck(player, from, target)) {
            wayOut.lead(player, from, target);
        } else {
            push(player, Rebound.of(player, target.shape().nearest(to.getBlockX(), to.getBlockY(), to.getBlockZ()), from, to));
        }
    }

    /// 事件取消之后服务端会把速度清零，所以等它放回去了再推。
    private void push(Entity mover, Vector speed) {
        if (!speed.isZero()) {
            guard.platform().schedulers().entity(mover, () -> mover.setVelocity(speed));
        }
    }

    // ———————————————————————— 骑着生物、坐着载具 ————————————————————————

    /// 玩家自己驾驶坐骑、船。触发事件时坐骑已经走过去了，取消事件只会挪动玩家，所以要把坐骑也放回去。
    ///
    /// 进没进领地按坐骑的位置算：玩家坐得偏前或偏后，会比坐骑早一格或晚一格。
    private void onDrive(PlayerMoveEvent event, Player driver) {
        Entity vehicle = root(driver);
        Location to = vehicle.getLocation();
        Location from = to.clone().subtract(event.getTo().toVector().subtract(event.getFrom().toVector()));
        if (isSameBlock(from, to)) {
            return;
        }
        DomainSnapshot snapshot = guard.platform().snapshot();
        Domain target = snapshot.at(to.getWorld().getUID(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
        if (target != null && guard.deniesEntry(snapshot, driver, from, to, target, enter)) {
            event.setCancelled(true);
            // 会飞的坐骑自己能停住，其他坐骑会一直掉不下来。
            if (!(vehicle instanceof HappyGhast) && WayOut.isStuck(driver, from, target)) {
                driver.leaveVehicle();
                wayOut.lead(driver, from, target);
            } else {
                Passage.turnBack(vehicle, from);
                push(vehicle, Rebound.of(vehicle, target.shape().nearest(to.getBlockX(), to.getBlockY(), to.getBlockZ()), from, to));
            }
            return;
        }
        if (vehicle instanceof LivingEntity && passage.deniesMob(vehicle, from, to)) {
            event.setCancelled(true);
            Passage.turnBack(vehicle, from);
            return;
        }
        expelRiders(vehicle, driver, from, to);
        arrived(driver, to);
    }

    /// 没有玩家驾驶的坐骑：自己走的、被牵着走的、被推着走的。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMountMove(EntityMoveEvent event) {
        if (!event.getEntity().isEmpty() && event.hasChangedBlock() && !event.getEntity().isInsideVehicle()) {
            expelRiders(event.getEntity(), null, event.getFrom(), event.getTo());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onVehicleMove(VehicleMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (!isSameBlock(from, to)) {
            expelRiders(event.getVehicle(), null, from, to);
        }
    }

    /// 坐到里面的椅子、船、坐骑上也是进入，这时不触发移动事件。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMount(EntityMountEvent event) {
        if (event.getEntity() instanceof Player player) {
            Location to = event.getMount().getLocation();
            if (deniesEntry(player, player.getLocation(), to)) {
                event.setCancelled(true);
            } else {
                arrived(player, to);
            }
        }
    }

    /// 不能进去的乘客请下来，放到边界外；其他人继续走。
    ///
    /// @param driver 已经检查过的驾驶者
    private void expelRiders(Entity vehicle, @Nullable Player driver, Location from, Location to) {
        if (vehicle.isEmpty()) {
            return;
        }
        for (Entity passenger : vehicle.getPassengers()) {
            if (passenger instanceof Player player && !player.equals(driver) && deniesEntry(player, from, to)) {
                player.leaveVehicle();
                guard.teleport(player, from);
            }
        }
    }

    private static Entity root(Entity rider) {
        Entity root = rider;
        while (root.getVehicle() != null) {
            root = root.getVehicle();
        }
        return root;
    }

    static boolean isSameBlock(Location a, Location b) {
        return a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ();
    }

    // ———————————————————————— 上线和重生 ————————————————————————

    @EventHandler(priority = EventPriority.MONITOR)
    void onJoin(PlayerJoinEvent event) {
        leaveOnceAlive(event.getPlayer(), 1);
    }

    /// Folia 不触发重生事件，所以从死亡开始等到活过来。
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onDeath(PlayerDeathEvent event) {
        leaveOnceAlive(event.getPlayer(), RESPAWN_CHECK_TICKS);
    }

    private void leaveOnceAlive(Player player, int ticks) {
        guard.platform().schedulers().entityLater(player, ticks, () -> {
            if (player.isDead()) {
                leaveOnceAlive(player, RESPAWN_CHECK_TICKS);
            } else {
                leaveIfDenied(player);
            }
        });
    }

    /// 下线之后领地才禁止进入，或者床在别人的领地里。在线时权限被收回的不管，可以自己走出去。
    private void leaveIfDenied(Player player) {
        Location at = player.getLocation();
        Domain domain = domainAt(at);
        if (domain != null && guard.denies(player, at, enter)) {
            wayOut.lead(player, at, domain);
        }
    }

    /// 只在跨进另一块领地时检查；已经在里面的玩家（例如权限刚被收回）可以自由离开。
    private boolean deniesEntry(Player player, Location from, Location to) {
        DomainSnapshot snapshot = guard.platform().snapshot();
        Domain target = snapshot.at(to.getWorld().getUID(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
        return target != null && guard.deniesEntry(snapshot, player, from, to, target, enter);
    }

    private @Nullable Domain domainAt(Location at) {
        return guard.platform().snapshot().at(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    private void arrived(Player player, Location to) {
        PlayerSession session = guard.platform().sessions().find(player.getUniqueId());
        if (session != null) {
            guard.platform().greeter().arrived(player, session, to);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onGlide(EntityToggleGlideEvent event) {
        if (event.isGliding() && event.getEntity() instanceof Player player
                && guard.denies(player, player.getLocation(), elytra)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onLunge(EntityLungeEvent event) {
        if (event.getEntity() instanceof Player player && guard.denies(player, player.getLocation(), lunge)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onRiptide(PlayerRiptideEvent event) {
        if (guard.denies(event.getPlayer(), event.getPlayer().getLocation(), riptide)) {
            event.setCancelled(true);
        }
    }

    // ———————————————————————— 传送 ————————————————————————

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPortal(PlayerPortalEvent event) {
        Location to = event.getTo();
        if (to != null && (guard.denies(event.getPlayer(), to, portal) || deniesEntry(event.getPlayer(), event.getFrom(), to))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        Location to = event.getTo();
        var protection = guard.platform().settings().advanced().protection();
        boolean denied = switch (event.getCause()) {
            // 管理员的传送命令、旁观和下床等位置修正不拦截。下船的位置可能在边界里面，所以要检查。
            case COMMAND -> protection.checkCommandTeleport()
                    && (guard.denies(player, to, teleport) || deniesEntry(player, event.getFrom(), to));
            case PLUGIN -> protection.checkPluginTeleport() && !guard.internalTeleport(player, to) && guard.denies(player, to, teleport)
                    || deniesEntry(player, event.getFrom(), to);
            case NETHER_PORTAL, END_PORTAL, END_GATEWAY -> guard.denies(player, to, portal) || deniesEntry(player, event.getFrom(), to);
            case SPECTATE, EXIT_BED, UNKNOWN -> false;
            case ENDER_PEARL -> guard.denies(player, to, pearl) || deniesEntry(player, event.getFrom(), to);
            case CONSUMABLE_EFFECT -> guard.denies(player, to, chorus) || deniesEntry(player, event.getFrom(), to);
            default -> deniesEntry(player, event.getFrom(), to);
        };
        if (denied) {
            event.setCancelled(true);
        } else {
            arrived(player, to);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPearlLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof EnderPearl thrown && thrown.getShooter() instanceof Player player
                && guard.denies(player, event.getLocation(), pearl)) {
            event.setCancelled(true);
        }
    }

    /// Folia 上末影珍珠传送不一定触发传送事件，所以在珍珠落地时就检查。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPearlHit(ProjectileHitEvent event) {
        if (event.getEntity() instanceof EnderPearl thrown) {
            UUID thrower = Culprit.resolve(thrown);
            Location to = thrown.getLocation();
            Location from = thrown.getOrigin();
            DomainSnapshot snapshot = guard.platform().snapshot();
            Domain target = snapshot.at(to.getWorld().getUID(), to.getBlockX(), to.getBlockY(), to.getBlockZ());
            if (thrower != null && (guard.denies(thrower, to, pearl) || (from == null || from.getWorld() == null
                    ? guard.denies(thrower, to, enter) : target != null && guard.deniesEntry(snapshot, thrower, from, to, target, enter)))) {
                event.setCancelled(true);
                thrown.remove();
            }
        }
    }

    /// Folia 上吃紫颂果不触发传送事件，也无法预知落点：附近有不允许的领地时不让吃。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onConsume(PlayerItemConsumeEvent event) {
        if (!Passage.FOLIA || event.getItem().getType() != Material.CHORUS_FRUIT) {
            return;
        }
        Player player = event.getPlayer();
        Location at = player.getLocation();
        int x = at.getBlockX();
        int y = at.getBlockY();
        int z = at.getBlockZ();
        DomainSnapshot snapshot = guard.platform().snapshot();
        Cuboid range = new Cuboid(x - CHORUS_RANGE, y - CHORUS_RANGE, z - CHORUS_RANGE,
                x + CHORUS_RANGE, y + CHORUS_RANGE, z + CHORUS_RANGE);
        for (Domain domain : snapshot.intersecting(at.getWorld().getUID(), range)) {
            Cuboid overlap = DomainSnapshot.indexBounds(domain.shape(), domain.bounds()).intersection(range);
            Location inside = overlap == null ? null : inside(snapshot, domain, overlap, at.getWorld());
            if (inside != null && (guard.denies(player, inside, chorus) || deniesEntry(player, at, inside))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /// 范围里直接属于这块领地的一格；全都属于它的子领地时为空，子领地会单独判定。
    private static @Nullable Location inside(DomainSnapshot snapshot, Domain domain, Cuboid range, World world) {
        for (int x = range.minX(); x <= range.maxX(); x++) {
            for (int z = range.minZ(); z <= range.maxZ(); z++) {
                for (int y = range.minY(); y <= range.maxY(); y++) {
                    if (domain.equals(snapshot.at(world.getUID(), x, y, z))) {
                        return new Location(world, x, y, z);
                    }
                }
            }
        }
        return null;
    }
}
