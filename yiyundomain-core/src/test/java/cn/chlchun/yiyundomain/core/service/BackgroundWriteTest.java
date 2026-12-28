/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.flags;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.TestTreasury;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// 后台队列：玩家的操作优先，后台的修改成组写库，一个失败不影响其他的。
class BackgroundWriteTest {

    private static final int GROUP = 4;

    private static final class GroupStore implements DomainStore {
        /// 每个事务里的操作名。
        final List<List<String>> transactions = new CopyOnWriteArrayList<>();
        volatile CountDownLatch gate = new CountDownLatch(0);
        /// 包含这个操作的事务会失败。
        volatile String poison = "";
        volatile boolean uncertain;
        final List<PaymentState> states = new CopyOnWriteArrayList<>();

        @Override
        public void paymentState(java.util.UUID operation, int line, PaymentState state) {
            states.add(state);
        }

        @Override
        public List<DomainRecord> loadAll() {
            return List.of();
        }

        @Override
        public void commit(DomainSnapshot before, Commit commit) throws StoreException {
            commitAll(List.of(new Step(before, commit)));
        }

        @Override
        public int maxGroup() {
            return GROUP;
        }

        @Override
        public void commitAll(List<Step> steps) throws StoreException {
            try {
                gate.await();
            } catch (InterruptedException e) {
                throw new StoreException("interrupted", e);
            }
            List<String> actions = steps.stream().map(step -> step.commit().history().action()).toList();
            if (actions.contains(poison)) {
                throw new StoreException("poisoned", null, uncertain);
            }
            transactions.add(actions);
        }
    }

    private final GroupStore store = new GroupStore();
    private final TestTreasury bank = new TestTreasury();
    private DomainWriter writer;

    @BeforeEach
    void start() {
        start(DomainSnapshot.empty(flags(), WorldRules.NONE, SERVER));
    }

    private void start(DomainSnapshot initial) {
        writer = new DomainWriter(store, initial, Clock.fixed(NOW, ZoneOffset.UTC), 64, bank, new Mailbox());
        writer.start();
        bank.set(ALICE, "100");
        bank.set(BOB, "100");
    }

    @AfterEach
    void stop() throws InterruptedException {
        store.gate.countDown();
        assertTrue(writer.stop(Duration.ofSeconds(10)));
    }

    /// 新建一块领地并付费。
    private CompletableFuture<Result<Domain, List<Failure>>> buy(String name, Payment payment) {
        return writer.submit((snapshot, now) -> {
            if (snapshot.byName(name).isPresent()) {
                return Result.err(List.of(new Failure.NameTaken(name, snapshot.byName(name).get().id())));
            }
            Domain domain = top(name, ALICE, column(0, 0, 9, 9));
            return Result.ok(new DomainWriter.Plan<>(new Commit(ChangeSet.upsert(DomainRecord.of(domain)),
                    new HistoryEntry(domain.id(), Actor.system(), name, now)), after -> after.domain(domain.id()))
                    .with(List.of(payment)));
        });
    }

    private static Payment fee() {
        return Payment.charge("fee", ALICE, Money.of("10"));
    }

    private List<CompletableFuture<Result<Domain, List<Failure>>>> background(String... names) {
        return writer.inBackground(() -> {
            List<CompletableFuture<Result<Domain, List<Failure>>>> all = new ArrayList<>();
            for (String name : names) {
                all.add(buy(name, fee()));
            }
            return all;
        });
    }

    /// 让写线程停在一个事务里，直到打开 `gate`。
    private CompletableFuture<?> block() throws InterruptedException {
        store.gate = new CountDownLatch(1);
        CompletableFuture<?> blocked = buy("first", fee());
        while (writer.queueLength() > 0) {
            Thread.sleep(1);
        }
        return blocked;
    }

    private void balance(String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(bank.balance(ALICE)), () -> bank.balance(ALICE).toString());
    }

    @Test
    void anUnknownCommitDoesNotRefundOrRetry() {
        store.poison = "unknown";
        store.uncertain = true;
        assertFalse(background("unknown").getFirst().join().isOk());
        assertFalse(buy("retry", fee()).join().isOk());
        assertTrue(store.transactions.isEmpty());
        assertTrue(store.states.isEmpty());
        balance("90");
    }

    @Test
    void anUnknownWithdrawalIsNeverRepeatedOrRefunded() {
        bank.failAfterWithdrawal();
        assertFalse(background("unknown").getFirst().join().isOk());
        assertFalse(buy("retry", fee()).join().isOk());
        assertTrue(store.transactions.isEmpty());
        assertEquals(List.of(DomainStore.PaymentState.UNCERTAIN), store.states);
        balance("90");
    }

    @Test
    void invalidCurrencyIsRejectedBeforeWithdrawal() {
        for (String amount : List.of("0.001", "92233720368547758.08")) {
            assertFalse(buy("invalid", Payment.charge("fee", ALICE, Money.of(amount))).join().isOk());
        }
        assertTrue(store.transactions.isEmpty());
        balance("100");
    }

    @Test
    void playersGoFirstAndBackgroundWorkSharesTransactions() throws InterruptedException {
        block();
        List<CompletableFuture<Result<Domain, List<Failure>>>> later = background("a", "b", "c", "d", "e");
        CompletableFuture<Result<Domain, List<Failure>>> player = buy("player", fee());
        store.gate.countDown();
        later.forEach(future -> assertTrue(future.join().isOk()));
        assertTrue(player.join().isOk());
        assertEquals(List.of(List.of("first"), List.of("player"), List.of("a", "b", "c", "d"), List.of("e")), store.transactions);
        assertEquals(7, writer.snapshot().size());
        balance("30");
    }

    @Test
    void aFailingEditInAGroupOnlyFailsItself() throws InterruptedException {
        store.poison = "b";
        List<List<String>> notified = new CopyOnWriteArrayList<>();
        writer.addListener((DomainWriter.CommitListener) (before, after, commit) ->
                notified.add(List.of(commit.history().action(), before.size() + ">" + after.size())));
        block();
        // 第二个 a 的名称已经被同一组里的第一个占用。
        List<CompletableFuture<Result<Domain, List<Failure>>>> later = background("a", "a", "b", "c");
        store.gate.countDown();
        assertTrue(later.get(0).join().isOk());
        assertInstanceOf(Failure.NameTaken.class, later.get(1).join().error().getFirst());
        assertEquals(List.of(new Failure.StorageError()), later.get(2).join().error());
        assertTrue(later.get(3).join().isOk());
        assertEquals(List.of(List.of("first", "0>1"), List.of("a", "1>2"), List.of("c", "2>3")), notified);
        // 整组失败时扣掉的钱全部退回，之后只有成功的两个和最初的一个付了钱。
        balance("70");
    }

    @Test
    void anUnaffordableEditDoesNotAbortItsGroup() throws InterruptedException {
        bank.set(ALICE, "25");
        block();
        List<CompletableFuture<Result<Domain, List<Failure>>>> later = background("a", "b", "c");
        store.gate.countDown();
        assertTrue(later.get(0).join().isOk());
        assertInstanceOf(Failure.InsufficientFunds.class, later.get(1).join().error().getFirst());
        assertInstanceOf(Failure.InsufficientFunds.class, later.get(2).join().error().getFirst());
        balance("5");
    }

    @Test
    void aGroupEndsAfterSomeoneIsPaid() throws InterruptedException {
        bank.set(BOB, "0");
        block();
        List<CompletableFuture<Result<Domain, List<Failure>>>> later = writer.inBackground(() -> List.of(
                buy("rent", Payment.transfer("rent", ALICE, BOB, Money.of("20"), Money.ZERO)),
                buy("bill", Payment.charge("bill", BOB, Money.of("20")))));
        store.gate.countDown();
        // Bob 用刚收到的租金付账，和逐个执行的结果一样。
        later.forEach(future -> assertTrue(future.join().isOk(), () -> future.join().toString()));
        assertEquals(List.of(List.of("first"), List.of("rent"), List.of("bill")), store.transactions);
    }

    /// 排在同一组里，说明后续修改走的也是后台队列。一组最多用几毫秒，机器忙时可能只装得下一个，所以多试几次。
    @Test
    void followUpsOfBackgroundEditsStayInTheBackground() {
        for (int round = 0; round < 20; round++) {
            String first = "b" + round;
            String second = "c" + round;
            bank.set(ALICE, "100");
            CompletableFuture<Result<Domain, List<Failure>>> last = background("a" + round).getFirst().thenCompose(_ -> {
                buy(first, fee());
                return buy(second, fee());
            });
            assertTrue(last.join().isOk());
            if (store.transactions.contains(List.of(first, second))) {
                return;
            }
        }
        throw new AssertionError(store.transactions.toString());
    }

    @Test
    void stoppingFinishesPlayersAndDropsWaitingBackgroundWork() throws Exception {
        CompletableFuture<?> blocked = block();
        List<CompletableFuture<Result<Domain, List<Failure>>>> later = background("a", "b");
        CompletableFuture<Result<Domain, List<Failure>>> player = buy("player", fee());
        Thread stopping = Thread.ofVirtual().start(() -> {
            try {
                writer.stop(Duration.ofSeconds(10));
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        });
        later.forEach(future -> assertEquals(List.of(new Failure.ServerBusy()), future.join().error()));
        assertFalse(blocked.isDone());
        store.gate.countDown();
        stopping.join();
        assertTrue(player.join().isOk());
        assertEquals(List.of(new Failure.ServerBusy()), buy("late", fee()).join().error());
    }

    /// 代管视图跟着快照更新，而不是停留在第一次建立时的样子。
    @Test
    void theStewardViewFollowsEveryChange() throws InterruptedException {
        writer.stop(Duration.ofSeconds(10));
        ServerId away = new ServerId("away");
        Domain remote = top("remote", ALICE, column(0, 0, 9, 9)).update(NOW, editor -> editor.place(away, WORLD));
        start(DomainSnapshot.empty(flags(), WorldRules.NONE, SERVER).apply(ChangeSet.upsert(DomainRecord.of(remote))));
        DomainService service = new DomainService(writer, SERVER, DomainRules.defaults());
        Services.create(service, NOW);
        Actor console = Actor.console("test");
        DomainId id = remote.id();
        assertTrue(resize(service, console, id, 19).isOk());
        // 另一台服务器的新领地通过同步到达。
        Domain neighbour = top("neighbour", BOB, column(40, 0, 49, 9)).update(NOW, editor -> editor.place(away, WORLD));
        assertTrue(writer.replicate(List.of(DomainRecord.of(neighbour)), Map.of(), List.of(),
                SideEffects.NONE).join());
        // 本服在同一位置的领地不影响那台服。
        assertTrue(service.create(console, "local", BOB, WORLD, column(20, 0, 30, 9), LimitProfile.UNLIMITED,
                WorldBounds.OVERWORLD).join().isOk());
        assertTrue(resize(service, console, id, 29).isOk());
        assertInstanceOf(Failure.Overlap.class, resize(service, console, id, 45).error().getFirst());
        assertTrue(writer.replicate(List.of(), Map.of(neighbour.id(), 9L), List.of(),
                SideEffects.NONE).join());
        assertTrue(resize(service, console, id, 45).isOk());
    }

    private static Result<Domain, List<Failure>> resize(DomainService service, Actor actor, DomainId id, int width) {
        return service.resize(actor, id, column(0, 0, width, 9), null, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).join();
    }
}
