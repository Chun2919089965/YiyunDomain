/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.DomainPermissions.PvpDenial;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.index.WorldIndex;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Decision;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.Interactions;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import java.util.concurrent.atomic.LongAdder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 所有保护模块共用的判定入口：查询快照、管理员绕过、跨边界规则、拒绝提示和"仅观察"模式都只在这里实现。
///
/// `denies...` 方法返回 `true` 表示应当取消事件。可以在任何区域线程上调用。
public final class Guard {

    private static final long REQUEST_HINT_MILLIS = 60_000;

    private final ConcurrentHashMap<UUID, Location> transfers = new ConcurrentHashMap<>();
    private final YiyunDomainPlatform platform;
    private final LongAdder checks = new LongAdder();
    private final LongAdder denials = new LongAdder();
    /// 上次读取统计时的次数和时刻，用于计算速率。
    private final AccessTrace trace = new AccessTrace();
    public AccessTrace trace() { return trace; }
    private long sampledChecks;
    private long sampledAt = System.nanoTime();

    public Guard(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    /// 内置 flag 的编号。编号在插件运行期间不变，模块可以在构造时取出保存。
    public int id(String flag) {
        return platform.snapshot().flags().requireId(FlagKey.builtin(flag));
    }

    /// 判定次数。
    ///
    /// @param checksPerSecond 从上次读取到现在的平均速率
    public record Statistics(long checks, long denials, double checksPerSecond) {
    }

    public synchronized Statistics statistics() {
        long now = System.nanoTime();
        long total = checks.sum();
        double seconds = Math.max(1, now - sampledAt) / 1e9;
        Statistics statistics = new Statistics(total, denials.sum(), (total - sampledChecks) / seconds);
        sampledChecks = total;
        sampledAt = now;
        return statistics;
    }

    public void verify(Player player, Location location) {
        var protection = platform.settings().advanced().protection();
        if (protection.isEnabled("movement") && player.isGliding() && denies(player, location, id("movement.elytra"))) {
            player.setGliding(false);
        }
        if (protection.isEnabled("interaction") && ContainerAccess.denies(this, player, player.getOpenInventory().getTopInventory())) {
            player.closeInventory();
        }
    }

    public CompletableFuture<Boolean> teleport(Player player, Location to) {
        if (!platform.settings().advanced().protection().checkPluginTeleport()) {
            return player.teleportAsync(to);
        }
        UUID id = player.getUniqueId();
        Location target = to.clone();
        transfers.put(id, target);
        try {
            return player.teleportAsync(to).whenComplete((_, _) -> transfers.remove(id, target));
        } catch (RuntimeException failure) {
            transfers.remove(id, target);
            throw failure;
        }
    }

    boolean internalTeleport(Player player, Location to) {
        Location target = transfers.get(player.getUniqueId());
        return target != null && target.getWorld() == to.getWorld() && target.getBlockX() == to.getBlockX()
                && target.getBlockY() == to.getBlockY() && target.getBlockZ() == to.getBlockZ();
    }

    public Interactions interactions() {
        return platform.settings().interactions();
    }

    public YiyunDomainPlatform platform() {
        return platform;
    }

    // ———————————————————————— 权限类 ————————————————————————

    public boolean denies(Player player, Block block, int flag) {
        return denies(player.getUniqueId(), block.getWorld(), block.getX(), block.getY(), block.getZ(), flag);
    }

    public boolean denies(Player player, Location at, int flag) {
        return denies(player.getUniqueId(), at, flag);
    }

    public boolean deniesFlight(Player player, int flag) {
        Location at = player.getLocation();
        UUID id = player.getUniqueId();
        var snapshot = platform.snapshot();
        return !allows(snapshot, id, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag)
                && enforce(snapshot, id, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag);
    }

    boolean deniesCollision(Player player, Location at, int flag) {
        UUID id = player.getUniqueId();
        var snapshot = platform.snapshot();
        if (allows(snapshot, id, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag)) { return false; }
        PlayerSession session = platform.sessions().find(id);
        if (session != null && Bukkit.isOwnedByCurrentRegion(player) && !session.tryUse("collision-denial", 1000)) {
            denials.increment();
            return !platform.settings().advanced().protection().observeOnly();
        }
        return enforce(snapshot, id, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag);
    }

    public boolean denies(UUID player, Block block, int flag) {
        return denies(player, block.getWorld(), block.getX(), block.getY(), block.getZ(), flag);
    }

    boolean denies(UUID player, Location at, int flag) {
        return denies(player, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag);
    }

    boolean deniesAction(UUID player, Entity target, int flag, String action) {
        Location at = target.getLocation();
        World world = at.getWorld();
        int east = at.getBlockX();
        int height = at.getBlockY();
        int south = at.getBlockZ();
        var snapshot = platform.snapshot();
        if (allows(snapshot, player, world, east, height, south, flag)) { return false; }
        return enforce(snapshot, player, world, east, height, south, flag, PvpDenial.NONE, action + " → " + target.getType().name(), true);
    }

    private boolean denies(UUID player, World world, int x, int y, int z, int flag) {
        var snapshot = platform.snapshot();
        if (allows(snapshot, player, world, x, y, z, flag)) {
            return false;
        }
        return denied(snapshot, player, world, x, y, z, flag);
    }

    boolean deniesCombat(UUID attacker, UUID victim, @Nullable Location origin, Location target, int flag) {
        DomainSnapshot snapshot = platform.snapshot();
        var mode = platform.settings().advanced().protection().pvpMode();
        Location at = target;
        checks.increment();
        PvpDenial denial = combatAt(snapshot, attacker, at, flag, snapshot.pvpAt(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), attacker, victim, mode, flag));
        if (denial == PvpDenial.NONE && origin != null && origin.getWorld() != null) {
            at = origin;
            checks.increment();
            denial = combatAt(snapshot, attacker, at, flag, snapshot.pvpAt(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), attacker, victim, mode, flag));
        }
        if (denial == PvpDenial.NONE) {
            return false;
        }
        if (denial == PvpDenial.ATTACKER) {
            return denied(snapshot, attacker, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag);
        }
        if (!enforce(snapshot, attacker, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag, denial)) {
            return false;
        }
        Player player = Bukkit.getPlayer(attacker);
        if (player != null) {
            platform.schedulers().entity(player, () -> {
                PlayerSession session = platform.sessions().find(attacker);
                if (session != null && session.tryUse("denied:pvp", Math.round(platform.settings().advanced().protection().denyMessageSeconds() * 1000))) {
                    platform.messages().actionBar(player, text("protection.pvp_denied"));
                }
            });
        }
        return true;
    }

    private PvpDenial combatAt(DomainSnapshot snapshot, UUID attacker, Location at, int flag, PvpDenial denial) {
        return permitted(snapshot, attacker, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag, denial == PvpDenial.NONE)
                ? PvpDenial.NONE : denial;
    }

    boolean deniesEntry(DomainSnapshot snapshot, Player player, Location from, Location to, Domain target, int flag) {
        return deniesEntry(snapshot, player.getUniqueId(), from, to, target, flag);
    }

    boolean deniesEntry(DomainSnapshot snapshot, UUID id, Location from, Location to, Domain target, int flag) {
        checks.increment();
        boolean allowed = snapshot.allowsEntry(target, from.getWorld().getUID(), from.getBlockX(), from.getBlockY(), from.getBlockZ(), id, flag);
        return !permitted(snapshot, id, to.getWorld(), to.getBlockX(), to.getBlockY(), to.getBlockZ(), flag, allowed)
                && denied(snapshot, id, to.getWorld(), to.getBlockX(), to.getBlockY(), to.getBlockZ(), flag);
    }

    private boolean denied(DomainSnapshot snapshot, UUID player, World world, int x, int y, int z, int flag) {
        return enforce(snapshot, player, world, x, y, z, flag, PvpDenial.NONE, "", true);
    }

    /// 只判定，不提示也不受"仅观察"影响。
    boolean allows(UUID player, World world, int x, int y, int z, int flag) {
        return allows(platform.snapshot(), player, world, x, y, z, flag);
    }

    private boolean allows(DomainSnapshot snapshot, UUID player, World world, int x, int y, int z, int flag) {
        checks.increment();
        boolean allowed = snapshot.checkPrivilege(world.getUID(), x, y, z, player, flag);
        return permitted(snapshot, player, world, x, y, z, flag, allowed);
    }

    private boolean permitted(DomainSnapshot snapshot, UUID player, World world, int x, int y, int z, int flag, boolean allowed) {
        boolean bypass = !allowed && platform.sessions().bypass(player, snapshot, world.getUID(), x, y, z, flag);
        if (allowed || bypass) { trace.record(snapshot, player, world.getUID(), x, y, z, flag, bypass ? "BYPASS" : "ALLOW"); }
        return allowed || bypass;
    }

    private void notify(DomainSnapshot snapshot, UUID id, World world, int x, int y, int z, int flag, Decision decision) {
        Player player = Bukkit.getPlayer(id);
        if (player == null) {
            return;
        }
        // 玩家可能在另一个区域：提示和冷却都要在玩家自己的线程上处理。
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            showDenial(snapshot, player, world, x, y, z, flag, decision);
        } else {
            platform.schedulers().entity(player, () -> showDenial(snapshot, player, world, x, y, z, flag, decision));
        }
    }

    private void showDenial(DomainSnapshot snapshot, Player player, World world, int x, int y, int z, int flag, Decision decision) {
        PlayerSession session = platform.sessions().find(player.getUniqueId());
        FlagKey key = snapshot.flags().key(flag);
        if (session == null || !session.tryUse("denied:" + key,
                Math.round(platform.settings().advanced().protection().denyMessageSeconds() * 1000))) {
            return;
        }
        Domain at = snapshot.at(world.getUID(), x, y, z);
        if (platform.settings().main().admin().logDenials() && session.tryUse("audit:denied", 1000)) {
            platform.journal().record(player.getUniqueId().toString(), "denied." + key.asString(), at == null ? "wilderness" : at.id().toString());
        }
        Component denied = Texts.denied(platform.titles(), at, key, decision);
        platform.messages().actionBar(player, denied);
        if (at != null && at.world().equals(player.getWorld().getUID())) {
            platform.borders().denied(session, player.getLocation(), at);
        }
        // 动作栏不能点击，隔一段时间在聊天栏给一次可以点的"申请权限"。
        if (at != null && at.state() == DomainState.ACTIVE && !decision.landlordRestricted()
                && session.tryUse("request-hint", REQUEST_HINT_MILLIS)) {
            platform.messages().send(player, denied.append(Component.space()).append(text("button.request")
                    .clickEvent(ClickEvent.runCommand("/yd request permission " + key.asString() + " " + at.name()))));
        }
    }

    // ———————————————————————— 环境类 ————————————————————————

    boolean deniesEnvironment(Block block, int flag) {
        return deniesEnvironment(block.getWorld(), block.getX(), block.getY(), block.getZ(), flag);
    }

    boolean deniesEnvironment(Location at, int flag) {
        return deniesEnvironment(at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), flag);
    }

    private boolean deniesEnvironment(World world, int x, int y, int z, int flag) {
        checks.increment();
        var snapshot = platform.snapshot();
        boolean allowed = snapshot.checkEnvironment(world.getUID(), x, y, z, flag);
        if (allowed) { trace.record(snapshot, null, world.getUID(), x, y, z, flag, "ALLOW"); }
        return !allowed
                && enforce(snapshot, null, world, x, y, z, flag);
    }

    /// 统一的跨边界规则：同一块领地内、同主且未出租的父到子放行，否则看目标位置的环境 flag。
    boolean deniesCrossing(Block from, Block to, int flag) {
        return crossing(from).denies(to, flag);
    }

    Boundary crossing(Block from) {
        return new Boundary(from);
    }

    final class Boundary {
        private final DomainSnapshot snapshot = platform.snapshot();
        private final World world;
        private final DomainSnapshot.Crossing query;

        private Boundary(Block from) {
            world = from.getWorld();
            query = snapshot.new Crossing(world.getUID(), from.getX(), from.getY(), from.getZ());
        }

        boolean denies(Block to, int flag) {
            return flow(to, flag, -1);
        }

        boolean flow(Block to, int crossing, int inside) {
            if (world != to.getWorld()) {
                checks.increment();
                return !snapshot.checkEnvironment(to.getWorld().getUID(), to.getX(), to.getY(), to.getZ(), crossing)
                        && enforce(snapshot, null, to.getWorld(), to.getX(), to.getY(), to.getZ(), crossing);
            }
            int flag = query.select(to.getX(), to.getY(), to.getZ()) ? crossing : inside;
            if (flag < 0) {
                return false;
            }
            checks.increment();
            return !query.environment(flag) && enforce(snapshot, null, to.getWorld(), to.getX(), to.getY(), to.getZ(), flag);
        }

        boolean denies(Block to, UUID player, int flag) {
            if (world != to.getWorld()) {
                checks.increment();
                boolean allowed = snapshot.checkPrivilege(to.getWorld().getUID(), to.getX(), to.getY(), to.getZ(), player, flag);
                return !permitted(snapshot, player, to.getWorld(), to.getX(), to.getY(), to.getZ(), flag, allowed)
                        && denied(snapshot, player, to.getWorld(), to.getX(), to.getY(), to.getZ(), flag);
            }
            if (!query.select(to.getX(), to.getY(), to.getZ())) {
                return false;
            }
            checks.increment();
            return !permitted(snapshot, player, to.getWorld(), to.getX(), to.getY(), to.getZ(), flag, query.privilege(player, flag))
                    && denied(snapshot, player, to.getWorld(), to.getX(), to.getY(), to.getZ(), flag);
        }
    }

    /// 从爆炸等事件的方块列表里移除受保护的方块。
    ///
    /// 不需要先按区块分组：荒野区块由索引在一次哈希探测后排除，相邻方块又大多在同一个区块，只需记住上一个区块的结果。
    void retainAllowed(List<Block> blocks, int flag, int result) {
        if (blocks.isEmpty()) {
            return;
        }
        DomainSnapshot snapshot = platform.snapshot();
        World world = blocks.getFirst().getWorld();
        WorldIndex index = snapshot.index(world.getUID());
        boolean wildernessRules = snapshot.worldRules(world.getUID()).restrictsWilderness();
        long[] lastChunk = {Long.MIN_VALUE};
        boolean[] lastWilderness = {false};
        blocks.removeIf(block -> {
            int x = block.getX();
            int z = block.getZ();
            if (block.getWorld() != world) {
                return deniesEnvironment(block, flag) || deniesEnvironment(block, result);
            }
            long chunk = ((long) (x >> 4) << 32) | ((z >> 4) & 0xFFFFFFFFL);
            if (chunk != lastChunk[0]) {
                lastChunk[0] = chunk;
                lastWilderness[0] = !wildernessRules && index.isWilderness(x >> 4, z >> 4);
            }
            if (lastWilderness[0]) {
                return false;
            }
            checks.increment();
            if (!snapshot.checkEnvironment(world.getUID(), x, block.getY(), z, flag)
                    && enforce(snapshot, null, world, x, block.getY(), z, flag)) {
                return true;
            }
            checks.increment();
            return !snapshot.checkEnvironment(world.getUID(), x, block.getY(), z, result)
                    && enforce(snapshot, null, world, x, block.getY(), z, result);
        });
    }

    /// 实体造成的行为：能归到玩家就检查玩家的权限，否则检查环境 flag。
    boolean deniesCaused(@Nullable Entity cause, Block at, int privilege, int environment) {
        UUID culprit = Culprit.resolve(cause);
        return culprit == null ? deniesEnvironment(at, environment) : denies(culprit, at, privilege);
    }

    /// "仅观察"模式只记录，不拦截。
    private boolean enforce(DomainSnapshot snapshot, @Nullable UUID player, World world, int x, int y, int z, int flag) {
        return enforce(snapshot, player, world, x, y, z, flag, PvpDenial.NONE);
    }

    private boolean enforce(DomainSnapshot snapshot, @Nullable UUID player, World world, int east, int height, int south, int flag, PvpDenial pvp) {
        return enforce(snapshot, player, world, east, height, south, flag, pvp, "", false);
    }

    private boolean enforce(DomainSnapshot snapshot, @Nullable UUID player, World world, int east, int height, int south, int flag, PvpDenial pvp, String action, boolean message) {
        denials.increment();
        trace.record(snapshot, player, world.getUID(), east, height, south, flag, pvp == PvpDenial.NONE ? "DENY" : "PVP_" + pvp);
        boolean observe = platform.settings().advanced().protection().observeOnly();
        PlayerSession session = player == null ? null : platform.sessions().find(player);
        if (session != null) {
            FlagKey key = snapshot.flags().key(flag);
            Domain domain = snapshot.at(world.getUID(), east, height, south);
            String reason;
            if (pvp == PvpDenial.NONE) {
                var decision = snapshot.explainPrivilege(world.getUID(), east, height, south, player, key);
                if (message && !observe) { notify(snapshot, player, world, east, height, south, flag, decision); }
                reason = decision.reason().name() + (decision.sources().isEmpty() ? "" : " · " + String.join("; ", decision.sources()));
            } else { reason = "PVP_" + pvp.name(); }
            session.lastDenial(new PlayerSession.Denial(System.currentTimeMillis(), world.getName(), east, height, south,
                    domain == null ? "-" : domain.name(), key.asString(), reason, observe, action));
        }
        if (!observe) {
            return true;
        }
        String who = player == null ? "环境" : "玩家 " + platform.names().name(player);
        platform.plugin().getSLF4JLogger().info("[仅观察] 本应拦截: {} {} @ {} {} {} {}{}", who,
                snapshot.flags().key(flag), world.getName(), east, height, south, action.isEmpty() ? "" : " · " + action);
        return false;
    }
}
