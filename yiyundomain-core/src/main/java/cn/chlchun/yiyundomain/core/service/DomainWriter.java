/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.economy.Treasury;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.lifecycle.Holds;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.service.DomainStore.PaymentState;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/// 领地数据的唯一写入者。
///
/// 所有修改在一条专用线程上按顺序执行：基于当前快照校验 → 生成新快照 → 事务提交 → 发布 → 通知。
/// 串行执行保证"检查重叠"和"插入"之间不会插进别的修改。任何线程都可以用 [#snapshot] 无锁读取。
///
/// 有两条队列：玩家的操作总是先执行；定时处理和批量操作用 [#inBackground] 提交到后台队列，不论有多少，玩家最多等正在执行的
/// 那一组。后台的修改几个一组写进同一个事务，省下的主要是数据库每次提交时的落盘。
public final class DomainWriter {

    private static final int MAX_BURIED = 10_000;
    /// 一组后台修改希望用多久：决定玩家的操作最多被耽误多久。
    private static final long GROUP_NANOS = Duration.ofMillis(12).toNanos();
    /// 前台一直有操作时，每执行这么多个就让后台执行一组，避免后台永远轮不到。
    private static final int MAX_STREAK = 64;
    /// 代管视图多久没有用就丢弃。
    private static final long VIEW_NANOS = Duration.ofMinutes(5).toNanos();

    private final DomainStore store;
    private final Clock clock;
    private final Treasury treasury;
    private final Mailbox mailbox;
    private final System.Logger logger = System.getLogger("YiyunDomain");
    private final int capacity;
    /// 两条队列都由 `lifecycle` 保护。
    private final Deque<Runnable> queue = new ArrayDeque<>();
    private final Deque<Edit<?>> background = new ArrayDeque<>();
    private final List<CommitListener> listeners = new CopyOnWriteArrayList<>();
    private final List<CommitGate> gates = new CopyOnWriteArrayList<>();
    private final List<ReplicationListener> replicas = new CopyOnWriteArrayList<>();
    /// 离线代管时，从哪台服务器的角度执行。
    private static final ScopedValue<ServerId> PERSPECTIVE = ScopedValue.newInstance();
    /// 是否提交到后台队列。
    private static final ScopedValue<Boolean> BACKGROUND = ScopedValue.newInstance();
    private final Object lifecycle = new Object();
    private final Thread thread;
    /// 只在写线程上使用。
    private final Map<DomainId, Instant> buried = new LinkedHashMap<>();
    private int streak;
    /// 一组几个。数据库在另一台机器上时每条语句都要等网络往返，所以按实际用时调整。
    private int groupSize = 4;
    /// 代管用的视图和它对应的快照。重建一次要把全部领地重新索引，所以保留下来跟着快照一起更新。
    private @Nullable DomainSnapshot view;
    private @Nullable DomainSnapshot viewed;
    private long viewUsed;
    private boolean accepting;
    private volatile boolean uncertain;
    private volatile java.util.function.Consumer<UUID> incident = _ -> { };

    public void onIncident(java.util.function.Consumer<UUID> listener) {
        incident = Objects.requireNonNull(listener);
    }

    private volatile long lastCommitNanos;
    private volatile DomainSnapshot snapshot;

    public boolean settlementPaused() {
        return uncertain;
    }

    public void pauseForReview() {
        uncertain = true;
    }

    public Instant now() {
        return clock.instant();
    }

    public DomainWriter(DomainStore store, DomainSnapshot initial, Clock clock, int capacity) {
        this(store, initial, clock, capacity, Treasury.NONE, new Mailbox());
    }

    /// @param treasury 经济插件；没有时用 [Treasury#NONE]
    /// @param mailbox  已经加载好的收件箱
    public DomainWriter(DomainStore store, DomainSnapshot initial, Clock clock, int capacity, Treasury treasury,
                        Mailbox mailbox) {
        this.treasury = Objects.requireNonNull(treasury, "treasury");
        this.mailbox = Objects.requireNonNull(mailbox, "mailbox");
        this.store = Objects.requireNonNull(store, "store");
        this.snapshot = Objects.requireNonNull(initial, "initial");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.capacity = capacity;
        this.thread = Thread.ofPlatform().name("YiyunDomain-Writer").unstarted(this::run);
    }

    /// 一次修改：基于当前快照校验并规划，不产生副作用。
    @FunctionalInterface
    public interface Operation<T> {
        Result<Plan<T>, List<Failure>> plan(DomainSnapshot snapshot, Instant now);
    }

    /// 通过校验、等待提交的修改。内容为空表示没有实际变化，不写库。
    ///
    /// @param result 提交后从新快照取出返回给调用方的值
    public record Plan<T>(Commit commit, Function<DomainSnapshot, T> result) {

        public Plan(ChangeSet changes, HistoryEntry history, Function<DomainSnapshot, T> result) {
            this(new Commit(changes, history), result);
        }

        public Plan<T> guardQuota(UUID owner, LimitProfile limits) {
            if (limits.countScope() != LimitProfile.CountScope.NETWORK) {
                return this;
            }
            return new Plan<>(new Commit(commit.changes(), commit.effects(), commit.payments(), commit.history(), owner,
                    commit.removedFlags()), result);
        }

        /// 附带收件箱、申请或模板的变化。
        public Plan<T> with(SideEffects effects) {
            return new Plan<>(commit.with(effects), result);
        }

        /// 附带收支。金额为 0 的不记录。
        public Plan<T> with(List<Payment> payments) {
            return new Plan<>(commit.with(payments.stream().filter(payment -> !payment.amount().isZero()).toList()), result);
        }
    }

    /// 修改提交并发布之后调用，在写线程上执行，必须快速，不能访问世界。
    @FunctionalInterface
    public interface CommitListener {
        void committed(DomainSnapshot before, DomainSnapshot after, Commit commit);
    }

    /// 其他服的修改在本服生效之后调用，在写线程上执行。
    @FunctionalInterface
    public interface ReplicationListener {
        void replicated(DomainSnapshot before, DomainSnapshot after, ChangeSet changes, SideEffects effects);
    }

    /// 当前快照。任何线程都可以调用。
    public DomainSnapshot snapshot() {
        return snapshot;
    }

    public Treasury treasury() {
        return treasury;
    }

    public Mailbox mailbox() {
        return mailbox;
    }

    public void addListener(CommitListener listener) {
        listeners.add(listener);
    }

    public void addListener(ReplicationListener listener) {
        replicas.add(listener);
    }

    /// 按添加顺序执行，前一个的结果交给后一个。
    public void addGate(CommitGate gate) {
        gates.add(gate);
    }

    // ———————————————————————— 离线代管 ————————————————————————

    /// 以 `home` 的角度执行：其中提交的修改使用那台服的空间索引，并允许写入它的领地。
    <T> T stewardOf(ServerId home, Supplier<T> work) {
        return ScopedValue.where(PERSPECTIVE, home).call(work::get);
    }

    /// 当前线程正在代管的服务器。
    @Nullable ServerId perspective() {
        return PERSPECTIVE.isBound() ? PERSPECTIVE.get() : null;
    }

    /// 其中提交的修改，以及它们完成后接着提交的修改，都进入后台队列。用于定时处理和批量操作。
    public <T> T inBackground(Supplier<T> work) {
        return ScopedValue.where(BACKGROUND, true).call(work::get);
    }

    public void start() {
        synchronized (lifecycle) {
            accepting = true;
            thread.start();
        }
    }

    /// 停止接收新修改，等待队列中已有的修改执行完。后台队列里还没有开始的直接放弃：定时处理下次启动后会重新检查。
    ///
    /// @return 是否在超时之前全部执行完
    public boolean stop(Duration timeout) throws InterruptedException {
        List<Edit<?>> dropped;
        synchronized (lifecycle) {
            if (!accepting) {
                return true;
            }
            accepting = false;
            dropped = List.copyOf(background);
            background.clear();
            lifecycle.notifyAll();
        }
        dropped.forEach(Edit::reject);
        // 写线程发现不再接收、并且队列已空时自行退出。
        return thread.join(timeout);
    }

    /// 最近一次提交从开始校验到发布用了多久。
    public Duration lastCommit() {
        return Duration.ofNanos(lastCommitNanos);
    }

    public int queueLength() {
        synchronized (lifecycle) {
            return queue.size() + background.size();
        }
    }

    /// 提交一次修改。结果在写线程上完成；需要访问世界或玩家时，调用方自己切换到对应的调度器。
    public <T> CompletableFuture<Result<T, List<Failure>>> submit(Operation<T> operation) {
        Edit<T> edit = new Edit<>(operation, perspective(), new CompletableFuture<>());
        if (!(BACKGROUND.isBound() ? offerBackground(edit) : offer(() -> executeAlone(edit)))) {
            edit.reject();
        }
        return edit.future;
    }

    /// 更换快照的配置（flag 表、世界规则）。不写库。
    public CompletableFuture<Boolean> reconfigure(UnaryOperator<DomainSnapshot> change) {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        boolean queued = offer(() -> {
            try {
                snapshot = change.apply(snapshot);
                future.complete(true);
            } catch (RuntimeException e) {
                future.completeExceptionally(e);
            }
        });
        if (!queued) {
            future.complete(false);
        }
        return future;
    }

    // ———————————————————————— 应用其他服的修改 ————————————————————————

    /// 应用其他服务器已经提交的修改，不写库。重复和乱序到达都没有影响：只接受比本地新的版本。
    ///
    /// @param roles    改动过的身份
    /// @param removals 删除的领地和删除时的版本号
    /// @return 应用之后完成；有缺失或冲突、需要从数据库核对时为 `false`
    public CompletableFuture<Boolean> replicate(List<DomainRecord> upserts, Map<DomainId, Long> removals,
                                                List<RoleBook> roles, SideEffects effects) {
        return enqueue(() -> {
            ChangeSet.Builder changes = ChangeSet.builder();
            for (DomainRecord record : upserts) {
                Domain current = snapshot.domain(record.domain().id());
                if (current == null ? !buried.containsKey(record.domain().id())
                        : record.domain().version() > current.version()) {
                    changes.upsert(record);
                }
            }
            removals.forEach((id, version) -> {
                bury(id);
                if (snapshot.domain(id) != null) {
                    changes.remove(id);
                }
            });
            // 身份、收件箱、申请和模板与领地是否齐全无关，领地对不上时也先应用。
            ChangeSet.Builder books = ChangeSet.builder();
            roles.stream().filter(book -> book.version() > snapshot.roles(book.owner()).version()).forEach(books::roles);
            adopt(books.build(), SideEffects.NONE);
            mailbox.apply(effects);
            try {
                adopt(changes.build(), effects);
                return true;
            } catch (IllegalStateException e) {
                // 中间漏了别的修改，例如父领地还没有到。
                logger.log(System.Logger.Level.DEBUG, "其他服的修改暂时无法应用，改为从数据库读取：{0}", e.getMessage());
                adopt(ChangeSet.builder().build(), effects);
                return false;
            }
        });
    }

    /// 从数据库重新读取这些领地，数据库为准。在写线程上读取，不会和本服的提交交错。
    public CompletableFuture<Boolean> refresh(Collection<DomainId> ids) {
        return enqueue(() -> {
            try {
                refreshNow(ids);
                return true;
            } catch (DomainStore.StoreException | IllegalStateException e) {
                logger.log(System.Logger.Level.ERROR, "从数据库重新读取领地失败", e);
                return false;
            }
        });
    }

    private void refreshNow(Collection<DomainId> ids) throws DomainStore.StoreException {
        ChangeSet.Builder changes = ChangeSet.builder();
        Set<DomainId> found = new HashSet<>();
        for (DomainRecord record : store.load(ids)) {
            found.add(record.domain().id());
            buried.remove(record.domain().id());
            if (!record.equals(snapshot.record(record.domain().id()))) {
                changes.upsert(record);
            }
        }
        for (DomainId id : ids) {
            if (!found.contains(id) && snapshot.domain(id) != null) {
                bury(id);
                changes.remove(id);
            }
        }
        adopt(changes.build(), SideEffects.NONE);
    }

    /// 从数据库重新读取身份，数据库为准。
    ///
    /// @param owners 只读取这些玩家的
    public CompletableFuture<Boolean> refreshRoles(Collection<UUID> owners) {
        return enqueue(() -> {
            try {
                refreshRolesNow(owners);
                return true;
            } catch (DomainStore.StoreException e) {
                logger.log(System.Logger.Level.ERROR, "从数据库重新读取身份失败", e);
                return false;
            }
        });
    }

    private void refreshRolesNow(Collection<UUID> owners) throws DomainStore.StoreException {
        ChangeSet.Builder changes = ChangeSet.builder();
        for (RoleBook book : store.loadRoles(owners)) {
            if (!book.equals(snapshot.roles(book.owner()))) {
                changes.roles(book);
            }
        }
        adopt(changes.build(), SideEffects.NONE);
    }

    /// 重新加载收件箱、申请、模板和额度。
    public CompletableFuture<Boolean> refreshMail() {
        return refreshMail(null);
    }

    public CompletableFuture<Boolean> refreshMail(SideEffects.@Nullable Scope scope) {
        return enqueue(() -> {
            try {
                if (scope == null) {
                    mailbox.replace(store.loadMail());
                } else {
                    mailbox.replace(scope, store.loadMail(scope));
                }
                return true;
            } catch (DomainStore.StoreException e) {
                logger.log(System.Logger.Level.ERROR, "从数据库重新读取收件箱失败", e);
                return false;
            }
        });
    }

    private void adopt(ChangeSet changes, SideEffects effects) {
        if (changes.isEmpty() && effects.isEmpty()) {
            return;
        }
        DomainSnapshot before = snapshot;
        DomainSnapshot after = before.apply(changes);
        advance(before, after, changes);
        for (ReplicationListener listener : replicas) {
            try {
                listener.replicated(before, after, changes, effects);
            } catch (RuntimeException | LinkageError e) {
                logger.log(System.Logger.Level.ERROR, "应用其他服修改后的监听器出错", e);
            }
        }
    }

    /// 最近删除的领地：迟到的旧消息不能让它们复活。
    private void bury(DomainId id) {
        buried.put(id, clock.instant());
        if (buried.size() > MAX_BURIED) {
            buried.remove(buried.keySet().iterator().next());
        }
    }

    private CompletableFuture<Boolean> enqueue(BooleanSupplier task) {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        boolean queued = offer(() -> {
            try {
                future.complete(task.getAsBoolean());
            } catch (Throwable t) {
                future.completeExceptionally(t);
                throw t;
            }
        });
        if (!queued) {
            future.complete(false);
        }
        return future;
    }

    // ———————————————————————— 写线程 ————————————————————————

    /// 一次等待执行的修改。
    private record Edit<T>(Operation<T> operation, @Nullable ServerId steward, CompletableFuture<Result<T, List<Failure>>> future) {

        void reject() {
            future.complete(Result.err(List.of(new Failure.ServerBusy())));
        }
    }

    private static final class Charges {
        final List<Integer> withdrawn = new ArrayList<>();
        int unknown = -1;
        boolean advanced;
    }

    private record Ready<T>(Edit<T> edit, DomainSnapshot before, DomainSnapshot after, Commit commit, Charges charges,
                            Function<DomainSnapshot, T> result) {

        Commit actual() {
            if (!charges.advanced) {
                return commit;
            }
            List<Payment> payments = new ArrayList<>(commit.payments());
            for (int line = 0; line < payments.size(); line++) {
                Payment payment = payments.get(line);
                if (payment.optional() && !charges.withdrawn.contains(line)) {
                    payments.set(line, new Payment(payment.kind(), null, payment.to(), payment.amount(), payment.fee(), true));
                }
            }
            return commit.with(payments);
        }

        void complete() {
            edit.future.complete(Result.ok(result.apply(after)));
        }
    }

    /// 准备的结果。
    ///
    /// @param ready 需要写库的修改；为空时不用写库，执行 `done` 告诉调用方结果
    private record Prepared(@Nullable Ready<?> ready, Runnable done) {
    }

    private boolean offer(Runnable task) {
        synchronized (lifecycle) {
            if (!accepting || queue.size() >= capacity) {
                return false;
            }
            queue.add(task);
            lifecycle.notifyAll();
            return true;
        }
    }

    /// 后台队列不限长度：提交的一方（定时处理）在上一轮完成之前不会开始下一轮。
    private boolean offerBackground(Edit<?> edit) {
        synchronized (lifecycle) {
            if (!accepting) {
                return false;
            }
            background.add(edit);
            lifecycle.notifyAll();
            return true;
        }
    }

    private void run() {
        while (true) {
            Runnable task;
            try {
                task = take();
            } catch (InterruptedException _) {
                // 只有 stop() 能让写线程退出，中断不丢弃已经排队的修改。
                continue;
            }
            if (task == null) {
                return;
            }
            try {
                task.run();
            } catch (Throwable t) {
                logger.log(System.Logger.Level.ERROR, "写线程执行修改时出错", t);
            }
        }
    }

    /// 等待下一个任务。
    ///
    /// @return 已经停止、并且队列已空时为 `null`
    private @Nullable Runnable take() throws InterruptedException {
        synchronized (lifecycle) {
            while (queue.isEmpty() && background.isEmpty()) {
                if (!accepting) {
                    return null;
                }
                lifecycle.wait();
            }
            if (!queue.isEmpty() && (background.isEmpty() || streak < MAX_STREAK)) {
                streak = background.isEmpty() ? 0 : streak + 1;
                return queue.remove();
            }
            streak = 0;
            Edit<?> first = background.remove();
            return () -> ScopedValue.where(BACKGROUND, true).run(() -> executeGroup(first));
        }
    }

    /// 下一个可以加入当前这一组的后台修改。有玩家在等时不再增加。
    private @Nullable Edit<?> next() {
        synchronized (lifecycle) {
            Edit<?> next = background.peek();
            return queue.isEmpty() && next != null && next.steward == null ? background.remove() : null;
        }
    }

    private void executeAlone(Edit<?> edit) {
        long started = System.nanoTime();
        try {
            Prepared prepared = prepare(edit, snapshot);
            Ready<?> ready = prepared.ready;
            if (ready == null) {
                prepared.done.run();
                return;
            }
            if (!ready.commit.payments().isEmpty()) {
                store.reservePayments(List.of(ready.commit));
                Failure failure = withdraw(ready);
                if (failure != null) {
                    giveBack(ready);
                    edit.future.complete(Result.err(List.of(failure)));
                    return;
                }
            }
            try {
                store.commit(ready.before, ready.actual());
            } catch (DomainStore.ConflictException e) {
                giveBack(ready);
                edit.future.complete(Result.err(resolve(ready.before, e)));
                return;
            } catch (DomainStore.StoreException | RuntimeException e) {
                if (e instanceof DomainStore.StoreException failure && failure.uncertain()) {
                    halt(ready);
                } else {
                    giveBack(ready);
                }
                throw e;
            }
            publish(ready);
            lastCommitNanos = System.nanoTime() - started;
            ready.complete();
        } catch (DomainStore.StoreException e) {
            logger.log(System.Logger.Level.ERROR, "写入数据库失败，请核对操作流水", e);
            edit.future.complete(Result.err(List.of(new Failure.StorageError())));
        } catch (Throwable t) {
            edit.future.completeExceptionally(t);
            throw t;
        }
    }

    /// 把几个后台修改写进同一个事务。只有确认回滚且补偿成功，才允许逐个重试。
    private void executeGroup(Edit<?> first) {
        int limit = Math.min(groupSize, store.maxGroup());
        if (limit <= 1 || first.steward != null) {
            executeAlone(first);
            return;
        }
        long started = System.nanoTime();
        List<Edit<?>> edits = new ArrayList<>();
        List<Prepared> group = new ArrayList<>();
        DomainSnapshot current = snapshot;
        for (Edit<?> edit = first; edit != null;) {
            edits.add(edit);
            Prepared prepared;
            try {
                prepared = prepare(edit, current);
            } catch (Throwable t) {
                logger.log(System.Logger.Level.ERROR, "写线程执行修改时出错", t);
                CompletableFuture<?> future = edit.future;
                prepared = new Prepared(null, () -> future.completeExceptionally(t));
            }
            group.add(prepared);
            Ready<?> ready = prepared.ready;
            if (ready != null) {
                current = ready.after;
                if (affectsNext(ready.commit)) {
                    break;
                }
            }
            edit = edits.size() < limit && System.nanoTime() - started < GROUP_NANOS ? next() : null;
        }
        List<Ready<?>> writes = new ArrayList<>();
        for (Prepared prepared : group) {
            if (prepared.ready != null) {
                writes.add(prepared.ready);
            }
        }
        if (!writes.isEmpty()) {
            List<Commit> charges = writes.stream().map(Ready::commit).filter(commit -> !commit.payments().isEmpty()).toList();
            if (!charges.isEmpty()) {
                try {
                    store.reservePayments(charges);
                } catch (DomainStore.StoreException failure) {
                    logger.log(System.Logger.Level.ERROR, "无法登记扣款意图，未扣款", failure);
                    edits.forEach(edit -> edit.future.complete(Result.err(List.of(new Failure.StorageError()))));
                    return;
                }
            }
            try {
                for (Ready<?> ready : writes) {
                    if (!ready.commit.payments().isEmpty() && withdraw(ready) != null) {
                        throw new IllegalStateException("批量扣款失败，逐项复核");
                    }
                }
                store.commitAll(writes.stream().map(ready -> new DomainStore.Step(ready.before, ready.actual())).toList());
            } catch (DomainStore.StoreException | DomainStore.ConflictException | RuntimeException failure) {
                if (failure instanceof DomainStore.StoreException stored && stored.uncertain()) {
                    writes.forEach(this::halt);
                    edits.forEach(edit -> edit.future.complete(Result.err(List.of(new Failure.StorageError()))));
                    return;
                }
                logger.log(System.Logger.Level.DEBUG, "一组修改没有写入，改为逐个执行", failure);
                boolean refunded = true;
                for (Ready<?> ready : writes) {
                    refunded &= giveBack(ready);
                }
                if (refunded) {
                    edits.forEach(this::retryAlone);
                } else {
                    edits.forEach(edit -> edit.future.complete(Result.err(List.of(new Failure.StorageError()))));
                }
                return;
            }
        }
        for (Ready<?> ready : writes) {
            publish(ready);
        }
        long spent = System.nanoTime() - started;
        lastCommitNanos = spent / edits.size();
        if (spent > GROUP_NANOS && edits.size() == limit) {
            groupSize = Math.max(2, limit - Math.max(1, limit / 4));
        } else if (edits.size() == limit && spent < GROUP_NANOS * 3 / 4) {
            groupSize = Math.min(store.maxGroup(), limit + Math.max(2, limit / 2));
        }
        for (Prepared prepared : group) {
            if (prepared.ready != null) {
                prepared.ready.complete();
            } else {
                prepared.done.run();
            }
        }
    }

    private void retryAlone(Edit<?> edit) {
        try {
            executeAlone(edit);
        } catch (Throwable t) {
            logger.log(System.Logger.Level.ERROR, "写线程执行修改时出错", t);
        }
    }

    /// 后面的修改在校验时会读到收件箱、模板、额度和收款人的余额，这些要到提交之后才更新，所以有这类变化时到此为止。
    /// 只是新增通知不影响。
    private static boolean affectsNext(Commit commit) {
        SideEffects effects = commit.effects();
        return !effects.removedInbox().isEmpty() || !effects.requests().isEmpty() || !effects.removedRequests().isEmpty()
                || !effects.templates().isEmpty() || !effects.removedTemplates().isEmpty() || !effects.quotas().isEmpty()
                || commit.payments().stream().anyMatch(payment -> payment.to() != null);
    }

    private <T> Prepared prepare(Edit<T> edit, DomainSnapshot before) {
        // 数据库只保存到毫秒，内存里也用同样的精度，重启前后的数据才完全一致。
        if (uncertain) {
            return rejected(edit, List.of(new Failure.StorageError()));
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Result<Plan<T>, List<Failure>> planned = edit.operation.plan(edit.steward == null ? before : viewFrom(edit.steward), now);
        if (!planned.isOk()) {
            return rejected(edit, planned.error());
        }
        Plan<T> plan = planned.value();
        if (plan.commit().isEmpty()) {
            return new Prepared(null, () -> edit.future.complete(Result.ok(plan.result().apply(before))));
        }
        Commit commit = versioned(before, settled(before, flattened(before.flags(), plan.commit()), now), now);
        requireWritable(before, commit.changes(), edit.steward);
        for (CommitGate gate : gates) {
            Result<Commit, List<Failure>> reviewed = gate.review(before, commit);
            if (!reviewed.isOk()) {
                return rejected(edit, reviewed.error());
            }
            commit = reviewed.value();
        }
        if (plan.commit().history().action().equals("create.floors") && !plan.commit().payments().equals(commit.payments())) {
            return rejected(edit, List.of(new Failure.InvalidRequest("yiyundomain.failure.price_changed")));
        }
        try {
            for (Payment payment : commit.payments()) {
                payment.amount().minorUnits();
                payment.fee().minorUnits();
            }
        } catch (ArithmeticException invalid) {
            return rejected(edit, List.of(new Failure.StorageError()));
        }
        commit = booked(commit);
        // 先生成新快照：结构不一致会在扣款和写库之前抛出。
        DomainSnapshot after = before.apply(commit.changes());
        Ready<T> ready = new Ready<>(edit, before, after, commit, new Charges(), plan.result());
        return new Prepared(ready, ready::complete);
    }

    /// 圈地和扩大时收的钱记到这块领地上，以后按它退款。附属插件可能改过价格，所以等它们都看过之后才记。
    private static Commit booked(Commit commit) {
        String action = commit.history().action();
        if (!action.equals("create") && !action.equals("resize")) {
            return commit;
        }
        Money paid = commit.payments().stream().filter(payment -> payment.from() != null && payment.to() == null)
                .map(Payment::amount).reduce(Money.ZERO, Money::plus);
        if (paid.isZero()) {
            return commit;
        }
        ChangeSet.Builder changes = ChangeSet.builder().all(commit.changes());
        commit.changes().upserts().stream().filter(record -> record.domain().id().equals(commit.history().domain()))
                .forEach(record -> changes.upsert(record.withSpent(record.spent().plus(paid))));
        return commit.with(changes.build());
    }

    private static <T> Prepared rejected(Edit<T> edit, List<Failure> failures) {
        return new Prepared(null, () -> edit.future.complete(Result.err(failures)));
    }

    /// 写库成功之后：发布新快照、更新收件箱、付款给收款人、通知监听器。
    private void publish(Ready<?> ready) {
        Commit commit = ready.actual();
        advance(ready.before, ready.after, commit.changes());
        commit.changes().removals().forEach(this::bury);
        mailbox.apply(commit.effects());
        // 付给收款人放在提交之后：提交失败时不需要再从对方账户里扣回来。
        for (int line = 0; line < commit.payments().size(); line++) {
            Payment payment = commit.payments().get(line);
            if (payment.to() != null) {
                boolean paid = deposit(payment.to(), payment.received(), payment.kind());
                mark(ready, line, paid ? PaymentState.SETTLED : PaymentState.UNCERTAIN);
                if (!paid) { halt(ready); }
            }
        }
        for (CommitListener listener : listeners) {
            try {
                listener.committed(ready.before, ready.after, commit);
            } catch (RuntimeException | LinkageError e) {
                logger.log(System.Logger.Level.ERROR, "提交后的监听器出错", e);
            }
        }
    }

    /// 发布新快照。代管视图最近用过时一起更新。
    private void advance(DomainSnapshot before, DomainSnapshot after, ChangeSet changes) {
        DomainSnapshot current = view;
        if (current != null) {
            boolean usable = viewed == before && System.nanoTime() - viewUsed < VIEW_NANOS;
            view = usable ? current.apply(changes) : null;
            viewed = usable ? after : null;
        }
        snapshot = after;
    }

    private DomainSnapshot viewFrom(ServerId steward) {
        viewUsed = System.nanoTime();
        DomainSnapshot current = view;
        if (current == null || viewed != snapshot || !steward.equals(current.server())) {
            current = snapshot.viewFrom(steward);
            view = current;
            viewed = snapshot;
        }
        return current;
    }

    /// 由事实推导的部分：冻结状态，以及已经失效的转让提议（挂牌变了，买家收件箱里的旧条目就作废）。
    private Commit settled(DomainSnapshot before, Commit commit, Instant now) {
        ChangeSet changes = Holds.settle(before, commit.changes(), now);
        Map<UUID, RoleBook> retired = new LinkedHashMap<>();
        SideEffects.Builder effects = null;
        List<Payment> payments = null;
        for (DomainId id : touched(changes)) {
            DomainRecord previous = before.record(id);
            if (previous == null) {
                continue;
            }
            DomainRecord next = changes.upserted(id);
            Domain domain = previous.domain();
            boolean transferred = next == null || !domain.owner().equals(next.domain().owner()) || !domain.ownerSince().equals(next.domain().ownerSince());
            if (transferred || !previous.members().equals(next.members())) {
                RoleBook book = retired.get(domain.owner());
                if (book == null) { book = changes.roles().get(domain.owner()); }
                if (book == null) { book = before.book(domain.owner()); }
                if (book != null && (!book.authority().powers().isEmpty() || transferred && (!book.authority().bindings().isEmpty() || !book.authority().groups().isEmpty()))) {
                    var updated = book.authority().retire(domain, previous.members().values(), transferred ? null : next.members());
                    if (updated != book.authority()) { retired.put(domain.owner(), book.withAuthority(updated)); }
                }
            }
            if (previous.isLeased()) {
                var lease = Objects.requireNonNull(previous.rental().lease());
                boolean ended = next == null || !next.isLeased() || !lease.contractId().equals(next.rental().lease().contractId());
                if (!ended && !previous.domain().owner().equals(next.domain().owner())) {
                    effects = effects == null ? SideEffects.builder().all(commit.effects()) : effects;
                    effects.send(InboxEntry.of(lease.tenant(), Notice.of("yiyundomain.notice.landlord_changed").domain(next.domain())
                            .player("owner", next.domain().owner()), now));
                }
                if (ended && !previous.rental().plan().deposit().isZero()) {
                    effects = effects == null ? SideEffects.builder().all(commit.effects()) : effects;
                    effects.send(InboxEntry.of(lease.tenant(), Notice.of("yiyundomain.notice.deposit_return").domain(previous.domain())
                            .money("price", previous.rental().plan().deposit()), now));
                    payments = payments == null ? new ArrayList<>(commit.payments()) : payments;
                    payments.add(Payment.refund("rent.deposit.refund", lease.tenant(), previous.rental().plan().deposit()));
                }
            }
            UUID target = previous.invitedPlayer();
            if (target == null || next != null && Objects.equals(previous.sale(), next.sale()) && Objects.equals(previous.rental(), next.rental())) {
                continue;
            }
            for (InboxEntry entry : mailbox.inbox(target)) {
                if (id.equals(entry.offer())) {
                    effects = effects == null ? SideEffects.builder().all(commit.effects()) : effects;
                    effects.remove(entry);
                }
            }
        }
        if (!retired.isEmpty()) { changes = ChangeSet.builder().all(changes).roles(retired.values()).build(); }
        Commit settled = changes == commit.changes() ? commit : commit.with(changes);
        if (payments != null) {
            settled = settled.with(payments);
        }
        return effects == null ? settled : settled.with(effects.build());
    }

    private static Set<DomainId> touched(ChangeSet changes) {
        Set<DomainId> ids = new LinkedHashSet<>(changes.removals());
        changes.upserts().forEach(record -> ids.add(record.domain().id()));
        return ids;
    }

    /// 保存的规则只有具体的权限：预设、模板和附属插件给出的分类在这里展开。
    private static Commit flattened(FlagTable flags, Commit commit) {
        ChangeSet.Builder changes = null;
        for (DomainRecord record : commit.changes().upserts()) {
            DomainRecord flat = record.expandRules(flags);
            if (flat != record) {
                changes = changes == null ? ChangeSet.builder().all(commit.changes()) : changes;
                changes.upsert(flat);
            }
        }
        for (RoleBook book : commit.changes().roles().values()) {
            RoleBook flat = book.mapRules(flags::expand);
            if (flat != book) {
                changes = changes == null ? ChangeSet.builder().all(commit.changes()) : changes;
                changes.roles(flat);
            }
        }
        return changes == null ? commit : commit.with(changes.build());
    }

    /// 每条有变化的记录都必须有新的版本号：对账和冲突检查只看版本号，包括维护费排期这类不算"修改"的变化。
    private static Commit versioned(DomainSnapshot before, Commit commit, Instant now) {
        ChangeSet.Builder changes = null;
        for (DomainRecord record : commit.changes().upserts()) {
            DomainRecord previous = before.record(record.domain().id());
            if (previous != null && previous.domain().version() == record.domain().version() && !previous.equals(record)) {
                changes = changes == null ? ChangeSet.builder().all(commit.changes()) : changes;
                changes.upsert(record.withDomain(record.domain().update(record.domain().updatedAt(), _ -> { })));
            }
        }
        for (RoleBook book : commit.changes().roles().values()) {
            changes = changes == null ? ChangeSet.builder().all(commit.changes()) : changes;
            changes.roles(book.withVersion(before.roles(book.owner()).version() + 1));
        }
        return changes == null ? commit : commit.with(changes.build());
    }

    /// 只能写本服的领地；代管时只能写那台服的。违反时是程序错误，不是玩家的操作有问题。
    private static void requireWritable(DomainSnapshot before, ChangeSet changes, @Nullable ServerId steward) {
        for (DomainRecord record : changes.upserts()) {
            Domain previous = before.domain(record.domain().id());
            requireWritable(before, previous == null ? record.domain() : previous, steward);
        }
        changes.removals().forEach(id -> requireWritable(before, Objects.requireNonNull(before.domain(id)), steward));
    }

    private static void requireWritable(DomainSnapshot before, Domain domain, @Nullable ServerId steward) {
        if (steward == null ? !before.isLocal(domain) : !domain.server().equals(steward)) {
            throw new IllegalStateException("领地 " + domain.id() + " 属于 " + domain.server() + "，不能在这里修改");
        }
    }

    /// 数据库里的版本和内存不一致：重新读取，让调用方在最新的数据上重试。
    private List<Failure> resolve(DomainSnapshot before, DomainStore.ConflictException conflict)
            throws DomainStore.StoreException {
        if (!conflict.owners().isEmpty()) {
            refreshRolesNow(conflict.owners());
            return List.of(new Failure.InvalidRequest("yiyundomain.failure.roles_changed"));
        }
        refreshNow(conflict.domains());
        List<Failure> failures = new ArrayList<>();
        for (DomainId id : conflict.domains()) {
            Domain expected = before.domain(id);
            Domain actual = snapshot.domain(id);
            if (conflict.name() != null) {
                failures.add(new Failure.NameTaken(conflict.name(), id));
            } else if (actual == null) {
                failures.add(new Failure.NotFound(id));
            } else {
                failures.add(new Failure.Stale(id, expected == null ? 0 : expected.version(), actual.version()));
            }
        }
        return failures;
    }

    private void halt(Ready<?> ready) {
        uncertain = true;
        try { incident.accept(ready.commit.history().operationId()); }
        catch (RuntimeException failure) { logger.log(System.Logger.Level.ERROR, "无法持久化故障锁，重启前请人工核对", failure); }
        logger.log(System.Logger.Level.ERROR, "提交结果不确定，已暂停修改。请核对操作 {0} 和经济记录后重启。", ready.commit.history().operationId());
    }

    private boolean hasRenewalReserve(Ready<?> ready, Payment payment) {
        DomainRecord record = ready.before.record(ready.commit.history().domain());
        if (record == null || record.rental() == null || record.rental().lease() == null) {
            return true;
        }
        Money reserve = record.rental().lease().limit().reserve();
        return reserve.isZero() || treasury.balance(Objects.requireNonNull(payment.from())).compareTo(payment.amount().plus(reserve).amount()) >= 0;
    }

    private @Nullable Failure withdraw(Ready<?> ready) {
        List<Payment> payments = ready.commit.payments();
        for (int line = 0; line < payments.size(); line++) {
            Payment payment = payments.get(line);
            if (payment.from() == null) {
                continue;
            }
            try {
                if (!treasury.available()) {
                    if (!payment.optional()) {
                        return new Failure.EconomyUnavailable();
                    }
                } else if (payment.kind().equals("rent") && ready.commit.history().actor().isSystem()
                        && !hasRenewalReserve(ready, payment)) {
                    return new Failure.InsufficientFunds(payment.amount().amount(), treasury.balance(payment.from()));
                } else if (treasury.withdraw(payment.from(), payment.amount().amount())) {
                    ready.charges.withdrawn.add(line);
                    continue;
                } else if (!payment.optional()) {
                    return new Failure.InsufficientFunds(payment.amount().amount(), treasury.balance(payment.from()));
                }
                ready.charges.advanced = true;
            } catch (RuntimeException | LinkageError failure) {
                ready.charges.unknown = line;
                mark(ready, line, PaymentState.UNCERTAIN);
                logger.log(System.Logger.Level.ERROR, "经济插件扣款结果不确定，禁止自动重试，行号 " + line, failure);
                halt(ready);
                return new Failure.EconomyUnavailable();
            }
        }
        return null;
    }

    private boolean giveBack(Ready<?> ready) {
        boolean complete = ready.charges.unknown == -1;
        for (int line = 0; line < ready.commit.payments().size(); line++) {
            Payment payment = ready.commit.payments().get(line);
            if (payment.from() == null || ready.charges.unknown == line) {
                continue;
            }
            if (!ready.charges.withdrawn.contains(line)) {
                mark(ready, line, PaymentState.FAILED);
                continue;
            }
            mark(ready, line, PaymentState.REFUND_PENDING);
            boolean refunded = deposit(payment.from(), payment.amount().amount(), payment.kind());
            mark(ready, line, refunded ? PaymentState.REFUNDED : PaymentState.UNCERTAIN);
            if (!refunded) {
                halt(ready);
                complete = false;
            }
        }
        return complete;
    }

    private void mark(Ready<?> ready, int line, PaymentState state) {
        UUID operation = ready.commit.history().operationId();
        try {
            store.paymentState(operation, line, state);
        } catch (DomainStore.StoreException failure) {
            halt(ready);
            logger.log(System.Logger.Level.ERROR, "无法更新资金状态，请核对 " + operation + "/" + line + " -> " + state, failure);
        }
    }

    private boolean deposit(UUID player, BigDecimal amount, String kind) {
        try {
            if (amount.signum() == 0 || treasury.available() && treasury.deposit(player, amount)) {
                return true;
            }
        } catch (RuntimeException | LinkageError failure) {
            logger.log(System.Logger.Level.ERROR, "经济插件入账异常", failure);
        }
        logger.log(System.Logger.Level.ERROR, "请人工核对玩家 {0} 的入账：{1}（{2}）", player, amount.toPlainString(), kind);
        return false;
    }
}
