package example;

import cn.chlchun.yiyundomain.api.AddonPlayerData;
import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.paper.AddonContext;
import java.util.LinkedHashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;

public record PlayerBookmarks(YiyunDomainApi api, AddonContext scope) {
    private static final int SCHEMA = 1;

    private static LinkedHashSet<DomainId> decode(AddonPlayerData.Entry entry) {
        if (entry.schema() > SCHEMA) { throw new IllegalStateException("Unsupported bookmark format"); }
        return entry.value().orElse("").lines().map(DomainId::parse).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public CompletionStage<DomainMaps.Snapshot> visible(UUID player) {
        return scope.playerData().read(player).thenCompose(entry -> api.maps().query().ids(decode(entry)).limit(100).find());
    }

    public CompletionStage<Boolean> add(UUID player, DomainId id) {
        var data = scope.playerData();
        return api.maps().find(id).thenCompose(feature -> feature.isEmpty()
                ? CompletableFuture.completedStage(false) : save(data, player, id, 2));
    }

    private CompletionStage<Boolean> save(AddonPlayerData data, UUID player, DomainId id, int retries) {
        return data.read(player).thenCompose(entry -> {
            var ids = decode(entry);
            if (!ids.add(id)) { return CompletableFuture.completedStage(true); }
            if (ids.size() > 100) { return CompletableFuture.completedStage(false); }
            var value = ids.stream().map(DomainId::toString).collect(Collectors.joining("\n"));
            return data.put(player, entry.revision(), SCHEMA, value).thenCompose(saved -> saved || retries == 0
                    ? CompletableFuture.completedStage(saved) : save(data, player, id, retries - 1));
        });
    }
}
