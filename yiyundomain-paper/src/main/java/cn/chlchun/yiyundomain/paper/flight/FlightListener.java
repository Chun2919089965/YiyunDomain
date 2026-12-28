package cn.chlchun.yiyundomain.paper.flight;

import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;

public final class FlightListener implements Listener {
    private final YiyunDomainPlatform platform;
    private final FlightManager manager;
    private final int fly;

    public FlightListener(YiyunDomainPlatform platform) {
        this.platform = platform;
        manager = platform.flight();
        fly = platform.guard().id("movement.fly");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || !event.hasChangedBlock()) { return; }
        Player player = event.getPlayer();
        PlayerSession session = platform.sessions().find(player.getUniqueId());
        if (session != null) { manager.moved(player, session, event.getTo()); }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void toggle(PlayerToggleFlightEvent event) {
        Player player = event.getPlayer();
        if (!event.isFlying() || !FlightManager.survival(player) || !platform.settings().advanced().protection().isEnabled("movement")) { return; }
        if (platform.guard().deniesFlight(player, fly)) {
            event.setCancelled(true);
            PlayerSession session = platform.sessions().find(player.getUniqueId());
            if (session != null) {
                manager.denied(player, session, false);
                manager.queue(session);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void started(PlayerToggleFlightEvent event) {
        if (event.isFlying()) { clear(event.getPlayer()); }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void glide(EntityToggleGlideEvent event) {
        if (event.isGliding() && event.getEntity() instanceof Player player) { clear(player); }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void fall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player player)) { return; }
        PlayerSession session = platform.sessions().find(player.getUniqueId());
        if (session == null) { return; }
        if (FlightProtection.valid(player, session.flight())) { event.setCancelled(true); }
        session.flight().fall = null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) { reset(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void world(PlayerChangedWorldEvent event) { reset(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void mode(PlayerGameModeChangeEvent event) { reset(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void respawn(PlayerRespawnEvent event) { reset(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        PlayerSession session = platform.sessions().find(event.getPlayer().getUniqueId());
        if (session != null) { manager.release(event.getPlayer(), session, false); }
    }

    private void clear(Player player) {
        PlayerSession session = platform.sessions().find(player.getUniqueId());
        if (session != null) { session.flight().fall = null; }
    }

    private void reset(Player player) {
        clear(player);
        manager.refresh(player.getUniqueId());
    }
}
