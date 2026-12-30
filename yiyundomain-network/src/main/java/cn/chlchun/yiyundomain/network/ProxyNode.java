/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.query.DomainSearch;
import cn.chlchun.yiyundomain.core.service.Actor;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/// 代理端的网络目录：全网领地的只读列表，和把管理命令转给后端服。
///
/// 目录向任意一台在线的后端服请求，之后跟着广播更新。不连接数据库，所以代理可以和数据库不在同一个网络里。
/// 所有方法都可以在任何线程上调用。
public final class ProxyNode implements DomainSearch.Directory, AutoCloseable {

    /// 一台后端服。
    ///
    /// @param lastSeen 最后一次心跳
    public record Backend(ServerId id, String displayName, int players, Instant lastSeen, boolean online,
                          Message.Health health, Instant sentAt) {
        public boolean admits(boolean allowReadOnly) {
            return online && switch (health) {
                case RUNNING, DEGRADED -> true;
                case READ_ONLY -> allowReadOnly;
                case STARTING, OBSERVE_ONLY, UNKNOWN -> false;
            };
        }
    }

    private record Assembly(UUID request, Instant startedAt, Map<Integer, Message.DirectoryPage> pages) {
    }

    /// 没有收到完整目录时，隔这么久重新请求。
    private static final Duration RETRY = Duration.ofSeconds(10);
    /// 定期重新请求，补上可能丢失的广播。
    private static final Duration REFRESH = Duration.ofMinutes(5);

    private final System.Logger logger = System.getLogger(ProxyNode.class.getName());
    private final ServerId self;
    private final EnvelopeCodec codec;
    private final Transport transport;
    private final Clock clock;
    private final Duration offlineAfter;
    private final Duration timeout;
    private final ReplayGuard guard;
    private final Consumer<Backend> discovered;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("yiyundomain-network").factory());
    private final Map<ServerId, Backend> backends = new ConcurrentHashMap<>();
    private final Map<DomainId, Message.Listing> listings = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final Map<UUID, String> worlds = new ConcurrentHashMap<>();
    private final Map<UUID, CompletableFuture<List<String>>> commands = new ConcurrentHashMap<>();
    /// 正在接收的目录，只在网络线程上使用。
    private @Nullable Assembly assembly;
    private @Nullable ServerId worldRefresh;
    private Instant nextWorldRefresh = Instant.MIN;
    /// 接收目录期间收到的删除，防止较早生成的目录把它们加回来。
    private final Set<DomainId> removedMeanwhile = new HashSet<>();
    private volatile @Nullable Instant loadedAt;
    private volatile boolean stale = true;
    private volatile boolean closed;

    /// @param discovered 第一次见到一台后端服时调用
    public ProxyNode(EnvelopeCodec codec, Transport transport, Clock clock, Duration offlineAfter, Duration timeout,
                     Consumer<Backend> discovered) {
        this.self = new ServerId(Envelope.PROXY_PREFIX + "-" + UUID.randomUUID().toString().substring(0, 8));
        this.codec = codec;
        this.transport = transport;
        this.clock = clock;
        this.offlineAfter = offlineAfter;
        this.timeout = timeout;
        this.guard = new ReplayGuard(clock);
        this.discovered = discovered;
    }

    public void start() {
        transport.start(text -> run(() -> receive(text)), () -> stale = true);
        executor.scheduleWithFixedDelay(() -> guarded(this::refresh), 1, 1, TimeUnit.SECONDS);
    }

    private void run(Runnable task) {
        if (!closed) {
            try {
                executor.execute(() -> guarded(task));
            } catch (RejectedExecutionException e) {
                // 正在关闭。
            }
        }
    }

    private void guarded(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            logger.log(System.Logger.Level.ERROR, "处理跨服消息时出错", e);
        }
    }

    // ———————————————————————— 接收 ————————————————————————

    private void receive(String text) {
        Envelope envelope;
        try {
            envelope = codec.decode(text, self);
        } catch (EnvelopeCodec.RejectedException e) {
            logger.log(System.Logger.Level.WARNING, "拒绝了一条跨服消息：{0}", e.getMessage());
            return;
        }
        if (envelope == null || envelope.isFromProxy() || !guard.isTimely(envelope) || !guard.accept(envelope.id())) {
            return;
        }
        switch (envelope.body()) {
            case Message.Heartbeat beat -> heartbeat(envelope.from(), envelope.at(), beat);
            case Message.Changed(var changed, var removed, _, _, var worldNames) -> {
                worldNames.forEach(worlds::putIfAbsent);
                for (var record : changed) {
                    var listing = Message.Listing.of(record.domain());
                    if (!worlds.containsKey(listing.world())) { worldRefresh = listing.server(); }
                    put(listing);
                }
                removed.keySet().forEach(id -> {
                    listings.remove(id);
                    removedMeanwhile.add(id);
                });
            }
            case Message.Invalidated(var domains, _, _) -> stale |= !domains.isEmpty();
            case Message.PlayerSeen seen -> names.put(seen.player(), seen.name());
            case Message.DirectoryPage page -> page(page);
            case Message.ConsoleReply(UUID request, List<String> lines) -> {
                CompletableFuture<List<String>> waiting = commands.remove(request);
                if (waiting != null) {
                    waiting.complete(lines);
                }
            }
            default -> { }
        }
    }

    private void put(Message.Listing listing) {
        listings.merge(listing.id(), listing, (old, next) -> next.version() >= old.version() ? next : old);
    }

    private void heartbeat(ServerId server, Instant sentAt, Message.Heartbeat beat) {
        if (beat.protocol() != EnvelopeCodec.PROTOCOL) {
            return;
        }
        Backend known = backends.get(server);
        if (known != null && sentAt.isBefore(known.sentAt())) { return; }
        Backend backend = new Backend(server, beat.displayName(), beat.players(), clock.instant(), !beat.stopping(), beat.health(), sentAt);
        Backend previous = backends.put(server, backend);
        if (previous == null) {
            discovered.accept(backend);
        }
        if (backend.online() && (previous == null || !previous.online()) && (loadedAt != null || assembly != null)) {
            worldRefresh = server;
        }
    }

    private void page(Message.DirectoryPage page) {
        if (assembly == null || !assembly.request().equals(page.request())) {
            return;
        }
        assembly.pages().put(page.page(), page);
        names.putAll(page.names());
        worlds.putAll(page.worlds());
        if (assembly.pages().size() < page.pages()) {
            return;
        }
        Set<DomainId> present = new HashSet<>();
        assembly.pages().values().forEach(part -> part.listings().forEach(listing -> {
            present.add(listing.id());
            if (!removedMeanwhile.contains(listing.id())) {
                put(listing);
            }
        }));
        // 请求之后新建的领地不在目录里，但比请求新，不能删掉。
        Instant requested = assembly.startedAt();
        listings.values().removeIf(listing -> !present.contains(listing.id()) && !isCreatedAfter(listing.id(), requested));
        assembly = null;
        loadedAt = clock.instant();
    }

    /// 领地的标识是 UUIDv7，前 48 位是创建时刻。留出时钟误差。
    private static boolean isCreatedAfter(DomainId id, Instant at) {
        return id.value().version() == 7
                && id.value().getMostSignificantBits() >>> 16 >= at.minusSeconds(5).toEpochMilli();
    }

    // ———————————————————————— 目录 ————————————————————————

    private void refresh() {
        Instant now = clock.instant();
        backends.replaceAll((_, backend) -> backend.online() && backend.lastSeen().plus(offlineAfter).isBefore(now)
                ? new Backend(backend.id(), backend.displayName(), 0, backend.lastSeen(), false, backend.health(), backend.sentAt()) : backend);
        if (assembly != null && assembly.startedAt().plus(RETRY).isAfter(now)) {
            return;
        }
        boolean needsWorlds = worldRefresh != null && !now.isBefore(nextWorldRefresh);
        if (assembly == null && !stale && !needsWorlds && loadedAt != null && loadedAt.plus(REFRESH).isAfter(now)) {
            return;
        }
        Backend source = needsWorlds ? backends.get(worldRefresh) : null;
        if (source == null || !source.online()) { source = anyOnline(); }
        if (source != null) {
            if (needsWorlds) {
                worldRefresh = null;
                nextWorldRefresh = now.plus(RETRY);
            }
            stale = false;
            removedMeanwhile.clear();
            Envelope request = envelope(source.id(), new Message.DirectoryRequest());
            assembly = new Assembly(request.id(), now, new HashMap<>());
            transport.send(codec.encode(request));
        }
    }

    private Envelope envelope(@Nullable ServerId to, Message message) {
        return new Envelope(UUID.randomUUID(), self, to, clock.instant(), message);
    }

    private @Nullable Backend anyOnline() {
        return backends.values().stream().filter(Backend::online).min(Comparator.comparing(backend -> backend.id().value())).orElse(null);
    }

    /// 是否已经收到过完整的目录。
    public boolean isReady() {
        return loadedAt != null;
    }

    public boolean admits(String server, boolean allowReadOnly) {
        Instant cutoff = clock.instant().minus(offlineAfter);
        return transport.isConnected() && backends.values().stream().anyMatch(backend ->
                backend.id().value().equalsIgnoreCase(server) && backend.lastSeen().isAfter(cutoff)
                        && backend.sentAt().isAfter(cutoff) && backend.admits(allowReadOnly));
    }

    public List<Backend> backends() {
        return backends.values().stream().sorted(Comparator.comparing(Backend::displayName)).toList();
    }

    public String displayName(ServerId server) {
        Backend backend = backends.get(server);
        return backend == null ? server.value() : backend.displayName();
    }

    public boolean isOnline(ServerId server) {
        Backend backend = backends.get(server);
        return backend != null && backend.online();
    }

    public Collection<Message.Listing> listings() {
        return Collections.unmodifiableCollection(listings.values());
    }

    public Message.@Nullable Listing find(String name) {
        return listings.values().stream().filter(listing -> listing.name().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    public List<Message.Listing> search(DomainSearch search) {
        return listings.values().stream().filter(search::matches).sorted(Comparator.comparing(Message.Listing::name)).toList();
    }

    @Override
    public String name(UUID player) {
        return names.getOrDefault(player, "?");
    }

    /// 已经知道的玩家名，用于补全。
    public Collection<String> playerNames() {
        return Collections.unmodifiableCollection(names.values());
    }

    @Override
    public @Nullable String world(UUID world) {
        return worlds.get(world);
    }

    /// 目录里没有离线时间。
    @Override
    public @Nullable Instant lastSeen(UUID player) {
        return null;
    }

    // ———————————————————————— 管理命令 ————————————————————————

    /// 请归属服执行一条管理命令；它离线时请任意一台在线的服执行，由那台服代管。
    ///
    /// @param line 从领地名开始，和 `/yd admin domain` 后面的内容相同
    /// @return 每行一个 JSON 文本组件；没有可用的服务器或没有回应时为空值
    public CompletableFuture<Optional<List<String>>> command(Actor actor, String line, String locale) {
        Message.Listing target = find(line.strip().split("\\s+", 2)[0]);
        Backend any = anyOnline();
        ServerId server = target != null && isOnline(target.server()) ? target.server() : any == null ? null : any.id();
        if (server == null) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        Envelope request = envelope(server, new Message.ConsoleRequest(actor, line, locale));
        CompletableFuture<List<String>> reply = new CompletableFuture<>();
        commands.put(request.id(), reply);
        transport.send(codec.encode(request));
        return reply.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS).handle((lines, _) -> {
            commands.remove(request.id());
            return Optional.ofNullable(lines);
        });
    }

    @Override
    public void close() {
        closed = true;
        executor.shutdownNow();
        transport.close();
        commands.values().forEach(waiting -> waiting.cancel(false));
    }
}
