package example;

import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import cn.chlchun.yiyundomain.api.paper.AddonContext;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class PublicMapIndex implements DomainMaps.Adapter {
    private final Map<DomainId, MapFeature> features = new HashMap<>();

    public Registration register(YiyunDomainApi api, AddonContext scope) {
        return scope.track(api.maps().registerAdapter(this));
    }

    @Override
    public String id() {
        return "example_map";
    }

    @Override
    public Set<DomainMaps.Capability> capabilities() {
        return Set.of(DomainMaps.Capability.MULTI_POLYGON, DomainMaps.Capability.HOLES);
    }

    @Override
    public synchronized void reset(DomainMaps.Snapshot snapshot) {
        features.clear();
        snapshot.features().forEach(feature -> features.put(feature.id(), feature));
    }

    @Override
    public synchronized void update(DomainMaps.Change change) {
        change.removals().forEach(features::remove);
        change.upserts().forEach(feature -> features.put(feature.id(), feature));
    }

    public synchronized Optional<MapFeature> find(DomainId id) {
        return Optional.ofNullable(features.get(id));
    }

    @Override
    public synchronized void close() {
        features.clear();
    }
}
