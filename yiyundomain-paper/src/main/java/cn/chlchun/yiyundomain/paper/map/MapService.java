package cn.chlchun.yiyundomain.paper.map;

import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import cn.chlchun.yiyundomain.api.map.MapGeometry;
import cn.chlchun.yiyundomain.api.map.MapQuery;
import cn.chlchun.yiyundomain.core.map.ProjectedShape;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.config.MapConfig;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

public final class MapService implements DomainMaps, AutoCloseable {
    private final Supplier<DomainSnapshot> source;
    private final Function<UUID, String> names;
    private final BiConsumer<String, Throwable> errors;
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().daemon().name("YiyunDomain-Maps").factory());
    private final Map<String, Set<Capability>> adapters = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<Subscription> listeners = new CopyOnWriteArrayList<>();
    private final Map<DomainId, MapFeature> cache = new LinkedHashMap<>();
    private final Object queue = new Object();
    private Set<DomainId> pending = new LinkedHashSet<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile MapProjection projection;
    private volatile boolean rebuild = true;
    private volatile long revision;
    private volatile int size;
    private volatile long regions;
    private volatile long lastMicros;
    private final AtomicLong failures = new AtomicLong();
    private volatile long resets;
    private long nextHealth;
    private MapProjection published;

    public MapService(Supplier<DomainSnapshot> source, Function<UUID, String> names, MapConfig config,
                      BiConsumer<String, Throwable> errors) {
        this.source = source;
        this.names = names;
        this.errors = errors;
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        this.projection = new MapProjection(config, names);
        published = projection;
    }

    public void start() { worker.execute(this::tick); }

    public void configure(MapConfig config) {
        var updated = new MapProjection(config, names);
        synchronized (queue) {
            projection = updated;
            reset();
        }
    }

    public void reset() {
        synchronized (queue) { pending.clear(); rebuild = true; }
    }

    public void changed(ChangeSet changes) {
        if (listeners.isEmpty() || rebuild || closed.get()) { return; }
        synchronized (queue) {
            if (pending.size() + changes.upserts().size() + changes.removals().size() > projection.config.queueCapacity()) {
                reset();
                return;
            }
            pending.addAll(changes.removals());
            changes.upserts().forEach(record -> pending.add(record.domain().id()));
        }
    }

    public void ownerChanged(UUID owner) {
        synchronized (queue) {
            if (listeners.isEmpty() || closed.get()) { return; }
            worker.execute(() -> {
                var owned = source.get().ownedIds(owner);
                synchronized (queue) {
                    pending.addAll(owned);
                    if (pending.size() > projection.config.queueCapacity()) { reset(); }
                }
            });
        }
    }

    public String status() {
        int queued;
        synchronized (queue) { queued = pending.size(); }
        var config = projection.config;
        return "enabled=" + config.enabled() + " mode=" + config.adapters().bluemap().mode() + " adapters=" + adapters.keySet() + " subscribers=" + listeners.size()
                + " features=" + size + " regions=" + regions + " queued=" + queued + " revision=" + revision + " resets=" + resets
                + " failures=" + failures + " last=" + lastMicros + "µs";
    }

    @Override public MapGeometry geometry(DomainShape shape) { return new ProjectedShape(shape); }
    @Override public Map<String, Set<Capability>> adapters() { return Map.copyOf(adapters); }

    @Override public CompletionStage<Snapshot> query(MapQuery.Filter filter) {
        return CompletableFuture.supplyAsync(() -> {
            var snapshot = source.get();
            var view = projection;
            var now = Instant.now();
            if (!view.config.enabled()) { return new Snapshot(snapshot.version(), view.context, List.of()); }
            java.util.stream.Stream<Domain> candidates;
            if (filter.ids() != null) {
                candidates = filter.ids().stream().map(snapshot::domain).filter(java.util.Objects::nonNull);
            } else if (filter.world() != null && filter.bounds() != null && (snapshot.server() == null
                    || view.config.scope() == MapConfig.Scope.LOCAL || snapshot.server().value().equals(filter.server()))) {
                candidates = snapshot.intersecting(filter.world(), filter.bounds()).stream();
            } else {
                candidates = snapshot.records().stream().map(DomainRecord::domain);
            }
            var selected = candidates.filter(domain -> (filter.server() == null || filter.server().equals(domain.serverId()))
                    && (filter.world() == null || filter.world().equals(domain.world()))
                    && (filter.state() == null || filter.state() == domain.state()) && (!filter.roots() || domain.isTopLevel())
                    && (filter.bounds() == null || domain.shape().intersects(filter.bounds())))
                    .sorted(java.util.Comparator.comparing(Domain::id))
                    .map(domain -> view.project(snapshot, snapshot.record(domain.id()), cache.get(domain.id()), now))
                    .filter(java.util.Objects::nonNull)
                    .filter(feature -> filter.owner() == null || feature.owner().filter(filter.owner()::equalsIgnoreCase).isPresent())
                    .filter(feature -> filter.layer() == null || feature.styles().containsKey(filter.layer()))
                    .filter(feature -> filter.text().isEmpty() || feature.name().toLowerCase(java.util.Locale.ROOT).contains(filter.text())
                            || feature.label().toLowerCase(java.util.Locale.ROOT).contains(filter.text()))
                    .filter(feature -> filter.minArea() == 0 || feature.geometry().area() >= filter.minArea())
                    .skip(filter.offset()).limit(filter.limit()).toList();
            return new Snapshot(snapshot.version(), view.context, selected);
        }, worker);
    }

    @Override public CompletionStage<Snapshot> snapshot() {
        return CompletableFuture.supplyAsync(() -> {
            if (!listeners.isEmpty()) {
                try { flush(false, true); return cachedSnapshot(); }
                catch (RuntimeException | LinkageError error) { reset(); throw error; }
            }
            MapProjection view = projection;
            var output = new ArrayList<MapFeature>();
            collect(source.get(), view, output::add);
            return new Snapshot(++revision, view.context, output);
        }, worker);
    }

    @Override public CompletionStage<Optional<MapFeature>> find(DomainId id) {
        return CompletableFuture.supplyAsync(() -> {
            var snapshot = source.get();
            var record = snapshot.record(id);
            return record == null ? Optional.empty() : Optional.ofNullable(projection.project(snapshot, record, cache.get(id), Instant.now()));
        }, worker);
    }

    @Override public Registration subscribe(Listener listener) { return attach(null, listener, Set.of()); }

    @Override public Registration registerAdapter(Adapter adapter) {
        String id = adapter.id();
        if (!id.matches("[a-z0-9_-]{1,64}")) { throw new IllegalArgumentException("Invalid adapter: " + id); }
        return attach(id, adapter, Set.copyOf(adapter.capabilities()));
    }

    private Registration attach(String id, Listener listener, Set<Capability> capabilities) {
        var sub = new Subscription(id, java.util.Objects.requireNonNull(listener));
        synchronized (queue) {
            if (closed.get()) { throw new IllegalStateException("Map service stopped"); }
            if (id != null && adapters.putIfAbsent(id, capabilities) != null) {
                throw new IllegalArgumentException("Duplicate adapter: " + id);
            }
            if (listeners.isEmpty()) { reset(); }
            listeners.add(sub);
        }
        return sub;
    }

    private void tick() {
        try {
            if (!listeners.isEmpty()) { flush(System.nanoTime() >= nextHealth, false); }
            else if (!cache.isEmpty()) { cache.clear(); size = 0; regions = 0; }
        } catch (RuntimeException | LinkageError error) {
            failures.incrementAndGet();
            reset();
            errors.accept("maps", error);
        } finally {
            synchronized (queue) {
                if (!closed.get()) { worker.schedule(this::tick, projection.config.intervalMs(), TimeUnit.MILLISECONDS); }
            }
        }
    }

    private Snapshot cachedSnapshot() { return new Snapshot(revision, published.context, List.copyOf(cache.values())); }

    private void collect(DomainSnapshot snapshot, MapProjection view, java.util.function.Consumer<MapFeature> sink) {
        if (!view.config.enabled()) { return; }
        Instant now = Instant.now();
        snapshot.forEachRecord(record -> {
            var feature = view.project(snapshot, record, cache.get(record.domain().id()), now);
            if (feature != null) { sink.accept(feature); }
        });
    }

    private void flush(boolean health, boolean requestedSnapshot) {
        long started = System.nanoTime();
        var recipients = List.copyOf(listeners);
        MapProjection view;
        boolean full;
        Set<DomainId> batch;
        synchronized (queue) {
            view = projection;
            full = rebuild;
            rebuild = false;
            batch = pending;
            pending = new LinkedHashSet<>();
        }
        if (health) { nextHealth = started + TimeUnit.SECONDS.toNanos(5); }
        var snapshot = source.get();
        List<MapFeature> upserts = new ArrayList<>();
        Set<DomainId> removals = new HashSet<>();
        long regionCount = regions;
        if (full) {
            var next = new LinkedHashMap<DomainId, MapFeature>();
            collect(snapshot, view, feature -> next.put(feature.id(), feature));
            cache.clear();
            cache.putAll(next);
            regionCount = next.values().stream().mapToLong(feature -> feature.geometry().cuboids().size()).sum();
            resets++;
        } else if (view.config.enabled()) {
            Instant now = Instant.now();
            if (health || requestedSnapshot) {
                for (var listed : snapshot.listedRecords()) {
                    var feature = cache.get(listed.domain().id());
                    if (feature != null && feature.market().isPresent() && (listed.sale() != null && listed.sale().listing().expired(now)
                            || listed.rental() != null && listed.rental().expired(now))) { batch.add(feature.id()); }
                }
            }
            var todo = new ArrayDeque<>(batch);
            while (!todo.isEmpty()) {
                DomainId id = todo.removeFirst();
                var record = snapshot.record(id);
                var old = cache.get(id);
                var updated = record == null ? null : view.project(snapshot, record, old, now);
                if ((old == null) != (updated == null) || old != null && updated != null && old.geometry() != updated.geometry()) {
                    if (old != null) { regionCount -= old.geometry().cuboids().size(); }
                    if (updated != null) { regionCount += updated.geometry().cuboids().size(); }
                    snapshot.children(id).forEach(child -> { if (batch.add(child.id())) { todo.add(child.id()); } });
                }
                if (updated == null) {
                    if (cache.remove(id) != null) { removals.add(id); }
                } else if (!updated.equals(old)) {
                    cache.put(id, updated);
                    upserts.add(updated);
                }
            }
        }
        size = cache.size();
        regions = regionCount;
        published = view;
        if (full) { revision++; }
        var changes = new ArrayList<Change>();
        int limit = view.config.batchSize();
        var remove = removals.iterator();
        int offset = 0;
        while (offset < upserts.size() || remove.hasNext()) {
            var deleted = new HashSet<DomainId>();
            while (remove.hasNext() && deleted.size() < limit) { deleted.add(remove.next()); }
            int end = Math.min(offset + limit - deleted.size(), upserts.size());
            changes.add(new Change(++revision, upserts.subList(offset, end), deleted));
            offset = end;
        }
        var initial = new Supplier<Snapshot>() {
            private Snapshot value;
            @Override public Snapshot get() {
                if (value == null) { value = cachedSnapshot(); }
                return value;
            }
        };
        for (Subscription sub : recipients) {
            sub.offer(full, health, initial, changes, removals.size() + upserts.size(), view.config.queueCapacity());
        }
        if (full || !batch.isEmpty()) { lastMicros = (System.nanoTime() - started) / 1000; }
    }

    private final class Subscription implements Registration {
        final String id;
        final Listener listener;
        private final ArrayDeque<Change> backlog = new ArrayDeque<>();
        private Snapshot replacement;
        private boolean stopped;
        private boolean running;
        private boolean check;
        private boolean initial = true;
        private int queued;
        private long retryAt;

        Subscription(String id, Listener listener) { this.id = id; this.listener = listener; }

        synchronized void offer(boolean full, boolean health, Supplier<Snapshot> snapshot, List<Change> changes, int count, int capacity) {
            if (stopped || !full && retryAt != 0 && System.nanoTime() < retryAt) { return; }
            if (full || initial || queued + count > capacity) {
                clear();
                replacement = snapshot.get();
                initial = false;
                retryAt = 0;
            } else {
                backlog.addAll(changes);
                queued += count;
                check |= health && listener instanceof Adapter;
            }
            if (replacement != null || check || queued > 0) { dispatch(); }
        }

        private void clear() {
            backlog.clear();
            queued = 0;
            replacement = null;
            check = false;
        }

        private void dispatch() {
            if (running) { return; }
            running = true;
            Thread.ofVirtual().name("YiyunDomain-Map-" + (id == null ? "listener" : id)).start(this::drain);
        }

        private void drain() {
            while (true) {
                Snapshot reset;
                Change change;
                synchronized (this) {
                    if (stopped) { break; }
                    reset = replacement;
                    replacement = null;
                    change = reset == null ? backlog.pollFirst() : null;
                    if (change != null) { queued -= change.upserts().size() + change.removals().size(); }
                    else if (reset == null) {
                        if (!check) { running = false; return; }
                        check = false;
                    }
                }
                try {
                    if (reset != null) { listener.reset(reset); }
                    else if (change != null) { listener.update(change); }
                    else if (listener instanceof Adapter adapter && adapter.needsReset()) {
                        synchronized (this) { initial = true; clear(); }
                    }
                } catch (RuntimeException | LinkageError error) {
                    failures.incrementAndGet();
                    synchronized (this) {
                        clear();
                        initial = true;
                        retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    }
                    errors.accept(id == null ? "listener" : id, error);
                }
            }
            try { listener.close(); }
            catch (RuntimeException | LinkageError error) { errors.accept(id == null ? "listener" : id, error); }
        }

        @Override public void close() {
            synchronized (queue) {
                if (!listeners.remove(this)) { return; }
                if (id != null) { adapters.remove(id); }
            }
            synchronized (this) { stopped = true; clear(); dispatch(); }
        }
    }

    @Override public void close() {
        List<Subscription> active;
        synchronized (queue) {
            if (!closed.compareAndSet(false, true)) { return; }
            active = List.copyOf(listeners);
            worker.shutdown();
        }
        active.forEach(Subscription::close);
    }
}
