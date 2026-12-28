package cn.chlchun.yiyundomain.paper.protection;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.AbstractWindCharge;
import org.bukkit.entity.Egg;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Firework;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.LingeringPotionSplashEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.projectiles.BlockProjectileSource;

final class ProjectileModule implements Listener {
    private final Guard guard;
    private final int arrow;
    private final int trident;
    private final int fireball;
    private final int wind;
    private final int potion;
    private final int hook;
    private final int egg;
    private final int snowball;
    private final int firework;
    private final int other;
    private final int crossing;

    ProjectileModule(Guard guard) {
        this.guard = guard;
        arrow = guard.id("projectile.arrow");
        trident = guard.id("projectile.trident");
        fireball = guard.id("projectile.fireball");
        wind = guard.id("projectile.wind_charge");
        potion = guard.id("projectile.potion");
        hook = guard.id("projectile.fishing_hook");
        egg = guard.id("projectile.egg");
        snowball = guard.id("projectile.snowball");
        firework = guard.id("projectile.firework");
        other = guard.id("projectile.other");
        crossing = guard.id("cross.projectile");
    }

    private int flag(Projectile entity) {
        return switch (entity) {
            case Trident _ -> trident;
            case AbstractArrow _ -> arrow;
            case AbstractWindCharge _ -> wind;
            case Fireball _ -> fireball;
            case Firework _ -> firework;
            case FishHook _ -> hook;
            case Egg _ -> egg;
            case Snowball _ -> snowball;
            case ThrownPotion _ -> potion;
            case EnderPearl _ -> -1;
            default -> other;
        };
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onLaunch(ProjectileLaunchEvent event) {
        Projectile projectile = event.getEntity();
        UUID player = Culprit.resolve(projectile);
        if (player == null) {
            return;
        }
        int flag = flag(projectile);
        if (flag >= 0 && guard.denies(player, event.getLocation(), flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSplash(PotionSplashEvent event) {
        if (event.getEntity().getShooter() instanceof BlockProjectileSource dispenser) {
            Guard.Boundary boundary = guard.crossing(dispenser.getBlock());
            for (var victim : event.getAffectedEntities()) {
                if (boundary.denies(victim.getLocation().getBlock(), crossing)) {
                    event.setIntensity(victim, 0);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onLingering(LingeringPotionSplashEvent event) {
        onHit(event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        if (!(projectile.getShooter() instanceof BlockProjectileSource dispenser)) {
            return;
        }
        Location target = event.getHitEntity() == null ? projectile.getLocation() : event.getHitEntity().getLocation();
        if (guard.deniesCrossing(dispenser.getBlock(), event.getHitBlock() == null ? target.getBlock() : event.getHitBlock(), crossing)) {
            event.setCancelled(true);
            projectile.remove();
        }
    }
}
