package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainPlayers;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

record PlayerActions(YiyunDomainPlatform platform) implements DomainPlayers {
    private <T> CompletionStage<T> run(UUID id, T offline, Function<Player, T> operation) {
        var result = new CompletableFuture<T>();
        try {
            Player player = Bukkit.getPlayer(id);
            if (player == null) { return CompletableFuture.completedStage(offline); }
            platform.schedulers().entity(player, () -> {
                try {
                    result.complete(operation.apply(player));
                } catch (RuntimeException failure) {
                    result.completeExceptionally(failure);
                }
            }, () -> result.complete(offline));
        } catch (RuntimeException failure) {
            result.completeExceptionally(failure);
        }
        return result.minimalCompletionStage();
    }

    @Override
    public CompletionStage<Optional<Selection>> selection(UUID player) {
        return run(player, Optional.empty(), online -> Optional.ofNullable(platform.editor().selection(online)));
    }

    @Override
    public CompletionStage<Status> select(UUID player, UUID world, Cuboid bounds) {
        return run(player, Status.OFFLINE, online -> {
            if (!online.getWorld().getUID().equals(world)) { return Status.WRONG_WORLD; }
            if (!platform.service().rules().safe(bounds, 0)) { return Status.OUT_OF_RANGE; }
            return platform.editor().select(online, bounds) ? Status.STARTED : Status.DENIED;
        });
    }

    @Override
    public CompletionStage<Status> cancelSelection(UUID player) {
        return run(player, Status.OFFLINE, online -> {
            if (platform.sessions().of(online).editor().active() == null) { return Status.NOT_FOUND; }
            platform.editor().cancel(online);
            return Status.STARTED;
        });
    }

    @Override
    public CompletionStage<Status> showBorders(UUID player, List<DomainId> domains) {
        var ids = List.copyOf(domains);
        return run(player, Status.OFFLINE, online -> {
            var snapshot = platform.snapshot();
            for (DomainId id : ids) {
                var domain = snapshot.domain(id);
                if (domain == null || !domain.state().isInWorld()) { return Status.NOT_FOUND; }
                if (!snapshot.isLocal(domain)) { return Status.NOT_LOCAL; }
                if (!platform.borders().isInReach(online, domain)) { return Status.OUT_OF_RANGE; }
            }
            platform.borders().show(platform.sessions().of(online), ids);
            return Status.STARTED;
        });
    }

    @Override
    public CompletionStage<Status> hideBorders(UUID player) { return showBorders(player, List.of()); }

    @Override
    public CompletionStage<Status> teleport(UUID player, DomainId id) {
        return run(player, Status.OFFLINE, online -> {
            var domain = platform.snapshot().domain(id);
            if (domain == null) { return Status.NOT_FOUND; }
            return platform.teleports().begin(online, domain, cn.chlchun.yiyundomain.core.network.Ticket.Action.NONE)
                    ? Status.STARTED : Status.DENIED;
        });
    }
}
