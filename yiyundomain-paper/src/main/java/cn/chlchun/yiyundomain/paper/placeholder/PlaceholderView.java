package cn.chlchun.yiyundomain.paper.placeholder;

import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Location;
import org.jspecify.annotations.Nullable;

public final class PlaceholderView {
    record Position(UUID world, String name, int east, int height, int south, Locale locale) {
        static Position of(Location location, Locale locale) {
            var world = location.getWorld();
            return new Position(world.getUID(), world.getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ(), locale);
        }
    }

    private record Usage(Object revision, UUID player, UUID world, LimitProfile.CountScope scope, boolean subdomains,
                         DomainRules.Usage value) {
    }

    private volatile @Nullable Position position;
    private volatile @Nullable Usage usage;

    public void update(Location location, Locale locale) {
        Position last = position;
        if (last == null || last.east() != location.getBlockX() || last.height() != location.getBlockY()
                || last.south() != location.getBlockZ() || !last.world().equals(location.getWorld().getUID()) || !last.locale().equals(locale)) {
            position = Position.of(location, locale);
        }
    }

    @Nullable Position position() {
        return position;
    }

    DomainRules.Usage usage(DomainSnapshot snapshot, UUID player, UUID world, LimitProfile limits) {
        Usage last = usage;
        if (last != null && last.revision() == snapshot.revision() && last.player().equals(player) && last.world().equals(world)
                && last.scope() == limits.countScope() && last.subdomains() == limits.countSubdomains()) {
            return last.value();
        }
        var value = DomainRules.usage(snapshot, player, world, limits);
        usage = new Usage(snapshot.revision(), player, world, limits.countScope(), limits.countSubdomains(), value);
        return value;
    }
}
