package cn.chlchun.yiyundomain.api.map;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

class FilteredMapListener implements DomainMaps.Listener {
    private final Predicate<? super MapFeature> filter;
    private final DomainMaps.Listener listener;
    private final Set<DomainId> visible = new HashSet<>();

    FilteredMapListener(Predicate<? super MapFeature> filter, DomainMaps.Listener listener) {
        this.filter = Objects.requireNonNull(filter);
        this.listener = Objects.requireNonNull(listener);
    }

    @Override public void reset(DomainMaps.Snapshot snapshot) {
        visible.clear();
        var selected = snapshot.features().stream().filter(filter).toList();
        selected.forEach(feature -> visible.add(feature.id()));
        listener.reset(new DomainMaps.Snapshot(snapshot.revision(), snapshot.context(), selected));
    }

    @Override public void update(DomainMaps.Change change) {
        var removed = new HashSet<DomainId>();
        var selected = new ArrayList<MapFeature>();
        for (var id : change.removals()) {
            if (visible.remove(id)) { removed.add(id); }
        }
        for (var feature : change.upserts()) {
            if (filter.test(feature)) {
                visible.add(feature.id());
                selected.add(feature);
            } else if (visible.remove(feature.id())) { removed.add(feature.id()); }
        }
        if (!selected.isEmpty() || !removed.isEmpty()) {
            listener.update(new DomainMaps.Change(change.revision(), selected, removed));
        }
    }

    @Override public void close() {
        visible.clear();
        listener.close();
    }

    static final class FilteredAdapter extends FilteredMapListener implements DomainMaps.Adapter {
        private final DomainMaps.Adapter adapter;

        FilteredAdapter(Predicate<? super MapFeature> filter, DomainMaps.Adapter adapter) {
            super(filter, adapter);
            this.adapter = adapter;
        }

        @Override public String id() { return adapter.id(); }
        @Override public Set<DomainMaps.Capability> capabilities() { return adapter.capabilities(); }
        @Override public boolean needsReset() { return adapter.needsReset(); }
    }
}
