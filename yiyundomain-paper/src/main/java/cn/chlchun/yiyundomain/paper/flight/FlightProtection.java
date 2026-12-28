package cn.chlchun.yiyundomain.paper.flight;

import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.AdvancedConfig.Landing;
import cn.chlchun.yiyundomain.paper.presence.Teleports;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

final class FlightProtection {
    record Fall(UUID world, long deadline, Landing mode) {
        boolean valid(UUID current, long now) { return world.equals(current) && now - deadline < 0; }
    }

    private final YiyunDomainPlatform platform;

    FlightProtection(YiyunDomainPlatform platform) { this.platform = platform; }

    boolean start(Player player, FlightSession session, boolean denied) {
        var config = platform.settings().advanced().flight().safety();
        Landing mode = denied ? config.denied() : config.grantRevoked();
        if (mode == Landing.NONE || grounded(player) || interrupted(player)) { return false; }
        if (valid(player, session)) { return false; }
        Fall fall = new Fall(player.getWorld().getUID(), System.nanoTime() + TimeUnit.SECONDS.toNanos(config.maxDurationSeconds()), mode);
        session.fall = fall;
        if (mode == Landing.SAFE_LANDING) {
            platform.schedulers().entity(player, () -> {
                if (session.fall == fall && valid(player, session) && !grounded(player)) { land(player); }
            });
        }
        return true;
    }

    private static boolean grounded(Entity entity) { return entity.isOnGround(); }

    private static boolean interrupted(Player player) {
        return player.isDead() || player.isFlying() || player.isGliding() || player.isInsideVehicle() || player.isInWater()
                || player.isRiptiding() || player.isClimbing() || !FlightManager.survival(player);
    }

    static boolean valid(Player player, FlightSession session) {
        Fall fall = session.fall;
        return fall != null && fall.valid(player.getWorld().getUID(), System.nanoTime()) && !interrupted(player);
    }

    static void tick(Player player, FlightSession session) {
        Fall fall = session.fall;
        if (fall == null) { return; }
        if (grounded(player) || !valid(player, session)) {
            session.fall = null;
        } else if (fall.mode() == Landing.SLOW_FALLING) {
            var velocity = player.getVelocity();
            if (velocity.getY() < -0.22) { player.setVelocity(velocity.setY(-0.22)); }
        }
    }

    private void land(Player player) {
        Location at = player.getLocation();
        World world = at.getWorld();
        int top = Math.min(at.getBlockY(), world.getMaxHeight() - 2);
        int bottom = Math.max(world.getMinHeight() + 1, top - 512);
        for (int level = top; level >= bottom; level--) {
            Block feet = world.getBlockAt(at.getBlockX(), level, at.getBlockZ());
            if (!feet.isPassable() || feet.isLiquid()) { return; }
            if (!Teleports.isSafe(feet)) { continue; }
            Location to = feet.getLocation().add(0.5, 0, 0.5);
            to.setDirection(at.getDirection());
            if (!platform.guard().denies(player, to, platform.guard().id("movement.enter"))
                    && !platform.guard().denies(player, to, platform.guard().id("movement.teleport"))) {
                platform.guard().teleport(player, to);
            }
            return;
        }
    }
}
