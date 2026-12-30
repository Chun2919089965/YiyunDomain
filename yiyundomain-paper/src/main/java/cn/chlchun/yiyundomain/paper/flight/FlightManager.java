package cn.chlchun.yiyundomain.paper.flight;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.paper.PaperFlight;
import cn.chlchun.yiyundomain.api.paper.event.PlayerFlightChangeEvent;
import cn.chlchun.yiyundomain.api.paper.event.PlayerFlightChangeEvent.Action;
import cn.chlchun.yiyundomain.core.flight.FlightResolver;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.snapshot.SnapshotQueries;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

public final class FlightManager implements PaperFlight {
    private static final byte OWNED = 1;
    private static final byte INTERRUPTED = 2;
    private final YiyunDomainPlatform platform;
    private final FlightResolver resolver;
    private final FlightProviderRegistry providers;
    private final FlightProtection protection;
    private final NamespacedKey marker;
    private volatile boolean stopping;

    public FlightManager(YiyunDomainPlatform platform) {
        this.platform = platform;
        resolver = new FlightResolver(platform.snapshot());
        marker = new NamespacedKey(platform.plugin(), "temporary_flight");
        providers = new FlightProviderRegistry(this::refreshAll, platform.plugin().getSLF4JLogger());
        protection = new FlightProtection(platform);
    }

    public Registration register(String key, Predicate<Player> provider) {
        return providers.register(key, provider);
    }

    @Override
    public Decision decision(UUID player, UUID world, int east, int height, int south) {
        return SnapshotQueries.flight(platform.snapshot(), player, world, east, height, south);
    }

    @Override
    public State state(Player player) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) { throw new IllegalStateException("请在玩家实体线程查询飞行状态"); }
        return state(player, Objects.requireNonNull(platform.sessions().find(player.getUniqueId()), "玩家不在线").flight());
    }

    private static State state(Player player, FlightSession session) {
        return new State(session.policy, Optional.ofNullable(session.domain), session.managed, player.getAllowFlight(),
                player.isFlying(), session.providers, FlightProtection.valid(player, session));
    }

    @Override
    public void refresh(UUID player) {
        PlayerSession session = platform.sessions().find(player);
        if (session != null) { queue(session); }
    }

    public void refreshAll() {
        if (!stopping) { platform.sessions().forEach(this::queue); }
    }

    public void changed(DomainSnapshot before, DomainSnapshot after, ChangeSet changes) {
        if (stopping || changes.isEmpty()) { return; }
        Set<UUID> worlds = new HashSet<>(changes.worldRules().keySet());
        for (var record : changes.upserts()) {
            Domain current = record.domain();
            Domain previous = before.domain(current.id());
            if (previous == null || previous.shape() != current.shape() || previous.state() != current.state()
                    || !previous.world().equals(current.world())) {
                worlds.add(current.world());
                if (previous != null) { worlds.add(previous.world()); }
            }
        }
        platform.sessions().forEach(session -> {
            FlightSession flight = session.flight();
            DomainId domain = flight.domain;
            if (worlds.contains(flight.world) || domain != null && !after.sameAccess(domain, before)) { queue(session); }
        });
    }

    void queue(PlayerSession session) {
        FlightSession flight = session.flight();
        if (stopping || !flight.queued.compareAndSet(false, true)) { return; }
        Player player = Bukkit.getPlayer(session.player());
        if (player == null) { flight.queued.set(false); return; }
        platform.schedulers().entity(player, () -> {
            flight.queued.set(false);
            if (!stopping && platform.sessions().find(session.player()) == session) { apply(player, session); }
        }, () -> flight.queued.set(false));
    }

    public void tick(Player player, PlayerSession session, int ticks) {
        FlightSession flight = session.flight();
        FlightProtection.tick(player, flight);
        flight.elapsed += ticks;
        if (flight.elapsed >= platform.settings().advanced().flight().verifyInterval() && !flight.queued.get()) {
            apply(player, session);
        }
    }

    static boolean survival(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    boolean active() {
        var settings = platform.settings().advanced().protection();
        return settings.isEnabled("movement") && !settings.observeOnly();
    }

    void moved(Player player, PlayerSession session, Location to) {
        FlightSession flight = session.flight();
        if (flight.queued.get()) { return; }
        UUID world = to.getWorld().getUID();
        Domain at = session.cursor().at(platform.snapshot(), world, to.getBlockX(), to.getBlockY(), to.getBlockZ());
        if (!world.equals(flight.world) || !Objects.equals(at == null ? null : at.id(), flight.domain)
                || flight.policy == Policy.DENY && player.isFlying()) { queue(session); }
    }

    private void apply(Player player, PlayerSession session) {
        FlightSession flight = session.flight();
        flight.elapsed = 0;
        recover(player, flight);
        var snapshot = platform.snapshot();
        Location at = player.getLocation();
        UUID world = at.getWorld().getUID();
        Domain domain = session.cursor().at(snapshot, world, at.getBlockX(), at.getBlockY(), at.getBlockZ());
        flight.world = world;
        flight.domain = domain == null ? null : domain.id();
        Policy previous = flight.policy;
        boolean active = active() && survival(player) && !player.isDead();
        Policy policy = active ? resolver.policy(snapshot, world, domain, session.player(), platform.sessions().skips(session.player(), "movement", world, domain)) : Policy.PASS_THROUGH;
        flight.policy = policy;
        flight.providers = active ? providers.active(player) : Set.of();
        if (!survival(player) || player.isDead()) {
            flight.fall = null;
            flight.interruptedFlight = false;
            mark(player, flight, false);
            return;
        }
        var change = FlightResolver.reconcile(policy, !flight.providers.isEmpty(), flight.managed, external(player, flight),
                player.getAllowFlight(), player.isFlying());
        if (change.stop()) { player.setFlying(false); }
        if (change.enable()) { player.setAllowFlight(true); }
        if (change.disable()) { player.setAllowFlight(false); }
        mark(player, flight, change.manage());
        boolean denied = policy == Policy.DENY;
        boolean protectedFall = (change.stop() || flight.interruptedFlight) && protection.start(player, flight, denied);
        flight.interruptedFlight = false;
        if (previous != policy) { event(player, flight, previous, Action.POLICY_CHANGED); }
        if (change.enable()) { event(player, flight, previous, Action.GRANTED); }
        if (change.disable()) { event(player, flight, previous, Action.REVOKED); }
        if (protectedFall) { event(player, flight, previous, Action.PROTECTED); }
        if (denied && change.stop()) {
            denied(player, session, protectedFall);
        } else if (change.enable() && platform.settings().advanced().flight().messages().granted()) {
            message(player, session, "flight.granted", false);
        } else if (change.disable() && platform.settings().advanced().flight().messages().revoked()) {
            message(player, session, "flight.revoked", protectedFall);
        }
    }

    private boolean external(Player player, FlightSession session) {
        if (!session.managed) { return false; }
        for (String permission : platform.settings().advanced().flight().externalFlightPermissions()) {
            if (player.hasPermission(permission)) { return true; }
        }
        return false;
    }

    private void recover(Player player, FlightSession session) {
        if (session.initialized) { return; }
        session.initialized = true;
        var data = player.getPersistentDataContainer();
        byte saved = data.getOrDefault(marker, PersistentDataType.BYTE, (byte) 0);
        session.managed = saved == OWNED;
        session.interruptedFlight = saved == INTERRUPTED;
        if (session.interruptedFlight) { data.remove(marker); }
    }

    private void mark(Player player, FlightSession session, boolean managed) {
        if (session.managed == managed) { return; }
        session.managed = managed;
        if (managed) { player.getPersistentDataContainer().set(marker, PersistentDataType.BYTE, OWNED); }
        else { player.getPersistentDataContainer().remove(marker); }
    }

    void denied(Player player, PlayerSession session, boolean protectedFall) {
        event(player, session.flight(), session.flight().policy, Action.DENIED);
        if (platform.settings().advanced().flight().messages().denied()) {
            message(player, session, "flight.denied", protectedFall);
        }
    }

    private void message(Player player, PlayerSession session, String key, boolean protectedFall) {
        if (!session.tryUse(key, Math.round(platform.settings().advanced().protection().denyMessageSeconds() * 1000))) { return; }
        Component line = text(key);
        if (protectedFall) { line = line.append(Component.space()).append(text("flight.protected")); }
        platform.messages().actionBar(player, line);
    }

    private static void event(Player player, FlightSession session, Policy previous, Action action) {
        if (PlayerFlightChangeEvent.getHandlerList().getRegisteredListeners().length > 0) {
            new PlayerFlightChangeEvent(player, action, previous, state(player, session)).callEvent();
        }
    }

    public void release(Player player, PlayerSession session, boolean disconnect) {
        FlightSession flight = session.flight();
        recover(player, flight);
        boolean interrupted = flight.interruptedFlight;
        flight.interruptedFlight = false;
        flight.fall = null;
        if (flight.managed && survival(player) && !external(player, flight)) {
            interrupted |= player.isFlying();
            if (player.isFlying()) { player.setFlying(false); }
            player.setAllowFlight(false);
        }
        mark(player, flight, false);
        if (disconnect && interrupted && !player.isDead()) {
            player.getPersistentDataContainer().set(marker, PersistentDataType.BYTE, INTERRUPTED);
        }
        flight.providers = Set.of();
        flight.policy = Policy.PASS_THROUGH;
    }

    public void stop() {
        stopping = true;
        platform.sessions().forEach(session -> {
            Player player = Bukkit.getPlayer(session.player());
            if (player != null && Bukkit.isOwnedByCurrentRegion(player)) { release(player, session, true); }
        });
    }
}
