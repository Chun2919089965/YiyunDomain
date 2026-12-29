/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.CAROL;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.DAVE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD_2;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Treasury;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.NetworkStore;
import cn.chlchun.yiyundomain.core.network.OutboxMessage;
import cn.chlchun.yiyundomain.core.network.WorldRecord;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.query.DomainSearch;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.AdminScope;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.HistoryEntry;
import cn.chlchun.yiyundomain.core.service.Services;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.storage.Database;
import cn.chlchun.yiyundomain.storage.DatabaseSettings;
import cn.chlchun.yiyundomain.storage.HistoryStore;
import cn.chlchun.yiyundomain.storage.JdbcDomainStore;
import cn.chlchun.yiyundomain.storage.JdbcNetworkStore;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// 几台后端服共用一个数据库，在一个进程里运行。
class NetworkNodeTest {

    private static final ServerId LOBBY = new ServerId("lobby");
    private static final ServerId SURVIVAL = new ServerId("survival");
    private static final Actor OWNER = Actor.player(ALICE, "Alice");
    private static final Actor NETWORK_ADMIN = Actor.player(DAVE, "Dave").withBypass().withScope(AdminScope.NETWORK);

    /// 可以随时断开的内存总线。
    private static final class Bus {

        private final List<Port> ports = new CopyOnWriteArrayList<>();
        final AtomicLong delivered = new AtomicLong();

        final class Port implements Transport {

            private final ExecutorService executor = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
            private volatile boolean connected = true;
            private volatile Consumer<String> received = _ -> { };
            private volatile Runnable onConnected = () -> { };
            private volatile boolean drop;

            void connected(boolean value) {
                connected = value;
                if (value) {
                    onConnected.run();
                }
            }

            @Override
            public String name() {
                return "memory";
            }

            @Override
            public void start(Consumer<String> received, Runnable onConnected) {
                this.received = received;
                this.onConnected = onConnected;
                ports.add(this);
                onConnected.run();
            }

            @Override
            public CompletableFuture<Boolean> send(String text) {
                if (!connected) {
                    return CompletableFuture.completedFuture(false);
                }
                for (Port port : ports) {
                    if (port.connected && !port.drop) {
                        delivered.incrementAndGet();
                        port.executor.execute(() -> port.received.accept(text));
                    }
                }
                return CompletableFuture.completedFuture(true);
            }

            @Override
            public boolean isConnected() {
                return connected;
            }

            @Override
            public void close() {
                ports.remove(this);
                executor.shutdown();
            }
        }
    }

    private final class Server implements AutoCloseable {

        final ServerId id;
        final Bus.Port port = bus.new Port();
        final NetworkNode node;
        final DomainWriter writer;
        final Services services;

        Server(ServerId id) throws Exception {
            this(id, Clock.systemUTC());
        }

        Server(ServerId id, Clock clock) throws Exception {
            this.id = id;
            node = new NetworkNode(new NetworkNode.Options(id, id.value(), Duration.ofMillis(50), Duration.ofMillis(400),
                    Duration.ofMillis(40), Duration.ofMillis(150), Duration.ofSeconds(5)), network,
                    new EnvelopeCodec("0123456789abcdef"), port, clock);
            JdbcDomainStore store = new JdbcDomainStore(database, node);
            DomainSnapshot loaded = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE, id)
                    .apply(ChangeSet.upsertAll(store.loadAll()));
            Mailbox mailbox = new Mailbox();
            mailbox.replace(store.loadMail());
            writer = new DomainWriter(store, loaded, Clock.systemUTC(), 1000, Treasury.NONE, mailbox);
            services = Services.create(new DomainService(writer, id, DomainRules.defaults()), Instant.now());
            writer.start();
            node.start(writer, services, new NetworkHandler() {
                @Override
                public CompletableFuture<String> addon(ServerId sender, java.util.UUID operation, Message.AddonRequest request) {
                    return CompletableFuture.completedFuture(sender.value() + ":" + request.payload());
                }
            });
            servers.add(this);
        }

        DomainSnapshot snapshot() {
            return writer.snapshot();
        }

        Domain create(String name, int x) throws Exception {
            return ok(services.domains().create(OWNER, name, ALICE, WORLD, column(x, 0, x + 9, 9), LimitProfile.UNLIMITED,
                    WorldBounds.OVERWORLD));
        }

        /// 突然断电：不通知任何人，心跳停在最后一次。
        void crash() {
            stopWriter();
            port.connected = false;
            node.halt();
            servers.remove(this);
        }

        private void stopWriter() {
            try {
                assertTrue(writer.stop(Duration.ofSeconds(5)));
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }

        @Override
        public void close() {
            stopWriter();
            node.close();
            servers.remove(this);
        }
    }

    @TempDir
    private Path directory;

    @Test
    void customChannelAndCompoundEditUseExistingTransport() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        await(() -> lobby.node.isOnline(SURVIVAL) && lobby.snapshot().domain(town.id()) != null);
        var request = new Message.AddonRequest("example:test", 1, "hello");
        assertEquals("lobby:hello", lobby.node.addon(SURVIVAL, request).toCompletableFuture().get(5, java.util.concurrent.TimeUnit.SECONDS));
        var patch = new cn.chlchun.yiyundomain.api.DomainEdit.Patch(town.version(), "changed", BOB, List.of());
        ok(lobby.services.domains().patch(OWNER, town.id(), patch, LimitProfile.UNLIMITED));
        assertEquals("changed", survival.snapshot().domain(town.id()).name());
        assertTrue(survival.snapshot().record(town.id()).resident(BOB) != null);
    }
    private final Bus bus = new Bus();
    private final List<Server> servers = new CopyOnWriteArrayList<>();
    private Database database;
    private NetworkStore network;

    @BeforeEach
    void open() throws Exception {
        database = Database.open(DatabaseSettings.sqlite(directory.resolve("data.db")));
        network = new JdbcNetworkStore(database);
    }

    @AfterEach
    void closeAll() {
        servers.forEach(Server::close);
        database.close();
    }

    private static <T> T ok(CompletableFuture<Result<T, List<Failure>>> future) throws Exception {
        Result<T, List<Failure>> result = future.get(20, TimeUnit.SECONDS);
        assertTrue(result.isOk(), () -> String.valueOf(result.error()));
        return result.value();
    }

    private static Failure failure(CompletableFuture<? extends Result<?, List<Failure>>> future) throws Exception {
        Result<?, List<Failure>> result = future.get(20, TimeUnit.SECONDS);
        assertFalse(result.isOk());
        return result.error().getFirst();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        TransportTest.await(condition);
    }

    private static boolean same(Server a, Server b) {
        return new HashSet<>(a.snapshot().records()).equals(new HashSet<>(b.snapshot().records()));
    }

    @Test
    void proxyCanSearchTheFirstClaimInANewWorldWithoutAnotherDirectory() throws Exception {
        Server survival = new Server(SURVIVAL);
        try (var proxy = new ProxyNode(new EnvelopeCodec("0123456789abcdef"), bus.new Port(), Clock.systemUTC(),
                Duration.ofSeconds(30), Duration.ofSeconds(5), _ -> { })) {
            proxy.start();
            await(proxy::isReady);
            assertNull(proxy.world(WORLD));
            survival.node.worlds(List.of(new WorldRecord(SURVIVAL, WORLD, "islands", WorldBounds.OVERWORLD),
                    new WorldRecord(SURVIVAL, WORLD_2, "unused", WorldBounds.OVERWORLD)));
            Domain town = survival.create("Town", 0);
            await(() -> proxy.find("Town") != null);
            assertEquals("islands", proxy.world(WORLD));
            assertNull(proxy.world(WORLD_2));
            var query = DomainSearch.parse("world:islands", proxy, Instant.now());
            assertEquals(List.of(Message.Listing.of(town)), proxy.search(query));
        }
    }

    @Test
    void changesReachOtherServersButOnlyProtectAtHome() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        await(() -> lobby.snapshot().domain(town.id()) != null);
        assertTrue(same(lobby, survival));
        assertEquals(town.id(), survival.snapshot().at(WORLD, 5, 64, 5).id());
        assertNull(lobby.snapshot().at(WORLD, 5, 64, 5), "其他服的领地只有目录，不参与保护");
        // 两台服的同名世界里，同一个位置可以各有领地；名称全网唯一。
        assertInstanceOf(Failure.NameTaken.class, failure(lobby.services.domains().create(OWNER, "town", ALICE, WORLD,
                column(0, 0, 9, 9), LimitProfile.UNLIMITED, WorldBounds.OVERWORLD)));
        lobby.create("Hall", 0);
        ok(survival.services.domains().delete(OWNER, town.id()));
        await(() -> lobby.snapshot().domain(town.id()) == null);
    }

    /// 身份不属于哪台服务器：在大厅改，生存服上的领地立刻按新的权限判断；消息丢了也能对账补上。
    @Test
    void rolesEditedAnywhereApplyAtHome() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        RoleId friend = new RoleId("friend");
        ok(survival.services.domains().addMember(OWNER, town.id(), BOB, null, friend, LimitProfile.UNLIMITED));
        int build = survival.snapshot().flags().requireId(BuiltinFlags.BUILD_BREAK);
        assertFalse(survival.snapshot().checkPrivilege(WORLD, 5, 64, 5, BOB, build));
        ok(lobby.services.roles().setRules(OWNER, friend, List.of(BuiltinFlags.BUILD), TriState.ALLOW));
        await(() -> survival.snapshot().checkPrivilege(WORLD, 5, 64, 5, BOB, build));
        survival.port.connected(false);
        ok(lobby.services.roles().rename(OWNER, friend, "老朋友"));
        survival.port.connected(true);
        await(() -> survival.snapshot().roles(ALICE).equals(lobby.snapshot().roles(ALICE)));
        assertEquals(2, survival.snapshot().roles(ALICE).version());
    }

    @Test
    void remoteChangesRunAtHomeAndAreVisibleWhenTheyReturn() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        await(() -> lobby.snapshot().domain(town.id()) != null && lobby.node.isOnline(SURVIVAL));
        ok(lobby.services.domains().rename(OWNER, town.id(), "City"));
        assertEquals("City", lobby.snapshot().domain(town.id()).name());
        assertEquals("City", survival.snapshot().domain(town.id()).name());
        ok(lobby.services.domains().addMember(OWNER, town.id(), BOB, null, null, LimitProfile.UNLIMITED));
        assertTrue(lobby.snapshot().record(town.id()).members().containsKey(BOB));
        DomainRequest request = ok(lobby.services.mail().join(Actor.player(CAROL, "Carol"), town.id(), "请让我加入"));
        await(() -> lobby.writer.mailbox().request(request.id()) != null);
        ok(lobby.services.mail().approve(OWNER, request.id(), null, false, LimitProfile.UNLIMITED));
        assertTrue(lobby.snapshot().record(town.id()).members().containsKey(CAROL));

        // 规则由归属服检查：没有权限的人远程也没有权限；只管理大厅的管理员管不了生存服。
        assertInstanceOf(Failure.NoPermission.class, failure(lobby.services.domains().rename(Actor.player(DAVE, "Dave"), town.id(), "x")));
        assertInstanceOf(Failure.NoPermission.class, failure(lobby.services.domains().rename(
                Actor.player(DAVE, "Dave").withBypass().withScope(new AdminScope(false, Set.of(LOBBY))), town.id(), "x")));
        ok(lobby.services.domains().freeze(Actor.player(DAVE, "Dave").withBypass().withScope(new AdminScope(false, Set.of(SURVIVAL))),
                town.id()));
        HistoryStore.Line line = new HistoryStore(database).lines(town.id(), 10).getFirst();
        assertEquals("Dave freeze lobby REMOTE", line.actor() + " " + line.action() + " " + line.origin() + " " + line.mode());
        await(() -> !lobby.writer.mailbox().inbox(ALICE).isEmpty());
    }

    @Test
    void networkAdminsManageDomainsOfStoppedServers() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        Domain other = survival.create("Other", 100);
        await(() -> lobby.snapshot().domain(other.id()) != null);
        survival.close();
        await(() -> !lobby.node.isOnline(SURVIVAL));
        assertEquals(new Failure.ServerOffline("survival"), failure(lobby.services.domains().rename(OWNER, town.id(), "x")));
        assertEquals(new Failure.ServerOffline("survival"), failure(lobby.services.domains().rename(
                Actor.player(DAVE, "Dave").withBypass().withScope(new AdminScope(false, Set.of(SURVIVAL))), town.id(), "x")));
        ok(lobby.services.domains().rename(NETWORK_ADMIN, town.id(), "Renamed"));
        // 校验用那台服的索引：扩大到旁边的领地里仍然不行。
        assertInstanceOf(Failure.Overlap.class, failure(lobby.services.domains().resize(NETWORK_ADMIN, town.id(),
                column(0, 0, 105, 9), null, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD)));
        ok(lobby.services.domains().delete(NETWORK_ADMIN, other.id()));
        assertEquals(Actor.Mode.STEWARD, new HistoryStore(database).lines(town.id(), 1).getFirst().mode());

        Server again = new Server(SURVIVAL);
        assertEquals("Renamed", again.snapshot().domain(town.id()).name());
        assertEquals(town.id(), again.snapshot().at(WORLD, 5, 64, 5).id());
        await(() -> lobby.node.isOnline(SURVIVAL));
        ok(lobby.services.domains().rename(OWNER, town.id(), "Back"));
        assertEquals("Back", again.snapshot().domain(town.id()).name());
    }

    @Test
    void aCrashedServerIsNoticedAndCanRestartAtOnce() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        await(() -> lobby.snapshot().domain(town.id()) != null && lobby.node.isOnline(SURVIVAL));
        survival.crash();
        await(() -> !lobby.node.isOnline(SURVIVAL));
        ok(lobby.services.domains().rename(NETWORK_ADMIN, town.id(), "Renamed"));
        Server again = new Server(SURVIVAL);
        await(() -> lobby.node.isOnline(SURVIVAL));
        ok(again.services.domains().rename(OWNER, town.id(), "Again"));
        assertFalse(again.node.isSuspended());
    }

    @Test
    void everythingStillWorksWithoutTheBus() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        await(() -> lobby.snapshot().domain(town.id()) != null && lobby.node.isOnline(SURVIVAL));
        // 只有一方断开：连着的一方也要改用数据库给它留言。
        survival.port.connected(false);
        await(() -> lobby.node.peers().stream().anyMatch(peer -> peer.id().equals(SURVIVAL) && !peer.connected()));
        ok(lobby.services.domains().rename(OWNER, town.id(), "ByDatabase"));
        assertEquals("ByDatabase", lobby.snapshot().domain(town.id()).name());
        lobby.port.connected(false);
        ok(lobby.services.domains().rename(OWNER, town.id(), "BothDown"));
        Domain during = survival.create("During", 200);
        await(() -> lobby.snapshot().domain(during.id()) != null);
        survival.port.connected(true);
        lobby.port.connected(true);
        ok(lobby.services.domains().rename(OWNER, town.id(), "Restored"));
        await(() -> same(lobby, survival));
        await(() -> {
            try {
                return network.unpublished(SURVIVAL).isEmpty() && network.unpublished(LOBBY).isEmpty();
            } catch (StoreException e) {
                throw new AssertionError(e);
            }
        });
    }

    /// 两台机器的时钟差了两分钟：在允许的范围内，修改请求不能被当成过期的。
    @Test
    void requestsSurviveAModerateClockDifference() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY, Clock.offset(Clock.systemUTC(), Duration.ofMinutes(-2)));
        Domain town = survival.create("Town", 0);
        await(() -> lobby.snapshot().domain(town.id()) != null && lobby.node.isOnline(SURVIVAL) && survival.node.isOnline(LOBBY));
        ok(lobby.services.domains().rename(OWNER, town.id(), "Slow"));
        assertEquals("Slow", survival.snapshot().domain(town.id()).name());
    }

    @Test
    void incompatibleOutboxEntriesAreNotAcknowledgedAndDomainsStillReconcile() throws Exception {
        Server lobby = new Server(LOBBY);
        var codec = new EnvelopeCodec("0123456789abcdef");
        Domain town = Fixtures.top("Town", ALICE, column(0, 0, 9, 9));
        var stored = new JdbcDomainStore(database, (_, _) -> {
            Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            UUID id = UUID.randomUUID();
            String json = "{\"v\":1,\"id\":\"" + id + "\",\"from\":\"survival\",\"at\":" + now.toEpochMilli()
                    + ",\"body\":{\"@\":\"Invalidated\",\"domains\":[],\"roles\":[],\"mail\":false}}";
            return new OutboxMessage(id, SURVIVAL, codec.sign(json) + json, now);
        });
        stored.commit(Fixtures.empty(), new Commit(ChangeSet.upsert(DomainRecord.of(town)),
                new HistoryEntry(town.id(), OWNER, "create", Instant.now())));
        assertEquals(1, network.unpublished(SURVIVAL).size());
        Server survival = new Server(SURVIVAL);
        await(() -> survival.node.rejectedCount() > 0 && lobby.snapshot().domain(town.id()) != null);
        assertTrue(same(survival, lobby));
        assertEquals(1, network.unpublished(SURVIVAL).size());
        assertTrue(network.servers().stream().allMatch(server -> server.protocol() == EnvelopeCodec.PROTOCOL));
    }

    /// 断开很久之后重新连上：旧消息不再补发，否则对方会当成时钟不准而拒收并报警。
    @Test
    void oldMessagesAreNotSentAgainAfterALongOutage() throws Exception {
        AtomicReference<Duration> offset = new AtomicReference<>(Duration.ofMinutes(-20));
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return Instant.now().plus(offset.get());
            }
        };
        Server survival = new Server(SURVIVAL, clock);
        survival.port.connected(false);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        assertEquals(1, network.unpublished(SURVIVAL).size());
        offset.set(Duration.ZERO);
        survival.port.connected(true);
        await(() -> {
            try {
                return network.unpublished(SURVIVAL).isEmpty() && lobby.snapshot().domain(town.id()) != null;
            } catch (StoreException e) {
                throw new AssertionError(e);
            }
        });
        assertEquals(0, lobby.node.rejectedCount());
    }

    @Test
    void serversConvergeAfterRandomDisconnections() throws Exception {
        Server a = new Server(SURVIVAL);
        Server b = new Server(LOBBY);
        Server c = new Server(new ServerId("creative"));
        Random random = new Random(42);
        List<Server> all = List.of(a, b, c);
        List<DomainId> ids = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            Server server = all.get(random.nextInt(3));
            if (random.nextInt(12) == 0) {
                Server cut = all.get(random.nextInt(3));
                cut.port.connected(!cut.port.connected);
            }
            List<Domain> own = server.snapshot().localRecords().stream().map(DomainRecord::domain).toList();
            if (own.size() < 5 || random.nextInt(4) == 0) {
                ids.add(server.create("d" + i, i * 20).id());
            } else if (random.nextInt(5) == 0) {
                ok(server.services.domains().delete(OWNER, own.get(random.nextInt(own.size())).id()));
            } else {
                ok(server.services.domains().rename(OWNER, own.get(random.nextInt(own.size())).id(), "r" + i));
            }
        }
        all.forEach(server -> server.port.connected(true));
        await(() -> same(a, b) && same(b, c));
        assertEquals(new HashSet<>(new JdbcDomainStore(database).loadAll()), new HashSet<>(a.snapshot().records()));
    }

    @Test
    void aStaleHomeLosesTheConflictAndCatchesUp() throws Exception {
        Server survival = new Server(SURVIVAL);
        Domain town = survival.create("Town", 0);
        // 归属服没有收到通知时，数据库里的数据已经被别人改过。
        JdbcDomainStore direct = new JdbcDomainStore(database);
        DomainSnapshot stored = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE, SURVIVAL).apply(ChangeSet.upsertAll(direct.loadAll()));
        direct.commit(stored, new Commit(ChangeSet.upsert(DomainRecord.of(town.update(Instant.now().truncatedTo(ChronoUnit.MILLIS),
                editor -> editor.name("Steward")))), new HistoryEntry(town.id(), NETWORK_ADMIN, "rename", Instant.now())));
        Result<Domain, List<Failure>> result = survival.services.domains().rename(OWNER, town.id(), "Mine").get(10, TimeUnit.SECONDS);
        if (!result.isOk()) {
            assertInstanceOf(Failure.Stale.class, result.error().getFirst());
            assertEquals("Steward", survival.snapshot().domain(town.id()).name());
            ok(survival.services.domains().rename(OWNER, town.id(), "Mine"));
        }
        assertEquals("Mine", direct.loadAll().getFirst().domain().name());
    }

    @Test
    void aWorldCanMoveToAnotherServer() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        Domain town = survival.create("Town", 0);
        Domain house = ok(survival.services.domains().create(OWNER, "House", ALICE, WORLD, box(1, 0, 1, 3, 3, 3),
                LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
        await(() -> lobby.snapshot().domain(house.id()) != null && lobby.node.isOnline(SURVIVAL));
        assertEquals(2, ok(lobby.services.relocation().relocate(NETWORK_ADMIN, List.of(town.id()), LOBBY, WORLD_2)));
        assertEquals(house.id(), lobby.snapshot().at(WORLD_2, 2, 1, 2).id());
        assertNull(survival.snapshot().at(WORLD, 2, 1, 2));
        ok(lobby.services.domains().rename(OWNER, house.id(), "Moved"));
        assertEquals(LOBBY, lobby.snapshot().domain(house.id()).server());
    }

    @Test
    void aConnectedBusThatSilentlyDropsUpdatesIsRepairedAndAcknowledged() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        await(() -> lobby.node.isOnline(SURVIVAL) && survival.node.isOnline(LOBBY));
        lobby.port.drop = true;
        Domain domain = survival.create("missing", 0);
        await(() -> lobby.snapshot().domain(domain.id()) != null);
        ok(survival.services.domains().rename(OWNER, domain.id(), "recovered"));
        await(() -> "recovered".equals(lobby.snapshot().domain(domain.id()).name()));
        await(() -> {
            try {
                return network.delta(LOBBY, 10).heads().isEmpty();
            } catch (StoreException failure) {
                throw new AssertionError(failure);
            }
        });
        assertEquals(0, lobby.node.reconcile().join());
    }

    @Test
    void theSecondServerWithTheSameIdStopsWriting() throws Exception {
        Server first = new Server(SURVIVAL);
        Domain town = first.create("Town", 0);
        Server second = new Server(SURVIVAL);
        await(second.node::isSuspended);
        assertFalse(first.node.isSuspended());
        assertEquals(new Failure.InvalidRequest("yiyundomain.failure.duplicate_server"), failure(second.services.domains().rename(OWNER, town.id(), "x")));
        ok(first.services.domains().rename(OWNER, town.id(), "y"));
    }

    @Test
    void latencyThroughTheBusIsLow() throws Exception {
        Server survival = new Server(SURVIVAL);
        Server lobby = new Server(LOBBY);
        long worst = 0;
        for (int i = 0; i < 50; i++) {
            Domain created = survival.create("d" + i, i * 20);
            long start = System.nanoTime();
            await(() -> lobby.snapshot().domain(created.id()) != null);
            worst = Math.max(worst, System.nanoTime() - start);
        }
        assertTrue(worst < Duration.ofMillis(500).toNanos(), "最慢 " + worst / 1_000_000 + " 毫秒");
    }
}
