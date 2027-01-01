package cn.chlchun.yiyundomain.paper.protection;

import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Mob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.FireworkExplodeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

final class SulfurCubes implements Listener {
    private final Guard guard;
    private final int tnt;
    private final int firework;
    private final int ignite;
    private final ThreadLocal<@Nullable Firework> exploding = new ThreadLocal<>();

    private SulfurCubes(Guard guard) {
        this.guard = guard;
        tnt = guard.id("explosion.tnt");
        firework = guard.id("explosion.firework");
        ignite = guard.id("build.ignite");
    }

    static void register(Plugin plugin, Guard guard) {
        if (Material.getMaterial("SULFUR_CUBE_BUCKET") == null) { return; }
        var listener = new SulfurCubes(guard);
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        NewerEvents.onEntityIgnite(plugin, listener, listener::deniesIgnition);
    }

    static boolean isCube(Entity entity) {
        return entity.getType().name().equals("SULFUR_CUBE");
    }

    static boolean carriesTnt(Entity entity) {
        return entity instanceof Mob mob && isCube(mob)
                && mob.getEquipment().getItem(EquipmentSlot.BODY).getType() == Material.TNT;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onFirework(FireworkExplodeEvent event) {
        exploding.set(event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onRemove(EntityRemoveEvent event) {
        if (event.getEntity() instanceof Firework rocket && rocket == exploding.get()) { exploding.remove(); }
    }

    private boolean deniesIgnition(Entity target) {
        if (!isCube(target)) { return false; }
        if (guard.deniesEnvironment(target.getLocation(), tnt)) { return true; }
        Firework rocket = exploding.get();
        if (rocket == null || rocket.getWorld() != target.getWorld()
                || rocket.getLocation().distanceSquared(target.getLocation()) > 25) { return false; }
        return guard.deniesEnvironment(target.getLocation(), firework) || deniesShooter(rocket, target);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onArrow(ProjectileHitEvent event) {
        if (event.getEntity() instanceof AbstractArrow arrow && event.getHitEntity() instanceof Mob target
                && carriesTnt(target) && arrow.getFireTicks() > 0 && deniesShooter(arrow, target)) {
            event.setCancelled(true);
        }
    }

    private boolean deniesShooter(Entity projectile, Entity target) {
        UUID player = Culprit.resolve(projectile);
        return player != null && guard.deniesAction(player, target, ignite, "PROJECTILE_IGNITE");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPrime(ExplosionPrimeEvent event) {
        Entity target = event.getEntity();
        if (isCube(target) && guard.deniesEnvironment(target.getLocation(), tnt)) { event.setCancelled(true); }
    }
}
