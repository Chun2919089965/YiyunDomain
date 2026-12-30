/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.presence;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.DomainOperations.TeleportResult;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.paper.event.DomainTeleportingEvent;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.network.Ticket;
import cn.chlchun.yiyundomain.core.permission.Decision;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.Tier;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 传送到领地：冷却、等待、移动取消、费用、安全落点。
public final class Teleports {

    private static final FlagKey FLAG = FlagKey.builtin("movement.teleport");
    /// 站上去会受伤的地面。
    private static final Set<Material> HOT = Set.of(Material.MAGMA_BLOCK, Material.CACTUS, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
            Material.POINTED_DRIPSTONE);
    /// 身体碰到会受伤、会陷进去或者会被传走的。
    private static final Set<Material> HARMFUL = Set.of(Material.FIRE, Material.SOUL_FIRE, Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE,
            Material.POWDER_SNOW, Material.COBWEB, Material.NETHER_PORTAL, Material.END_PORTAL, Material.END_GATEWAY);

    private final YiyunDomainPlatform platform;

    public Teleports(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    /// 能不能传送过去；不能时返回原因。
    private @Nullable Component denial(DomainSnapshot snapshot, Player online, boolean bypass, Domain domain) {
        // 其他服的世界这里没有加载，由那台服自己检查。
        if (!domain.state().isInWorld() || !platform.network().isRemote(domain)
                && platform.plugin().getServer().getWorld(domain.world()) == null) {
            return text("tp.unavailable", arg("domain", Texts.domain(domain)));
        }
        if (bypass) {
            return null;
        }
        if (!online.hasPermission(Permissions.TELEPORT)) { return text("ui.need.permission"); }
        UUID player = online.getUniqueId();
        // 冻结期间只有主人自己可以传送过来。
        if (domain.state() == DomainState.FROZEN && Role.of(snapshot, domain, player) != Role.OWNER) {
            return text("tp.frozen", arg("domain", Texts.domain(domain)));
        }
        // 出租、出售中的领地可以传送过去看，不受访客权限限制。
        DomainRecord record = Objects.requireNonNull(snapshot.record(domain.id()));
        boolean open = record.offeredTo(player, java.time.Instant.now());
        Decision decision = snapshot.explainPrivilege(domain, player, FLAG);
        return open && decision.reason() != Decision.Reason.FORCED || decision.allowed() ? null : text("denied.teleport", arg("domain", Texts.domain(domain)));
    }

    public void start(Player player, Domain domain) {
        start(player, domain, Ticket.Action.NONE);
    }

    public Money cost(Player player, Domain domain) {
        boolean remote = platform.network().isRemote(domain);
        return cost(player, platform.tier(player), remote, remote && Permissions.administers(platform, player, domain));
    }

    private Money cost(Player player, Tier tier, boolean remote, boolean bypass) {
        return (remote ? bypass : platform.sessions().actor(player).skips("economy"))
                || !platform.economyAvailable() && !platform.settings().economy().denyUnpaidTeleport() ? Money.ZERO
                : platform.settings().economy().resolver().profile(tier).teleportCost();
    }

    /// 在玩家线程上调用。
    ///
    /// @param action 跨服到达之后做什么；领地在本服时不使用
    public void start(Player player, Domain domain, Ticket.Action action) {
        begin(player, domain, action);
    }

    public boolean begin(Player player, Domain domain, Ticket.Action action) {
        PlayerSession session = platform.sessions().of(player);
        boolean remote = platform.network().isRemote(domain);
        boolean cancellable = DomainTeleportingEvent.getHandlerList().getRegisteredListeners().length > 0;
        UUID operation = remote || cancellable || platform.extensions().events().observesTeleports() ? UuidV7.next() : null;
        boolean bypass = remote ? Permissions.administers(platform, player, domain) : platform.sessions().skips(player.getUniqueId(), "movement", domain.world(), domain);
        var snapshot = platform.snapshot();
        Domain current = snapshot.domain(domain.id());
        Component denial = current == null || current.version() != domain.version() ? text("failure.not_found")
                : denial(snapshot, player, bypass, current);
        if (denial != null) {
            platform.messages().fail(player, denial);
            result(operation, player, domain, TeleportResult.DENIED);
            return false;
        }
        Tier tier = platform.tier(player);
        Tier.TeleportRule rule = tier.teleport();
        if (!bypass && !rule.enabled()) {
            platform.messages().fail(player, text("teleport.profile_disabled"));
            result(operation, player, domain, TeleportResult.DENIED);
            return false;
        }
        long wait = bypass ? 0 : session.remaining("teleport", rule.cooldownSeconds() * 1000L);
        if (wait > 0) {
            platform.messages().send(player, "tp.cooldown", arg("seconds", (wait + 999) / 1000));
            result(operation, player, domain, TeleportResult.DENIED);
            return false;
        }
        Money cost = cost(player, tier, remote, bypass);
        List<Failure> funds = platform.service().checkFunds(player.getUniqueId(), cost);
        if (!funds.isEmpty()) {
            platform.messages().fail(player, platform.failures(funds));
            result(operation, player, domain, TeleportResult.PAYMENT_FAILED);
            return false;
        }
        if (cancellable && !new DomainTeleportingEvent(player, domain, Objects.requireNonNull(operation)).callEvent()) {
            result(operation, player, domain, TeleportResult.CANCELLED);
            return false;
        }
        int ticks = bypass ? 0 : rule.warmupSeconds() * 20;
        int ticket = session.nextTeleport();
        if (ticks == 0) {
            depart(player, domain, action, bypass, cost, operation, ticket);
            return true;
        }
        Location origin = player.getLocation();
        platform.messages().actionBar(player, text("tp.warmup", arg("seconds", rule.warmupSeconds())));
        countdown(player, session, ticket, origin, ticks, () -> depart(player, domain, action, false, cost, operation, ticket),
                reason -> result(operation, player, domain, reason));
        return true;
    }

    private void result(@Nullable UUID operation, Player player, Domain domain, TeleportResult result) {
        if (operation != null) {
            platform.extensions().events().teleport(operation, player.getUniqueId(), domain.id(),
                    platform.network().self().value(), domain.serverId(), result);
        }
    }

    private void countdown(Player player, PlayerSession session, int ticket, Location origin, int ticks, Runnable arrive,
                           Consumer<TeleportResult> failed) {
        platform.schedulers().entityLater(player, 5, () -> {
            if (session.teleport() != ticket) {
                failed.accept(TeleportResult.SUPERSEDED);
                return;
            }
            Location now = player.getLocation();
            if (!now.getWorld().equals(origin.getWorld()) || now.distanceSquared(origin) > 0.25) {
                session.nextTeleport();
                platform.messages().actionBar(player, text("tp.moved"));
                failed.accept(TeleportResult.MOVED);
                return;
            }
            int left = ticks - 5;
            if (left <= 0) {
                arrive.run();
            } else {
                if (left % 20 == 0) {
                    platform.messages().actionBar(player, text("tp.warmup", arg("seconds", left / 20)));
                }
                countdown(player, session, ticket, origin, left, arrive, failed);
            }
        }, () -> failed.accept(TeleportResult.OFFLINE));
    }

    public boolean stillAllowed(Player player, Domain original, boolean bypass, boolean crossing) {
        DomainSnapshot snapshot = platform.snapshot();
        Domain current = snapshot.domain(original.id());
        if (current == null || current.version() != original.version() || !current.server().equals(original.server())) { return false; }
        if (bypass && !(crossing ? Permissions.administers(platform, player, current)
                : platform.sessions().skips(player.getUniqueId(), "movement", current.world(), current))) { return false; }
        return denial(snapshot, player, bypass, current) == null;
    }

    public boolean validDeparture(Player player, Domain domain, boolean bypass, Money cost, int ticket) {
        if (platform.sessions().of(player).teleport() != ticket || !stillAllowed(player, domain, bypass, platform.network().isRemote(domain))) {
            return false;
        }
        if (bypass && platform.network().isRemote(domain)) { return true; }
        if (platform.sessions().actor(player).skips("economy")) { return cost.isZero(); }
        Tier tier = platform.tier(player);
        Money current = platform.economyAvailable() || platform.settings().economy().denyUnpaidTeleport() ? platform.settings().economy().resolver().profile(tier).teleportCost() : Money.ZERO;
        return (bypass || tier.teleport().enabled()) && current.equals(cost);
    }

    private void depart(Player player, Domain domain, Ticket.Action action, boolean bypass, Money cost, @Nullable UUID operation, int ticket) {
        if (!validDeparture(player, domain, bypass, cost, ticket)) {
            platform.messages().fail(player, text("denied.teleport", arg("domain", Texts.domain(domain))));
            result(operation, player, domain, TeleportResult.DENIED);
            return;
        }
        if (platform.network().isRemote(domain)) {
            platform.sessions().of(player).tryUse("teleport", 0);
            platform.network().crossings().depart(player, domain, action, bypass, cost, Objects.requireNonNull(operation), ticket);
        } else {
            find(player, domain, to -> go(player, domain, to, cost, operation, bypass, ticket), reason -> result(operation, player, domain, reason));
        }
    }

    /// 从其他服过来的玩家：费用已经在出发的服务器收过。
    public void arrive(Player player, Domain domain, Ticket ticket, Consumer<TeleportResult> done) {
        var session = platform.sessions().of(player);
        int transfer = session.nextTeleport();
        find(player, domain, to -> {
            if (session.teleport() != transfer) { done.accept(TeleportResult.SUPERSEDED); }
            else if (!ticket.expiresAt().isAfter(java.time.Instant.now())) { done.accept(TeleportResult.TIMED_OUT); }
            else if (!stillAllowed(player, domain, ticket.bypass(), true)) { done.accept(TeleportResult.DENIED); }
            else { move(player, to, done); }
        }, done);
    }

    private void move(Player player, Location to, Consumer<TeleportResult> done) {
        CompletableFuture<Boolean> movement;
        try {
            movement = platform.guard().teleport(player, to);
        } catch (RuntimeException failure) {
            platform.plugin().getSLF4JLogger().error("发起领地传送失败", failure);
            done.accept(TeleportResult.FAILED);
            return;
        }
        movement.whenComplete((success, failure) -> {
            if (failure != null) {
                platform.plugin().getSLF4JLogger().error("执行领地传送失败", failure);
            }
            done.accept(Boolean.TRUE.equals(success) ? TeleportResult.ARRIVED : TeleportResult.FAILED);
        });
    }

    /// 主人设置的传送点；没有设置或世界没有加载时为空。
    public static @Nullable Location saved(Domain domain) {
        Position saved = domain.teleport();
        World world = Bukkit.getWorld(domain.world());
        return saved == null || world == null ? null
                : new Location(world, saved.x(), saved.y(), saved.z(), saved.yaw(), saved.pitch());
    }

    /// 找到落点后继续；找不到时告诉玩家。
    private void find(Player player, Domain domain, Consumer<Location> found, Consumer<TeleportResult> failed) {
        World world = platform.plugin().getServer().getWorld(domain.world());
        if (world == null) {
            platform.messages().fail(player, text("tp.unavailable", arg("domain", Texts.domain(domain))));
            failed.accept(TeleportResult.UNAVAILABLE);
            return;
        }
        Location saved = saved(domain);
        if (saved != null) {
            found.accept(saved);
            return;
        }
        // 没有设置传送点：先异步加载中心的区块，再在那个区域的线程上找安全落点。
        Cuboid bounds = domain.shape().regions().getFirst().bounds();
        Location center = new Location(world, Math.floorDiv(bounds.minX() + bounds.maxX(), 2) + 0.5, bounds.maxY(),
                Math.floorDiv(bounds.minZ() + bounds.maxZ(), 2) + 0.5);
        world.getChunkAtAsync(center).whenComplete((chunk, failure) -> {
            if (failure != null || chunk == null) {
                failed.accept(TeleportResult.UNAVAILABLE);
                platform.schedulers().entity(player, () -> platform.messages().send(player, "tp.failed", arg("domain", Texts.domain(domain))));
                return;
            }
            platform.schedulers().region(center, () -> {
                Location safe = safeSpot(center, bounds);
                if (safe == null) {
                    failed.accept(TeleportResult.UNSAFE);
                    platform.schedulers().entity(player, () -> platform.messages().send(player, "tp.unsafe", arg("domain", Texts.domain(domain))));
                } else {
                    platform.schedulers().entity(player, () -> found.accept(safe), () -> failed.accept(TeleportResult.OFFLINE));
                }
            });
        });
    }

    private void go(Player player, Domain domain, Location to, Money cost, @Nullable UUID operation, boolean bypass, int ticket) {
        if (!validDeparture(player, domain, bypass, cost, ticket)) {
            result(operation, player, domain, TeleportResult.DENIED);
            platform.messages().fail(player, text("denied.teleport", arg("domain", Texts.domain(domain))));
            return;
        }
        UUID playerId = player.getUniqueId();
        String name = player.getName();
        Runnable refund = () -> {
            if (!cost.isZero()) {
                platform.service().refund(playerId, name, domain.id(), "teleport", cost);
            }
        };
        platform.service().charge(playerId, name, domain.id(), "teleport", cost).whenComplete((paid, failure) -> {
            if (failure != null || !paid.isOk()) {
                result(operation, player, domain, TeleportResult.PAYMENT_FAILED);
                if (failure != null) {
                    platform.plugin().getSLF4JLogger().error("领地传送扣款失败: {}", playerId, failure);
                    platform.schedulers().entity(player, () -> platform.messages().send(player, "tp.failed"));
                } else {
                    platform.schedulers().entity(player, () -> platform.messages().fail(player, platform.failures(paid.error())));
                }
                return;
            }
            Consumer<TeleportResult> complete = outcome -> {
                boolean success = outcome == TeleportResult.ARRIVED;
                if (!success) {
                    refund.run();
                }
                result(operation, player, domain, outcome);
                platform.schedulers().entity(player, () -> {
                    if (success) {
                        platform.sessions().of(player).tryUse("teleport", 0);
                    }
                    platform.messages().send(player, success ? "tp.done" : "tp.failed", arg("domain", Texts.domain(domain)));
                });
            };
            platform.schedulers().entity(player, () -> {
                if (platform.sessions().of(player).teleport() != ticket) { complete.accept(TeleportResult.SUPERSEDED); }
                else if (!validDeparture(player, domain, bypass, cost, ticket)) { complete.accept(TeleportResult.DENIED); }
                else { move(player, to, complete); }
            }, () -> {
                refund.run();
                result(operation, player, domain, TeleportResult.OFFLINE);
            });
        });
    }

    /// 在中心所在的区块里找最近的、能站人的位置：先看地表，都不能站时水面也可以，不会找到地下的矿洞里。
    /// 整块领地都在地下（或者在下界）时，才在领地的范围里从上往下找。
    private static @Nullable Location safeSpot(Location center, Cuboid bounds) {
        World world = center.getWorld();
        int chunkX = center.getBlockX() & ~15;
        int chunkZ = center.getBlockZ() & ~15;
        List<int[]> columns = new ArrayList<>(256);
        for (int x = Math.max(chunkX, bounds.minX()); x <= Math.min(chunkX + 15, bounds.maxX()); x++) {
            for (int z = Math.max(chunkZ, bounds.minZ()); z <= Math.min(chunkZ + 15, bounds.maxZ()); z++) {
                columns.add(new int[] {x, z});
            }
        }
        columns.sort(Comparator.comparingInt(column -> Math.abs(column[0] - center.getBlockX())
                + Math.abs(column[1] - center.getBlockZ())));
        // 下界的顶层是基岩，不能站到上面去。
        int top = Math.min(bounds.maxY(), world.hasCeiling() ? world.getLogicalHeight() - 2 : world.getMaxHeight() - 2);
        int bottom = Math.max(bounds.minY(), world.getMinHeight() + 1);
        boolean open = false;
        Block water = null;
        for (int[] column : columns) {
            int surface = world.getHighestBlockYAt(column[0], column[1], HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
            if (surface < bottom || surface > top) {
                continue;
            }
            open = true;
            Block feet = world.getBlockAt(column[0], surface, column[1]);
            if (isSafe(feet)) {
                return standing(feet);
            }
            water = water == null && isWaterSurface(feet) ? feet : water;
        }
        if (open) {
            return water == null ? null : standing(water);
        }
        for (int[] column : columns) {
            for (int y = top; y >= bottom; y--) {
                Block feet = world.getBlockAt(column[0], y, column[1]);
                if (isSafe(feet)) {
                    return standing(feet);
                }
            }
        }
        return null;
    }

    private static Location standing(Block feet) {
        return feet.getLocation().add(0.5, 0, 0.5);
    }

    /// 能不能站在这一格：脚下是实心方块，身体所在的两格没有阻挡也没有液体。在方块所在的线程上调用。
    public static boolean isSafe(Block feet) {
        Block ground = feet.getRelative(0, -1, 0);
        return ground.isSolid() && !HOT.contains(ground.getType()) && isFree(feet) && isFree(feet.getRelative(0, 1, 0));
    }

    /// 正好浮在水面上：掉进水里不会受伤。
    public static boolean isWaterSurface(Block feet) {
        return isFree(feet) && isFree(feet.getRelative(0, 1, 0)) && feet.getRelative(0, -1, 0).getType() == Material.WATER;
    }

    private static boolean isFree(Block block) {
        return block.isPassable() && !block.isLiquid() && !HARMFUL.contains(block.getType());
    }
}
