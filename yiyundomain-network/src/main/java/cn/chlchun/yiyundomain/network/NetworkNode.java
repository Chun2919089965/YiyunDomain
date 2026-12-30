/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.CommitEncoder;
import cn.chlchun.yiyundomain.core.network.NetworkStore;
import cn.chlchun.yiyundomain.core.network.OutboxMessage;
import cn.chlchun.yiyundomain.core.network.ServerRecord;
import cn.chlchun.yiyundomain.core.network.WorldRecord;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainAction;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.RemoteGateway;
import cn.chlchun.yiyundomain.core.service.Services;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/// 群组服中的一台后端服。与平台无关，测试时可以在一个进程里启动几个。
///
/// - 作为 [CommitEncoder]：把每次提交编码成消息，和业务数据在同一个事务里写进发件箱；
/// - 作为 [RemoteGateway]：把对其他服领地的修改转发过去执行；
/// - 接收其他服的消息，心跳、重发和对账。
///
/// **总线断开时**改用数据库：自己定期读发件箱，发出的消息也写进发件箱。所以总线是加速，不是必需。
///
/// 先创建对象，用它创建仓储和写线程，再调用 [#start]。
public final class NetworkNode implements RemoteGateway, CommitEncoder, AutoCloseable {

    /// @param heartbeat    心跳的间隔
    /// @param offlineAfter 多久没有心跳算离线
    /// @param poll         总线不可用时多久读一次数据库
    /// @param reconcile    多久对账一次
    /// @param timeout      转发的修改最多等多久
    public record Options(ServerId server, String displayName, Duration heartbeat, Duration offlineAfter, Duration poll,
                          Duration reconcile, Duration timeout) {

        public Options {
            if (Envelope.isProxy(server)) {
                throw new IllegalArgumentException("服务器标识不能以 " + Envelope.PROXY_PREFIX + " 开头");
            }
            if (offlineAfter.compareTo(heartbeat.multipliedBy(2)) < 0) {
                throw new IllegalArgumentException("判断离线的时间至少是心跳间隔的 2 倍");
            }
        }
    }

    /// 超过这么大的修改只发送标识。
    private static final int MAX_INLINE = 256 * 1024;
    /// 发件箱保留多久。断开得更久的服务器靠对账补上。
    static final Duration RETENTION = Duration.ofHours(1);
    /// 读发件箱时多往前读一段：其他服务器的时钟可能慢一些，事务提交也有先后。
    private static final Duration OVERLAP = Duration.ofMinutes(2);
    /// 修改请求只在这段时间里有效，之后发起的一方早就不等了。
    private static final Duration REQUEST_LIFETIME = Duration.ofSeconds(60);
    private static final int DIRECTORY_PAGE = 500;

    private final System.Logger logger = System.getLogger("YiyunDomain");
    private final Options options;
    private final NetworkStore store;
    private final EnvelopeCodec codec;
    private final Transport transport;
    private final Clock clock;
    private final ReplayGuard guard;
    private final Registry registry;
    private final ScheduledExecutorService executor;
    private final UUID instance = UuidV7.next();
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private final Queue<UUID> acknowledged = new ConcurrentLinkedQueue<>();
    /// 其他服务器的时钟比本服慢多少，从心跳估计。
    private final Map<ServerId, Duration> skews = new ConcurrentHashMap<>();
    private final Set<ServerId> incompatible = ConcurrentHashMap.newKeySet();
    private final AtomicLong rejected = new AtomicLong();
    private final AtomicLong receivedCount = new AtomicLong();
    private volatile Map<UUID, WorldRecord> worlds = Map.of();
    private volatile Map<UUID, WorldRecord> localWorlds = Map.of();
    private volatile NetworkHandler handler = new NetworkHandler() { };
    private volatile @Nullable DomainWriter writer;
    private volatile @Nullable Services services;
    private volatile Duration lag = Duration.ZERO;
    private volatile boolean suspended;
    private volatile boolean closed;
    // 以下只在网络线程上使用。
    private Instant polledUntil;
    private boolean wasDegraded;
    private boolean registered;
    private boolean reconciling;
    private int cycles;

    private record Pending(ServerId home, CompletableFuture<Message> reply) {
    }

    public NetworkNode(Options options, NetworkStore store, EnvelopeCodec codec, Transport transport, Clock clock) {
        this.options = options;
        this.store = store;
        this.codec = codec;
        this.transport = transport;
        this.clock = clock;
        this.guard = new ReplayGuard(clock);
        this.registry = new Registry(options.offlineAfter, clock);
        this.polledUntil = clock.instant();
        this.executor = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("YiyunDomain-Network").daemon().factory());
    }

    /// 登记本服并开始收发消息。会访问数据库，在启动时调用。
    public void start(DomainWriter writer, Services services, NetworkHandler handler) throws StoreException {
        this.writer = writer;
        this.services = services;
        this.handler = handler;
        services.domains().gateway(this);
        writer.addGate((_, commit) -> suspended ? Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.duplicate_server")))
                : Result.ok(commit));
        beat(false);
        worlds = index(store.worlds());
        if (!suspended) {
            transport.start(this::receive, () -> execute(this::reconnected));
        }
        every(options.heartbeat, () -> {
            beat(false);
            worlds = index(store.worlds());
            handler.registryChanged();
        });
        every(options.poll, this::poll);
        every(options.reconcile, this::incremental);
        every(Duration.ofSeconds(1), this::flushAcknowledged);
        every(Duration.ofMinutes(10), () -> {
            if (!suspended) {
                store.purge(clock.instant().minus(RETENTION));
            }
        });
        // 从加载领地到开始接收消息之间，其他服可能已经有修改。
        execute(this::reconcileNow);
    }

    // ———————————————————————— 查询 ————————————————————————

    public ServerId server() {
        return options.server;
    }

    public List<Peer> peers() {
        return registry.peers(options.server, transport.isConnected(), handler.players());
    }

    @Override
    public boolean isOnline(ServerId server) {
        return server.equals(options.server) || registry.isOnline(server);
    }

    /// 其他服务器上的世界。
    public @Nullable WorldRecord world(UUID world) {
        return worlds.get(world);
    }

    public Collection<WorldRecord> worlds() {
        return worlds.values();
    }

    public String transportName() {
        return transport.name();
    }

    public boolean isConnected() {
        return transport.isConnected();
    }

    /// 最近一条修改从提交到在本服生效用了多久。两台机器的时钟有误差时不准确。
    public Duration lag() {
        return lag;
    }

    public long receivedCount() {
        return receivedCount.get();
    }

    public long rejectedCount() {
        return rejected.get();
    }

    // ———————————————————————— 发送 ————————————————————————

    @Override
    public @Nullable OutboxMessage encode(DomainSnapshot before, Commit commit) {
        if (commit.changes().isEmpty() && commit.effects().isEmpty()) {
            return null;
        }
        Map<DomainId, Long> removed = new HashMap<>();
        commit.changes().removals().forEach(id -> removed.put(id, Objects.requireNonNull(before.domain(id)).version()));
        var changed = List.copyOf(commit.changes().upserts());
        Map<UUID, String> names = new HashMap<>();
        var local = localWorlds;
        var registered = worlds;
        for (var record : changed) {
            UUID world = record.domain().world();
            WorldRecord known = local.getOrDefault(world, registered.get(world));
            if (known != null) { names.put(world, known.name()); }
        }
        Envelope envelope = envelope(null, new Message.Changed(changed, removed,
                List.copyOf(commit.changes().roles().values()), commit.effects(), names));
        String text = codec.encode(envelope);
        if (text.length() > MAX_INLINE) {
            List<DomainId> ids = Stream.concat(commit.changes().upserts().stream().map(record -> record.domain().id()),
                    removed.keySet().stream()).toList();
            text = codec.encode(new Envelope(envelope.id(), envelope.from(), null, envelope.at(),
                    new Message.Invalidated(ids, List.copyOf(commit.changes().roles().keySet()), !commit.effects().isEmpty())));
        }
        return new OutboxMessage(envelope.id(), options.server, text, envelope.at());
    }

    @Override
    public UUID instanceId() {
        return instance;
    }

    @Override
    public void committed(OutboxMessage message) {
        execute(() -> {
            if (!suspended) {
                publish(message);
            }
        });
    }

    /// 送达之后才标记为已发送；没有送达的，连上之后重发。
    private void publish(OutboxMessage message) {
        Instant oldest = clock.instant().minus(ReplayGuard.WINDOW).plus(Duration.ofMinutes(1));
        if (!message.createdAt().isAfter(oldest)) {
            acknowledged.add(message.id());
            return;
        }
        transport.send(message.payload()).thenAccept(sent -> {
            if (sent) {
                acknowledged.add(message.id());
            }
        });
    }

    /// 发送一条与提交无关的消息。
    ///
    /// @param to 为空时发给所有服务器
    public void send(@Nullable ServerId to, Message message) {
        send(envelope(to, message));
    }

    private void send(Envelope envelope) {
        if (closed || suspended) {
            return;
        }
        String text = codec.encode(envelope);
        boolean reachable = transport.isConnected() && (envelope.to() == null ? !registry.anyCutOff(options.server)
                : Envelope.isProxy(envelope.to()) || registry.isConnected(envelope.to()));
        transport.send(text).thenAccept(sent -> {
            if (!sent || !reachable) {
                execute(() -> store.enqueue(new OutboxMessage(envelope.id(), options.server, text, envelope.at())));
            }
        });
    }

    private Envelope envelope(@Nullable ServerId to, Message message) {
        return new Envelope(UuidV7.next(), options.server, to, clock.instant().truncatedTo(ChronoUnit.MILLIS), message);
    }

    // ———————————————————————— 转发修改 ————————————————————————

    @Override
    public CompletableFuture<Result<Object, List<Failure>>> forward(ServerId home, Actor actor, DomainAction action) {
        CompletableFuture<Message> reply = request(home, new Message.ActionRequest(actor, action));
        DomainWriter writer = requireWriter();
        return reply.handle((message, error) -> message).thenCompose(message -> {
            if (!(message instanceof Message.ActionReply answer)) {
                return CompletableFuture.completedFuture(
                        Result.err(List.<Failure>of(new Failure.NoResponse(home.value()))));
            }
            Result<Object, List<Failure>> result = result(answer);
            // 修改的内容比回复先发出。排到写线程的最后再返回，调用方看到的快照就已经包含了自己的修改。
            return writer.replicate(List.of(), Map.of(), List.of(), SideEffects.NONE).handle((_, _) -> result);
        });
    }

    private static Result<Object, List<Failure>> result(Message.ActionReply reply) {
        return switch (reply.value()) {
            case null -> Result.err(reply.failures());
            case Message.Value.OfDomain(var domain) -> Result.ok(domain);
            case Message.Value.OfRequest(var request) -> Result.ok(request);
            case Message.Value.OfNumber(int number) -> Result.ok(number);
        };
    }

    /// 发送请求并等待回复。超时以 [TimeoutException] 结束。
    public java.util.concurrent.CompletionStage<String> addon(ServerId target, Message.AddonRequest request) {
        if (closed || !isOnline(target) || target.equals(server()) || Envelope.isProxy(target)) {
            return CompletableFuture.failedStage(new IllegalStateException("请求目标不是在线的其他子服: " + target));
        }
        return request(target, request).thenApply(reply -> {
            if (reply instanceof Message.AddonReply response && response.payload() != null) { return response.payload(); }
            throw new IllegalStateException("目标附属未注册、处理失败或回复过长");
        }).minimalCompletionStage();
    }

    private CompletableFuture<Message> request(ServerId to, Message message) {
        Envelope envelope = envelope(to, message);
        CompletableFuture<Message> reply = new CompletableFuture<>();
        pending.put(envelope.id(), new Pending(to, reply));
        // 走数据库时，来回各要等对方下一次读取。
        Duration timeout = transport.isConnected() && registry.isConnected(to) ? options.timeout
                : options.timeout.plus(options.poll.multipliedBy(3));
        reply.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)
                .whenComplete((_, _) -> pending.remove(envelope.id()));
        send(envelope);
        return reply;
    }

    private void perform(Envelope envelope, Message.ActionRequest request) {
        Duration age = Duration.between(envelope.at(), clock.instant()).minus(skews.getOrDefault(envelope.from(), Duration.ZERO));
        if (age.compareTo(REQUEST_LIFETIME) > 0) {
            logger.log(System.Logger.Level.WARNING, "忽略 {0} 发来的过期请求", envelope.from());
            return;
        }
        Actor actor = request.actor().via(envelope.from(), Actor.Mode.REMOTE, request.actor().bypassChecks());
        DomainId id = request.action().domain();
        Domain domain = requireWriter().snapshot().domain(id);
        if (domain == null || !requireWriter().snapshot().isLocal(domain)) {
            reply(envelope, null, List.of(new Failure.NotFound(id)));
            return;
        }
        request.action().run(Objects.requireNonNull(services), actor).whenComplete((result, error) -> {
            if (error != null) {
                logger.log(System.Logger.Level.ERROR, "执行 " + envelope.from() + " 发来的修改时出错", error);
                reply(envelope, null, List.of(new Failure.StorageError()));
            } else if (result.isOk()) {
                reply(envelope, switch (result.value()) {
                    case Domain changed -> new Message.Value.OfDomain(changed);
                    case DomainRequest created -> new Message.Value.OfRequest(created);
                    case Integer number -> new Message.Value.OfNumber(number);
                    default -> throw new IllegalStateException("不支持的结果: " + result.value());
                }, List.of());
            } else {
                reply(envelope, null, result.error());
            }
        });
    }

    private void reply(Envelope request, Message.@Nullable Value value, List<Failure> failures) {
        execute(() -> send(request.from(), new Message.ActionReply(request.id(), value, failures)));
    }

    // ———————————————————————— 接收 ————————————————————————

    private void receive(String text) {
        try {
            Envelope envelope = codec.decode(text, options.server);
            if (envelope == null) {
                return;
            }
            if (!guard.isTimely(envelope)) {
                reject(envelope.from() + " 的时钟和本服相差太多，消息被忽略。请同步各台机器的时间");
            } else if (guard.accept(envelope.id())) {
                handle(envelope);
            }
        } catch (EnvelopeCodec.RejectedException e) {
            reject(e.getMessage());
        } catch (RuntimeException e) {
            logger.log(System.Logger.Level.ERROR, "处理跨服消息时出错", e);
        }
    }

    /// 同样的问题会不停出现，只提醒几次。
    private void reject(String reason) {
        long count = rejected.incrementAndGet();
        if (Long.bitCount(count) == 1) {
            logger.log(System.Logger.Level.WARNING, "拒绝了一条跨服消息（共 {0} 条）：{1}", count, reason);
        }
    }

    private void handle(Envelope envelope) {
        receivedCount.incrementAndGet();
        switch (envelope.body()) {
            case Message.Changed changed -> requireWriter().replicate(changed.changed(), changed.removed(), changed.roles(), changed.effects())
                    .whenComplete((complete, error) -> {
                        lag = Duration.between(envelope.at(), clock.instant());
                        if (error != null || !complete) {
                            execute(this::reconcileNow);
                        }
                    });
            case Message.Invalidated(var domains, var roles, boolean mail) -> {
                requireWriter().refreshRoles(roles);
                requireWriter().refresh(domains);
                if (mail) {
                    requireWriter().refreshMail();
                }
            }
            case Message.ActionRequest request -> perform(envelope, request);
            case Message.ActionReply reply -> complete(envelope, reply.request(), reply);
            case Message.AddonReply reply -> complete(envelope, reply.request(), reply);
            case Message.AddonRequest request -> {
                Duration age = Duration.between(envelope.at(), clock.instant()).minus(skews.getOrDefault(envelope.from(), Duration.ZERO));
                if (!envelope.isFromProxy() && age.compareTo(REQUEST_LIFETIME) <= 0) {
                    handler.addon(envelope.from(), envelope.id(), request).whenComplete((payload, failure) ->
                            send(envelope.from(), new Message.AddonReply(envelope.id(),
                                    failure == null && payload != null && payload.length() <= 16384 ? payload : null)));
                }
            }
            case Message.PlayerSeen seen -> handler.playerSeen(envelope.from(), seen);
            case Message.PreferencesChanged changed -> handler.preferences(changed);
            case Message.TicketOffered(var ticket) -> handler.ticketOffered(ticket);
            case Message.TicketClosed ticket -> handler.ticketClosed(ticket);
            case Message.Heartbeat beat -> heartbeat(envelope.from(), envelope.at(), beat);
            case Message.DirectoryRequest() -> directory(envelope);
            // 后端服之间用 ActionRequest，只有代理需要转发整行命令。
            case Message.ConsoleRequest request when envelope.isFromProxy() -> handler.console(request).whenComplete((lines, error) -> {
                if (error != null) {
                    logger.log(System.Logger.Level.ERROR, "执行代理发来的命令时出错", error);
                }
                send(envelope.from(), new Message.ConsoleReply(envelope.id(), error == null ? lines : List.of()));
            });
            case Message.ConsoleRequest _, Message.DirectoryPage _, Message.ConsoleReply _ -> { }
        }
    }

    private void complete(Envelope envelope, UUID request, Message reply) {
        Pending waiting = pending.get(request);
        if (waiting != null && waiting.home.equals(envelope.from())) {
            waiting.reply.complete(reply);
        }
    }

    private void heartbeat(ServerId server, Instant sentAt, Message.Heartbeat beat) {
        // 心跳发出后马上就到，时间差基本就是两台机器的时钟误差。
        skews.put(server, Duration.between(sentAt, clock.instant()));
        if (!envelopeCompatible(server, beat.protocol())) {
            return;
        }
        registry.heartbeat(server, beat);
        handler.registryChanged();
    }

    private boolean envelopeCompatible(ServerId server, int protocol) {
        if (protocol == EnvelopeCodec.PROTOCOL) {
            incompatible.remove(server);
            return true;
        }
        if (incompatible.add(server)) {
            logger.log(System.Logger.Level.ERROR, "服务器 {0} 的跨服协议版本是 {1}，本服是 {2}，两台服务器不能通信。请把插件更新到同一个版本",
                    server, protocol, EnvelopeCodec.PROTOCOL);
        }
        return false;
    }

    private void directory(Envelope request) {
        DomainSnapshot snapshot = requireWriter().snapshot();
        List<Message.Listing> all = new ArrayList<>(snapshot.size());
        snapshot.forEachRecord(record -> all.add(Message.Listing.of(record.domain())));
        int pages = Math.max(1, (all.size() + DIRECTORY_PAGE - 1) / DIRECTORY_PAGE);
        Map<UUID, String> worldNames = new HashMap<>();
        worlds.forEach((id, world) -> worldNames.put(id, world.name()));
        localWorlds.forEach((id, world) -> worldNames.put(id, world.name()));
        for (int page = 0; page < pages; page++) {
            List<Message.Listing> part = all.subList(page * DIRECTORY_PAGE, Math.min(all.size(), (page + 1) * DIRECTORY_PAGE));
            Set<UUID> owners = part.stream().map(Message.Listing::owner).collect(Collectors.toSet());
            send(request.from(), new Message.DirectoryPage(request.id(), page, pages, part, handler.names(owners),
                    page == 0 ? worldNames : Map.of()));
        }
    }

    // ———————————————————————— 定时任务（网络线程） ————————————————————————

    private interface Task {
        void run() throws StoreException;
    }

    private void execute(Task task) {
        if (!closed) {
            try {
                executor.execute(() -> guarded(task));
            } catch (RejectedExecutionException e) {
                logger.log(System.Logger.Level.DEBUG, "已经停止，忽略任务", e);
            }
        }
    }

    private void every(Duration interval, Task task) {
        executor.scheduleWithFixedDelay(() -> guarded(task), interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void guarded(Task task) {
        try {
            task.run();
        } catch (StoreException e) {
            logger.log(System.Logger.Level.ERROR, "跨服同步访问数据库失败，稍后重试", e);
        } catch (RuntimeException e) {
            logger.log(System.Logger.Level.ERROR, "跨服同步出错", e);
        }
    }

    private void beat(boolean stopping) throws StoreException {
        List<ServerRecord> records = store.servers();
        ServerRecord own = records.stream().filter(record -> record.id().equals(options.server)).findFirst().orElse(null);
        if (!suspended) {
            Instant now = clock.instant();
            boolean replaced = registered && (own == null || !own.instance().equals(instance));
            boolean occupied = own != null && !own.instance().equals(instance) && !own.heartbeat().equals(Instant.EPOCH)
                    && own.heartbeat().plus(options.offlineAfter).isAfter(now);
            if (replaced || occupied || !store.heartbeat(new ServerRecord(options.server, options.displayName, instance,
                    now, transport.isConnected(), EnvelopeCodec.PROTOCOL), own)) {
                suspend();
                return;
            }
            registered = true;
            transport.send(codec.encode(envelope(null, new Message.Heartbeat(instance, options.displayName,
                    EnvelopeCodec.PROTOCOL, handler.players(), stopping, handler.health()))));
        }
        registry.refresh(store.servers());
        records.forEach(record -> {
            if (record.heartbeat().toEpochMilli() != 0) {
                envelopeCompatible(record.id(), record.protocol());
            }
        });
    }

    private void suspend() {
        if (!suspended) {
            suspended = true;
            logger.log(System.Logger.Level.ERROR, "标识 {0} 已经被另一台正在运行的服务器使用。本服停止修改领地，保护照常工作。"
                    + "请修改 storage.yml 里的 network.server-id 后重启", options.server);
            // 中转服务对每个标识只保留一条连接，两台服务器会不停地互相顶掉。让出连接，之后只从数据库读取。
            if (registered) {
                transport.close();
            }
        }
    }

    /// 是否因为标识重复而停止了修改。
    public boolean isSuspended() {
        return suspended;
    }

    private boolean isDegraded() {
        return !transport.isConnected() || registry.anyCutOff(options.server);
    }

    /// 总线不正常时从数据库读取消息；恢复后再读最后一次，补上断开期间的。
    private void poll() throws StoreException {
        if (suspended) {
            return;
        }
        boolean degraded = isDegraded();
        Instant now = clock.instant();
        if (polledUntil.plus(RETENTION).isBefore(now)) {
            // 数据库也断开了很久，发件箱已经清理：领地靠对账，其余的整体重新读取。
            requireWriter().refreshMail();
        }
        if (degraded || wasDegraded) {
            for (OutboxMessage message : store.outbox(polledUntil.minus(OVERLAP))) {
                if (message.origin().equals(options.server)) {
                    continue;
                }
                try {
                    Envelope envelope = codec.decodeStored(message, options.server);
                    if (envelope != null && guard.accept(envelope.id())) {
                        handle(envelope);
                    }
                } catch (EnvelopeCodec.RejectedException e) {
                    reject(e.getMessage());
                }
            }
        }
        polledUntil = now;
        wasDegraded = degraded;
    }

    private void reconnected() throws StoreException {
        wasDegraded = true;
        beat(false);
        if (suspended) {
            return;
        }
        poll();
        for (OutboxMessage message : store.unpublished(options.server)) {
            try {
                codec.validateForPublish(message);
                publish(message);
            } catch (EnvelopeCodec.RejectedException failure) {
                reject(failure.getMessage());
            }
        }
        reconcileNow();
    }

    private void flushAcknowledged() throws StoreException {
        if (suspended) {
            return;
        }
        List<UUID> ids = new ArrayList<>();
        for (UUID id = acknowledged.poll(); id != null; id = acknowledged.poll()) {
            ids.add(id);
        }
        if (!ids.isEmpty()) {
            try {
                store.published(ids, clock.instant());
            } catch (StoreException failure) {
                acknowledged.addAll(ids);
                throw failure;
            }
        }
    }

    /// 立即和数据库对账，修复不一致的领地和身份。
    ///
    /// @return 不一致的数量
    public CompletableFuture<Integer> reconcile() {
        CompletableFuture<Integer> result = new CompletableFuture<>();
        if (closed) {
            return CompletableFuture.completedFuture(-1);
        }
        execute(() -> {
            try {
                Refresh refresh = fullRefresh(requireWriter().snapshot());
                refresh.submit(requireWriter()).whenComplete((success, error) -> result.complete(
                        error == null && success ? refresh.domains.size() + refresh.roles.size() : -1));
            } catch (StoreException | RuntimeException failure) {
                result.complete(-1);
                throw failure;
            }
        });
        return result.orTimeout(options.timeout.toMillis(), TimeUnit.MILLISECONDS).exceptionally(_ -> -1);
    }

    private record Refresh(Set<DomainId> domains, Set<UUID> roles, boolean fullMail, SideEffects effects) {
        CompletableFuture<Boolean> submit(DomainWriter writer) {
            List<CompletableFuture<Boolean>> tasks = new ArrayList<>();
            if (!domains.isEmpty()) {
                tasks.add(writer.refresh(domains));
            }
            if (!roles.isEmpty()) {
                tasks.add(writer.refreshRoles(roles));
            }
            if (fullMail) {
                tasks.add(writer.refreshMail());
            } else if (!effects.isEmpty()) {
                tasks.add(writer.refreshMail(effects.scope()));
            }
            return CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new))
                    .thenApply(_ -> tasks.stream().allMatch(CompletableFuture::join));
        }
    }

    private void reconcileNow() throws StoreException {
        fullRefresh(requireWriter().snapshot()).submit(requireWriter());
    }

    private Refresh fullRefresh(DomainSnapshot snapshot) throws StoreException {
        Set<DomainId> different = snapshot.differences(store.versions());
        Set<UUID> books = new HashSet<>();
        store.roleVersions().forEach((owner, version) -> {
            if (snapshot.roles(owner).version() != version) {
                books.add(owner);
            }
        });
        return new Refresh(different, books, true, SideEffects.NONE);
    }

    private void incremental() throws StoreException {
        if (reconciling) {
            return;
        }
        if (suspended) {
            reconcileNow();
            return;
        }
        NetworkStore.Delta delta = store.delta(options.server, 512);
        boolean full = delta.gap() || ++cycles >= 15;
        if (!full && delta.heads().isEmpty()) {
            return;
        }
        DomainSnapshot snapshot = requireWriter().snapshot();
        Refresh refresh = full ? fullRefresh(snapshot) : changes(snapshot, delta.messages());
        reconciling = true;
        refresh.submit(requireWriter()).whenComplete((success, error) -> execute(() -> {
            reconciling = false;
            if (error == null && success && !suspended) {
                store.acknowledge(options.server, delta.heads());
                if (full) {
                    cycles = 0;
                }
            }
        }));
    }

    private Refresh changes(DomainSnapshot snapshot, List<OutboxMessage> messages) throws StoreException {
        Set<DomainId> domains = new HashSet<>();
        Set<UUID> roles = new HashSet<>();
        boolean mail = false;
        var effects = SideEffects.builder();
        for (OutboxMessage message : messages) {
            try {
                Envelope decoded = codec.decodeStored(message, options.server);
                if (decoded == null) {
                    return fullRefresh(snapshot);
                }
                switch (decoded.body()) {
                    case Message.Changed changed -> {
                        for (var record : changed.changed()) {
                            Domain current = snapshot.domain(record.domain().id());
                            if (current == null || current.version() < record.domain().version()) {
                                domains.add(record.domain().id());
                            }
                        }
                        changed.removed().keySet().stream().filter(id -> snapshot.domain(id) != null).forEach(domains::add);
                        changed.roles().stream().filter(book -> snapshot.roles(book.owner()).version() < book.version())
                                .forEach(book -> roles.add(book.owner()));
                        effects.all(changed.effects());
                    }
                    case Message.Invalidated invalidated -> {
                        domains.addAll(invalidated.domains());
                        roles.addAll(invalidated.roles());
                        mail |= invalidated.mail();
                    }
                    default -> { return fullRefresh(snapshot); }
                }
            } catch (EnvelopeCodec.RejectedException failure) {
                reject(failure.getMessage());
                return fullRefresh(snapshot);
            }
        }
        return new Refresh(domains, roles, mail, effects.build());
    }

    // ———————————————————————— 服务器与世界 ————————————————————————

    /// 登记本服的世界。
    public void worlds(List<WorldRecord> own) {
        localWorlds = index(own);
        execute(() -> {
            if (suspended) {
                return;
            }
            store.worlds(options.server, own);
            worlds = index(store.worlds());
            handler.registryChanged();
        });
    }

    /// 删除一台不再使用的服务器的登记。
    public void forget(ServerId server) {
        execute(() -> {
            if (suspended) {
                return;
            }
            store.forget(server);
            registry.forget(server);
            handler.registryChanged();
        });
    }

    private static Map<UUID, WorldRecord> index(List<WorldRecord> records) {
        Map<UUID, WorldRecord> index = new HashMap<>();
        records.forEach(record -> index.put(record.world(), record));
        return Map.copyOf(index);
    }

    private DomainWriter requireWriter() {
        return Objects.requireNonNull(writer, "还没有启动");
    }

    /// 立即停止，不通知其他服务器。用于测试突然断电。
    void halt() {
        closed = true;
        executor.shutdownNow();
        transport.close();
    }

    /// 正常停止：清除心跳，其他服务器立刻知道本服已经离线。在写线程停止之后调用。
    @Override
    public void close() {
        if (closed) {
            return;
        }
        execute(() -> {
            if (!suspended) {
                flushAcknowledged();
                CompletableFuture<Boolean> goodbye = transport.send(codec.encode(envelope(null, new Message.Heartbeat(instance,
                        options.displayName, EnvelopeCodec.PROTOCOL, 0, true))));
                store.leave(options.server, instance);
                try {
                    goodbye.get(1, TimeUnit.SECONDS);
                } catch (InterruptedException | ExecutionException | TimeoutException e) {
                    logger.log(System.Logger.Level.DEBUG, "没有来得及通知其他服务器", e);
                }
            }
        });
        closed = true;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        transport.close();
        pending.values().forEach(waiting -> waiting.reply.completeExceptionally(new TimeoutException("已经停止")));
    }
}
