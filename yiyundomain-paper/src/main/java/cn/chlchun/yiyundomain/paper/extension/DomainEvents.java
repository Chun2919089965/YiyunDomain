/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainActor;
import cn.chlchun.yiyundomain.api.DomainMemberships;
import cn.chlchun.yiyundomain.api.DomainOperations;
import cn.chlchun.yiyundomain.api.DomainPlayers.Selection;
import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.paper.event.CancellableDomainEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainArchivedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainArchivingEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainCommittedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainCreatedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainCreatingEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainDeletedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainDeletingEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainFlagChangedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainFrozenEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainMemberChangedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainModifiedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainModifyingEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainPaymentEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainRenamedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainRenamingEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainResizedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainResizingEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainRestoredEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainRoleChangedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainTeleportFailedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainTeleportedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainTransferredEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainTransferringEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainUnfrozenEvent;
import cn.chlchun.yiyundomain.api.paper.event.PricedDomainEvent;
import cn.chlchun.yiyundomain.api.paper.event.RemoteDomainChangedEvent;
import cn.chlchun.yiyundomain.api.DomainEconomy.Phase;
import cn.chlchun.yiyundomain.api.paper.event.LeasePhaseChangedEvent;
import cn.chlchun.yiyundomain.api.paper.event.RentalEndedEvent;
import cn.chlchun.yiyundomain.api.paper.event.RentalRenewedEvent;
import cn.chlchun.yiyundomain.api.paper.event.RentalStartedEvent;
import cn.chlchun.yiyundomain.api.paper.event.RentalStartingEvent;
import cn.chlchun.yiyundomain.api.paper.event.RequestCreatingEvent;
import cn.chlchun.yiyundomain.api.paper.event.RequestResolvedEvent;
import cn.chlchun.yiyundomain.api.paper.event.RequestSubmittedEvent;
import cn.chlchun.yiyundomain.api.paper.event.SaleCancelledEvent;
import cn.chlchun.yiyundomain.api.paper.event.SaleCompletedEvent;
import cn.chlchun.yiyundomain.api.paper.event.SaleListedEvent;
import cn.chlchun.yiyundomain.api.paper.event.SalePurchasingEvent;
import cn.chlchun.yiyundomain.api.paper.event.UpkeepChargedEvent;
import cn.chlchun.yiyundomain.api.paper.event.UpkeepChargingEvent;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.CommitGate;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.bukkit.event.HandlerList;
import org.jspecify.annotations.Nullable;

/// 把领地修改变成 Bukkit 事件。
///
/// 事件由修改前后的差异得出，不依赖是哪个命令或页面发起的，所以新增的操作也自动有事件。
public final class DomainEvents implements DomainOperations, CommitGate, DomainWriter.CommitListener, DomainWriter.ReplicationListener {
    private final List<Consumer<Operation>> listeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<Creation>> creationListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<Teleport>> teleportListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<PlayerChange<Selection>>> selectionListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<PlayerChange<DomainId>>> domainListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<Presence>> presenceListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<PageOpen>> pageListeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> reloadListeners = new CopyOnWriteArrayList<>();
    private final String server;

    DomainEvents(String server) {
        this.server = server;
    }

    @Override
    public Registration onCommit(Consumer<Operation> listener) {
        return subscribe(listeners, listener);
    }

    @Override
    public Registration onCreation(Consumer<Creation> listener) {
        return subscribe(creationListeners, listener);
    }

    @Override
    public Registration onTeleport(Consumer<Teleport> listener) {
        return subscribe(teleportListeners, listener);
    }

    @Override
    public Registration onReload(Runnable listener) {
        return subscribe(reloadListeners, listener);
    }

    @Override public Registration onSelectionChange(Consumer<PlayerChange<Selection>> listener) {
        return subscribe(selectionListeners, listener);
    }

    @Override public Registration onDomainChange(Consumer<PlayerChange<DomainId>> listener) {
        return subscribe(domainListeners, listener);
    }

    @Override public Registration onPageOpen(Consumer<PageOpen> listener) { return subscribe(pageListeners, listener); }

    public boolean observesSelection() { return !selectionListeners.isEmpty(); }

    public void selectionChanged(UUID player, Optional<Selection> previous, Optional<Selection> current) {
        if (selectionListeners.isEmpty()) { return; }
        var event = new PlayerChange<>(player, previous, current);
        notifyListeners(selectionListeners, listener -> listener.accept(event));
    }

    @Override public Registration onPresence(Consumer<Presence> listener) {
        return subscribe(presenceListeners, listener);
    }

    public void presence(UUID player, PresenceCause cause, @Nullable DomainId previous, @Nullable DomainId current) {
        if (presenceListeners.isEmpty() || Objects.equals(previous, current)) { return; }
        var event = new Presence(player, server, Instant.now(), cause, Optional.ofNullable(previous), Optional.ofNullable(current));
        notifyListeners(presenceListeners, listener -> listener.accept(event));
    }

    public void domainChanged(UUID player, @Nullable DomainId previous, @Nullable DomainId current) {
        presence(player, PresenceCause.CHANGE, previous, current);
        if (domainListeners.isEmpty()) { return; }
        var event = new PlayerChange<>(player, Optional.ofNullable(previous), Optional.ofNullable(current));
        notifyListeners(domainListeners, listener -> listener.accept(event));
    }

    public void pageOpened(UUID player, String page) {
        if (pageListeners.isEmpty()) { return; }
        var event = new PageOpen(player, page);
        notifyListeners(pageListeners, listener -> listener.accept(event));
    }

    private static <T> Registration subscribe(List<T> target, T listener) {
        target.add(Objects.requireNonNull(listener));
        return new Registration() {
            private boolean closed;

            @Override
            public synchronized void close() {
                if (!closed) {
                    closed = true;
                    target.remove(listener);
                }
            }
        };
    }

    private static <T> void notifyListeners(List<T> listeners, Consumer<T> invoke) {
        for (T listener : listeners) {
            try {
                invoke.accept(listener);
            } catch (RuntimeException | LinkageError failure) {
                System.getLogger("YiyunDomain").log(System.Logger.Level.ERROR, "附属监听器执行失败", failure);
            }
        }
    }

    public void reloaded() { notifyListeners(reloadListeners, Runnable::run); }

    void stop() {
        listeners.clear();
        creationListeners.clear();
        teleportListeners.clear();
        reloadListeners.clear();
        selectionListeners.clear();
        domainListeners.clear();
        presenceListeners.clear();
        pageListeners.clear();
    }

    private Context context(Commit commit) {
        var history = commit.history();
        Actor actor = history.actor();
        var origin = actor.origin();
        Source source = actor.isSystem() ? Source.SYSTEM : actor.plugin() != null ? Source.PLUGIN
                : actor.player() == null ? Source.CONSOLE : actor.bypassChecks() ? Source.ADMINISTRATOR : Source.PLAYER;
        return new Context(history.operationId(), actor(commit), history.action(), server, origin == null ? server : origin.value(),
                actor.mode().name(), history.at(), source);
    }

    public boolean observesTeleports() {
        return !teleportListeners.isEmpty() || isHeard(DomainTeleportedEvent.getHandlerList())
                || isHeard(DomainTeleportFailedEvent.getHandlerList());
    }

    public void teleport(UUID operation, UUID player, DomainId domain, String origin, String target, TeleportResult result) {
        boolean success = result == TeleportResult.ARRIVED;
        boolean bukkit = isHeard(success ? DomainTeleportedEvent.getHandlerList() : DomainTeleportFailedEvent.getHandlerList());
        if (!bukkit && teleportListeners.isEmpty()) {
            return;
        }
        Teleport teleport = new Teleport(operation, player, domain, origin, target, Instant.now(), result);
        notifyListeners(teleportListeners, listener -> listener.accept(teleport));
        if (bukkit) {
            try {
                if (success) {
                    new DomainTeleportedEvent(teleport).callEvent();
                } else {
                    new DomainTeleportFailedEvent(teleport).callEvent();
                }
            } catch (RuntimeException | LinkageError failure) {
                System.getLogger("YiyunDomain").log(System.Logger.Level.ERROR, "传送结果事件分发失败", failure);
            }
        }
    }

    /// 一块领地修改前后的记录。
    private record Change(@Nullable DomainRecord before, @Nullable DomainRecord after) {

        Domain domain() {
            return Objects.requireNonNull(after != null ? after : before).domain();
        }

        Revision revision(boolean includeFlags) {
            List<MemberChange> members = memberChanges();
            return new Revision(Optional.ofNullable(before).map(DomainRecord::domain), Optional.ofNullable(after).map(DomainRecord::domain),
                    members, includeFlags ? flagChanges(members) : List.of());
        }

        private List<FlagChange> flagChanges(List<MemberChange> members) {
            if (before == null || after == null) {
                return List.of();
            }
            Domain old = before.domain();
            Domain now = after.domain();
            List<FlagChange> result = new ArrayList<>();
            compare(result, FlagTarget.GUEST, Optional.empty(), old.guestPermissions(), now.guestPermissions());
            compare(result, FlagTarget.ENVIRONMENT, Optional.empty(), old.environmentPermissions(), now.environmentPermissions());
            for (MemberChange member : members) {
                compare(result, FlagTarget.MEMBER, Optional.of(member.playerId()),
                        member.previous().map(DomainMemberships.Member::overrides).orElse(Map.of()),
                        member.current().map(DomainMemberships.Member::overrides).orElse(Map.of()));
            }
            return result;
        }

        private static void compare(List<FlagChange> result, FlagTarget target, Optional<UUID> member,
                                    Map<FlagKey, TriState> before, Map<FlagKey, TriState> after) {
            if (before == after) {
                return;
            }
            before.forEach((key, previous) -> {
                TriState current = after.getOrDefault(key, TriState.INHERIT);
                if (current != previous) {
                    result.add(new FlagChange(target, member, key, previous, current));
                }
            });
            after.forEach((key, current) -> {
                if (!before.containsKey(key)) {
                    result.add(new FlagChange(target, member, key, TriState.INHERIT, current));
                }
            });
        }

        private List<MemberChange> memberChanges() {
            if (before != null && after != null && before.members() == after.members() && before.rental() == after.rental()) {
                return List.of();
            }
            List<MemberChange> result = new ArrayList<>();
            if (before != null) {
                for (var previous : before.residents()) {
                    var current = after == null ? null : after.resident(previous.player());
                    if (!previous.equals(current)) {
                        result.add(new MemberChange(previous.player(), Optional.of(People.member(previous)),
                                Optional.ofNullable(current).map(People::member)));
                    }
                }
            }
            if (after != null) {
                for (var current : after.residents()) {
                    if (before == null || before.resident(current.player()) == null) {
                        result.add(new MemberChange(current.player(), Optional.empty(), Optional.of(People.member(current))));
                    }
                }
            }
            return result;
        }
    }

    private static boolean isHeard(HandlerList handlers) {
        return handlers.getRegisteredListeners().length > 0;
    }

    private static final HandlerList[] BEFORE = {
            DomainCreatingEvent.getHandlerList(), DomainDeletingEvent.getHandlerList(), DomainArchivingEvent.getHandlerList(),
            SalePurchasingEvent.getHandlerList(), DomainTransferringEvent.getHandlerList(), RentalStartingEvent.getHandlerList(),
            UpkeepChargingEvent.getHandlerList(), DomainResizingEvent.getHandlerList(), DomainRenamingEvent.getHandlerList(),
            DomainModifyingEvent.getHandlerList(), RequestCreatingEvent.getHandlerList()
    };

    private static final HandlerList[] AFTER = {
            DomainDeletedEvent.getHandlerList(), DomainRenamedEvent.getHandlerList(),
            DomainResizedEvent.getHandlerList(), DomainTransferredEvent.getHandlerList(), DomainArchivedEvent.getHandlerList(),
            DomainRestoredEvent.getHandlerList(), DomainFrozenEvent.getHandlerList(), DomainUnfrozenEvent.getHandlerList(),
            RentalStartedEvent.getHandlerList(), RentalEndedEvent.getHandlerList(), RentalRenewedEvent.getHandlerList(),
            LeasePhaseChangedEvent.getHandlerList(),
            SaleListedEvent.getHandlerList(), SaleCompletedEvent.getHandlerList(), SaleCancelledEvent.getHandlerList(),
            UpkeepChargedEvent.getHandlerList(), DomainModifiedEvent.getHandlerList()
    };

    private static boolean heard(HandlerList[] handlers) {
        for (HandlerList list : handlers) {
            if (isHeard(list)) {
                return true;
            }
        }
        return false;
    }

    private static List<Change> changes(DomainSnapshot before, ChangeSet changes) {
        List<Change> list = new ArrayList<>();
        changes.removals().forEach(id -> {
            DomainRecord old = before.record(id);
            if (old != null) {
                list.add(new Change(old, null));
            }
        });
        changes.upserts().forEach(record -> list.add(new Change(before.record(record.domain().id()), record)));
        return list;
    }

    private static DomainActor actor(Commit commit) {
        Actor actor = commit.history().actor();
        String name = actor.name().length() > 32 ? actor.name().substring(0, 32) : actor.name();
        return new DomainActor(actor.player(), name.isBlank() ? "?" : name, actor.bypassChecks());
    }

    // ———————————————————————— 修改之前 ————————————————————————

    @Override
    public Result<Commit, List<Failure>> review(DomainSnapshot before, Commit commit) {
        if (!heard(BEFORE)) {
            return Result.ok(commit);
        }
        Context context = context(commit);
        String action = commit.history().action();
        Commit current = commit;
        for (Change change : changes(before, commit.changes())) {
            CancellableDomainEvent event = before(change, context, action, current);
            if (event == null) {
                continue;
            }
            event.callEvent();
            if (event.isCancelled()) {
                return cancelled(event.reason());
            }
            if (event instanceof PricedDomainEvent priced) {
                if (action.equals("create.floors")) {
                    if (priced.price().compareTo(Objects.requireNonNull(change.after()).spent().amount()) != 0) {
                        return Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.price_changed")));
                    }
                } else {
                    current = priced(current, priced.price());
                }
            }
        }
        for (DomainRequest request : commit.effects().requests()) {
            Domain domain = before.domain(request.domain());
            if (request.status() == DomainRequest.Status.PENDING && domain != null && isHeard(RequestCreatingEvent.getHandlerList())) {
                RequestCreatingEvent event = new RequestCreatingEvent(domain, context, People.describe(request));
                event.callEvent();
                if (event.isCancelled()) {
                    return cancelled(event.reason());
                }
            }
        }
        return Result.ok(current);
    }

    private static Result<Commit, List<Failure>> cancelled(String reason) {
        return Result.err(List.of(new Failure.Cancelled(reason)));
    }

    /// 服务器收取的那一笔。
    private static @Nullable Payment charge(Commit commit) {
        return commit.payments().stream().filter(payment -> payment.from() != null && payment.to() == null).findFirst().orElse(null);
    }

    private static BigDecimal price(Commit commit) {
        Payment charge = charge(commit);
        return charge == null ? BigDecimal.ZERO : charge.amount().amount();
    }

    private static Commit priced(Commit commit, BigDecimal price) {
        Payment charge = charge(commit);
        Money amount = new Money(price);
        if (charge == null) {
            UUID payer = commit.history().actor().player();
            if (amount.isZero() || payer == null || commit.history().actor().skips("economy")) {
                return commit;
            }
            List<Payment> payments = new ArrayList<>(commit.payments());
            payments.add(Payment.charge(commit.history().action(), payer, amount));
            return commit.with(payments);
        }
        return charge.amount().equals(amount) ? commit : commit.with(commit.payments().stream()
                .map(payment -> payment == charge ? new Payment(charge.kind(), charge.from(), null, amount, Money.ZERO, charge.optional())
                        : payment).filter(payment -> !payment.amount().isZero()).toList());
    }

    private static @Nullable CancellableDomainEvent before(Change change, Context context, String action, Commit commit) {
        DomainRecord old = change.before();
        DomainRecord now = change.after();
        if (old == null) {
            return !isHeard(DomainCreatingEvent.getHandlerList()) ? null
                    : new DomainCreatingEvent(change.domain(), context, action.equals("create.floors")
                            ? Objects.requireNonNull(now).spent().amount() : price(commit));
        }
        Domain domain = old.domain();
        if (now == null) {
            return isHeard(DomainDeletingEvent.getHandlerList()) ? new DomainDeletingEvent(domain, context) : null;
        }
        Domain next = now.domain();
        if (domain.state().isInWorld() && !next.state().isInWorld()) {
            return isHeard(DomainArchivingEvent.getHandlerList()) ? new DomainArchivingEvent(domain, context) : null;
        }
        if (!next.owner().equals(domain.owner())) {
            if (action.equals("sale")) {
                return isHeard(SalePurchasingEvent.getHandlerList())
                        ? new SalePurchasingEvent(domain, context, next.owner(), salePrice(old)) : null;
            }
            return isHeard(DomainTransferringEvent.getHandlerList()) ? new DomainTransferringEvent(domain, context, next.owner()) : null;
        }
        if (!old.isLeased() && now.isLeased()) {
            Rental lease = Objects.requireNonNull(now.rental());
            return !isHeard(RentalStartingEvent.getHandlerList()) ? null : new RentalStartingEvent(domain, context,
                    Objects.requireNonNull(lease.tenant()), commit.payments().stream().map(payment -> payment.amount().amount())
                            .reduce(BigDecimal.ZERO, BigDecimal::add), Objects.requireNonNull(lease.expiresAt()));
        }
        Payment charge = charge(commit);
        if (charge != null && charge.kind().equals("upkeep")) {
            return isHeard(UpkeepChargingEvent.getHandlerList())
                    ? new UpkeepChargingEvent(domain, context, price(commit), Objects.requireNonNull(charge.from())) : null;
        }
        if (!action.equals(DomainService.REGION_RENAME) && !next.shape().equals(domain.shape())) {
            return isHeard(DomainResizingEvent.getHandlerList())
                    ? new DomainResizingEvent(domain, context, price(commit), next.shape()) : null;
        }
        if (!next.name().equals(domain.name())) {
            return isHeard(DomainRenamingEvent.getHandlerList()) ? new DomainRenamingEvent(domain, context, next.name()) : null;
        }
        // 冻结、恢复和自动处理不能取消，否则会反复重试。
        return context.isSystemOperation() || next.state() != domain.state()
                || !isHeard(DomainModifyingEvent.getHandlerList()) ? null : new DomainModifyingEvent(domain, context, action);
    }

    private static BigDecimal salePrice(DomainRecord record) {
        return record.sale() == null ? BigDecimal.ZERO : record.sale().price().amount();
    }

    // ———————————————————————— 修改之后 ————————————————————————

    @Override
    public void committed(DomainSnapshot before, DomainSnapshot after, Commit commit) {
        boolean aggregate = !listeners.isEmpty() || isHeard(DomainCommittedEvent.getHandlerList());
        boolean lifecycle = heard(AFTER);
        boolean flags = isHeard(DomainFlagChangedEvent.getHandlerList());
        boolean members = isHeard(DomainMemberChangedEvent.getHandlerList());
        boolean roles = !commit.changes().roles().isEmpty() && isHeard(DomainRoleChangedEvent.getHandlerList());
        boolean payments = !commit.payments().isEmpty() && isHeard(DomainPaymentEvent.getHandlerList());
        boolean requests = !commit.effects().requests().isEmpty()
                && (isHeard(RequestSubmittedEvent.getHandlerList()) || isHeard(RequestResolvedEvent.getHandlerList()));
        boolean creations = !creationListeners.isEmpty() || isHeard(DomainCreatedEvent.getHandlerList());
        if (!aggregate && !lifecycle && !flags && !members && !roles && !payments && !requests) {
            if (creations) {
                Context creationContext = null;
                for (DomainRecord record : commit.changes().upserts()) {
                    if (before.record(record.domain().id()) == null) {
                        if (creationContext == null) {
                            creationContext = context(commit);
                        }
                        created(record.domain(), creationContext);
                    }
                }
            }
            return;
        }
        Context context = context(commit);
        List<Revision> revisions = aggregate ? new ArrayList<>() : List.of();
        if (lifecycle || aggregate || flags || members || creations) {
            for (Change change : changes(before, commit.changes())) {
                Domain domain = change.domain();
                if (change.before() == null) {
                    if (creations) {
                        created(domain, context);
                    }
                } else if (lifecycle) {
                    after(change, context, commit);
                }
                if (aggregate || flags || members) {
                    Revision revision = change.revision(aggregate || flags);
                    if (aggregate) {
                        revisions.add(revision);
                    }
                    if (members && !revision.created() && !revision.deleted()) {
                        for (MemberChange member : revision.members()) {
                            new DomainMemberChangedEvent(domain, context, member).callEvent();
                        }
                    }
                    if (flags) {
                        for (FlagChange flag : revision.flags()) {
                            new DomainFlagChangedEvent(domain, context, flag).callEvent();
                        }
                    }
                }
            }
        }
        List<RoleChange> roleChanges = aggregate || roles ? roleChanges(before, commit) : List.of();
        if (roles) {
            for (RoleChange change : roleChanges) {
                new DomainRoleChangedEvent(context, change).callEvent();
            }
        }
        List<PaymentDetail> ledger = aggregate || payments ? ledger(commit) : List.of();
        if (payments) {
            for (PaymentDetail payment : ledger) {
                new DomainPaymentEvent(context, commit.history().domain(), payment).callEvent();
            }
        }
        List<DomainMemberships.Request> submitted = aggregate ? new ArrayList<>() : List.of();
        if (requests || aggregate) {
            for (DomainRequest request : commit.effects().requests()) {
                var detail = People.describe(request);
                if (aggregate) {
                    submitted.add(detail);
                }
                Domain domain = before.domain(request.domain());
                if (domain != null && requests) {
                    if (request.isPending()) {
                        fire(RequestSubmittedEvent.getHandlerList(), () -> new RequestSubmittedEvent(domain, context, detail));
                    } else {
                        fire(RequestResolvedEvent.getHandlerList(), () -> new RequestResolvedEvent(domain, context, detail));
                    }
                }
            }
        }
        if (aggregate) {
            var operation = new Operation(context, commit.history().domain(), revisions, commit.changes().roles().keySet(),
                    roleChanges, submitted, ledger);
            notifyListeners(listeners, listener -> listener.accept(operation));
            if (isHeard(DomainCommittedEvent.getHandlerList())) {
                new DomainCommittedEvent(operation).callEvent();
            }
        }
    }

    private static List<RoleChange> roleChanges(DomainSnapshot before, Commit commit) {
        if (commit.changes().roles().isEmpty()) {
            return List.of();
        }
        List<RoleChange> result = new ArrayList<>();
        commit.changes().roles().forEach((owner, current) -> {
            var previous = before.roles(owner);
            for (var role : previous.roles()) {
                var next = current.find(role.id());
                if (!role.equals(next)) {
                    result.add(new RoleChange(owner, role.id().value(), Optional.of(People.role(role)),
                            Optional.ofNullable(next).map(People::role)));
                }
            }
            for (var role : current.roles()) {
                if (previous.find(role.id()) == null) {
                    result.add(new RoleChange(owner, role.id().value(), Optional.empty(), Optional.of(People.role(role))));
                }
            }
        });
        return result;
    }

    private static List<PaymentDetail> ledger(Commit commit) {
        if (commit.payments().isEmpty()) {
            return List.of();
        }
        List<PaymentDetail> result = new ArrayList<>(commit.payments().size());
        for (Payment payment : commit.payments()) {
            result.add(new PaymentDetail(result.size(), payment.kind(), Optional.ofNullable(payment.from()),
                    Optional.ofNullable(payment.to()), payment.amount().amount(), payment.fee().amount(),
                    payment.received(), payment.optional()));
        }
        return result;
    }

    private static void fire(HandlerList handlers, Supplier<DomainEvent> event) {
        if (isHeard(handlers)) {
            event.get().callEvent();
        }
    }

    private void created(Domain domain, Context context) {
        if (!creationListeners.isEmpty()) {
            Creation creation = new Creation(context, domain);
            notifyListeners(creationListeners, listener -> listener.accept(creation));
        }
        fire(DomainCreatedEvent.getHandlerList(), () -> new DomainCreatedEvent(domain, context));
    }

    private void after(Change change, Context context, Commit commit) {
        DomainRecord old = Objects.requireNonNull(change.before());
        DomainRecord now = change.after();
        Domain domain = change.domain();
        if (now == null) {
            fire(DomainDeletedEvent.getHandlerList(), () -> new DomainDeletedEvent(domain, context));
            return;
        }
        Domain previous = old.domain();
        boolean told = false;
        if (!previous.name().equals(domain.name())) {
            fire(DomainRenamedEvent.getHandlerList(), () -> new DomainRenamedEvent(domain, context, previous.name()));
            told = true;
        }
        if (!commit.history().action().equals(DomainService.REGION_RENAME) && !previous.shape().equals(domain.shape())) {
            fire(DomainResizedEvent.getHandlerList(), () -> new DomainResizedEvent(domain, context, previous.shape()));
            told = true;
        }
        if (!previous.owner().equals(domain.owner())) {
            fire(DomainTransferredEvent.getHandlerList(), () -> new DomainTransferredEvent(domain, context, previous.owner()));
            told = true;
        }
        told |= state(previous, domain, context);
        told |= trade(old, now, context, commit);
        Payment charge = charge(commit);
        if (charge != null && charge.kind().startsWith("upkeep") && commit.history().domain().equals(domain.id())) {
            fire(UpkeepChargedEvent.getHandlerList(), () -> new UpkeepChargedEvent(domain, context,
                    Objects.requireNonNull(charge.from()), charge.amount().amount()));
            told = true;
        }
        if (!told) {
            fire(DomainModifiedEvent.getHandlerList(), () -> new DomainModifiedEvent(domain, context, commit.history().action()));
        }
    }

    private static boolean state(Domain previous, Domain domain, Context context) {
        if (previous.state().isInWorld() && !domain.state().isInWorld()) {
            fire(DomainArchivedEvent.getHandlerList(), () -> new DomainArchivedEvent(domain, context));
            return true;
        }
        if (!previous.state().isInWorld() && domain.state().isInWorld()) {
            fire(DomainRestoredEvent.getHandlerList(), () -> new DomainRestoredEvent(domain, context));
            return true;
        }
        Set<FreezeReason> added = minus(domain.freezeReasons(), previous.freezeReasons());
        Set<FreezeReason> lifted = minus(previous.freezeReasons(), domain.freezeReasons());
        if (!added.isEmpty()) {
            fire(DomainFrozenEvent.getHandlerList(), () -> new DomainFrozenEvent(domain, context, added));
        }
        if (!lifted.isEmpty()) {
            fire(DomainUnfrozenEvent.getHandlerList(), () -> new DomainUnfrozenEvent(domain, context, lifted));
        }
        return !added.isEmpty() || !lifted.isEmpty();
    }

    private static Set<FreezeReason> minus(Set<FreezeReason> all, Set<FreezeReason> removed) {
        return all.stream().filter(reason -> !removed.contains(reason)).collect(Collectors.toUnmodifiableSet());
    }

    private static boolean trade(DomainRecord old, DomainRecord now, Context context, Commit commit) {
        Domain domain = now.domain();
        boolean told = false;
        Rental before = old.rental();
        Rental after = now.rental();
        UUID oldTenant = before == null ? null : before.tenant();
        UUID tenant = after == null ? null : after.tenant();
        if (before != null && after != null && before.lease() != null && after.lease() != null
                && before.lease().contractId().equals(after.lease().contractId()) && before.lease().phase() != after.lease().phase()) {
            fire(LeasePhaseChangedEvent.getHandlerList(), () -> new LeasePhaseChangedEvent(domain, context,
                    after.lease().contractId(), after.lease().tenant(), Phase.valueOf(before.lease().phase().name()),
                    Phase.valueOf(after.lease().phase().name())));
            told = true;
        }
        if (oldTenant != null && !oldTenant.equals(tenant)) {
            fire(RentalEndedEvent.getHandlerList(), () -> new RentalEndedEvent(domain, context, oldTenant));
            told = true;
        }
        if (tenant != null && after != null && after.expiresAt() != null) {
            Instant until = after.expiresAt();
            if (!tenant.equals(oldTenant)) {
                fire(RentalStartedEvent.getHandlerList(), () -> new RentalStartedEvent(domain, context, tenant, until));
                told = true;
            } else if (!until.equals(Objects.requireNonNull(before).expiresAt())) {
                fire(RentalRenewedEvent.getHandlerList(), () -> new RentalRenewedEvent(domain, context, tenant, until));
                told = true;
            }
        }
        if (now.sale() != null && !now.sale().equals(old.sale())) {
            BigDecimal price = now.sale().price().amount();
            fire(SaleListedEvent.getHandlerList(), () -> new SaleListedEvent(domain, context, price));
            told = true;
        } else if (old.sale() != null && now.sale() == null) {
            if (commit.history().action().equals("sale") && !old.domain().owner().equals(domain.owner())) {
                fire(SaleCompletedEvent.getHandlerList(), () -> new SaleCompletedEvent(domain, context, old.domain().owner(), salePrice(old)));
            } else {
                fire(SaleCancelledEvent.getHandlerList(), () -> new SaleCancelledEvent(domain, context));
            }
            told = true;
        }
        return told;
    }

    // ———————————————————————— 其他服的修改 ————————————————————————

    @Override
    public void replicated(DomainSnapshot before, DomainSnapshot after, ChangeSet changes, SideEffects effects) {
        if (!isHeard(RemoteDomainChangedEvent.getHandlerList())) {
            return;
        }
        for (Change change : changes(before, changes)) {
            new RemoteDomainChangedEvent(change.before() == null ? null : change.before().domain(),
                    change.after() == null ? null : change.after().domain()).callEvent();
        }
    }
}
