package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/// 业务通知不持久化、不重放，回调不保证在玩家线程。不要在回调中阻塞等待或直接访问世界。
public interface DomainOperations {
    Registration onCommit(Consumer<Operation> listener);
    Registration onCreation(Consumer<Creation> listener);
    Registration onTeleport(Consumer<Teleport> listener);
    Registration onReload(Runnable listener);

    record PlayerChange<T>(UUID player, Optional<T> previous, Optional<T> current) {}
    enum PresenceCause { JOIN, CHANGE, QUIT }
    record Presence(UUID player, String server, Instant at, PresenceCause cause,
                    Optional<DomainId> previous, Optional<DomainId> current) {}

    default Registration onPresence(Consumer<Presence> listener) { throw new UnsupportedOperationException(); }
    record PageOpen(UUID player, String page) {}

    default Registration onSelectionChange(Consumer<PlayerChange<DomainPlayers.Selection>> listener) {
        throw new UnsupportedOperationException();
    }

    default Registration onDomainChange(Consumer<PlayerChange<DomainId>> listener) {
        throw new UnsupportedOperationException();
    }

    default Registration onPageOpen(Consumer<PageOpen> listener) { throw new UnsupportedOperationException(); }

    default Registration onRevision(BiConsumer<Context, Revision> listener) {
        Objects.requireNonNull(listener);
        return onCommit(operation -> operation.revisions().forEach(revision -> listener.accept(operation.context(), revision)));
    }

    default Registration onMemberChange(BiConsumer<Context, Revision> listener) {
        Objects.requireNonNull(listener);
        return onRevision((context, revision) -> {
            if (!revision.members().isEmpty()) { listener.accept(context, revision); }
        });
    }

    default Registration onFlagChange(BiConsumer<Context, Revision> listener) {
        Objects.requireNonNull(listener);
        return onRevision((context, revision) -> {
            if (!revision.flags().isEmpty()) { listener.accept(context, revision); }
        });
    }

    /// 成功提交后按领地通知区域变更，包括新建、删除和区域改名。
    default Registration onShapeChange(Consumer<ShapeChange> listener) {
        Objects.requireNonNull(listener);
        return onCommit(operation -> {
            for (Revision revision : operation.revisions()) {
                var regions = revision.regionChanges();
                if (!regions.isEmpty()) { listener.accept(new ShapeChange(operation.context(), revision, regions)); }
            }
        });
    }

    /// 监听玩家本人每次成功圈地，包含子领地与批量楼层。首次奖励等去重状态由接入方保存。
    default Registration onPersonalCreation(Consumer<Creation> listener) {
        Objects.requireNonNull(listener);
        return onCreation(creation -> {
            if (creation.isPersonalCreation()) {
                listener.accept(creation);
            }
        });
    }

    enum Source { PLAYER, ADMINISTRATOR, CONSOLE, PLUGIN, SYSTEM }

    record Context(UUID operationId, DomainActor actor, String action, String serverId, String origin,
                   String mode, Instant timestamp, Source source) {
        public boolean isPlayerInitiated() { return source == Source.PLAYER && actor.player() != null && !actor.bypassChecks(); }
        public boolean isAdministrator() { return source == Source.ADMINISTRATOR || source == Source.CONSOLE; }
        public boolean isPluginOperation() { return source == Source.PLUGIN; }
        public boolean isSystemOperation() { return source == Source.SYSTEM; }
        public boolean isRemote() { return !serverId.equals(origin); }
        public boolean isImported() { return action.equals("import"); }
        public boolean isRestored() { return action.equals("restore") || action.equals("rewind") || action.equals("recycle.restore"); }
        public boolean isNormalCreation() { return action.equals("create") || action.equals("create.floors"); }
        public boolean isPersonalCreation(UUID owner) {
            return isNormalCreation() && isPlayerInitiated() && owner.equals(actor.player());
        }
    }

    record Creation(Context context, DomainView domain) {
        public boolean isPersonalCreation() { return context.isPersonalCreation(domain.owner()); }
    }

    enum TeleportResult {
        ARRIVED, CANCELLED, MOVED, SUPERSEDED, OFFLINE, UNAVAILABLE, UNSAFE, DENIED, PAYMENT_FAILED,
        SERVER_OFFLINE, STORAGE_FAILED, TIMED_OUT, FAILED
    }

    record Teleport(UUID operationId, UUID playerId, DomainId domainId, String origin, String target,
                    Instant timestamp, TeleportResult result) {
        public boolean successful() { return result == TeleportResult.ARRIVED; }
        public boolean crossServer() { return !origin.equals(target); }
    }

    record MemberChange(UUID playerId, Optional<DomainMemberships.Member> previous, Optional<DomainMemberships.Member> current) {
        public boolean joined() { return previous.isEmpty(); }
        public boolean removed() { return current.isEmpty(); }
        public boolean roleChanged() {
            return previous.isPresent() && current.isPresent()
                    && (!previous.get().role().equals(current.get().role()) || previous.get().manager() != current.get().manager());
        }
    }

    enum FlagTarget { GUEST, ENVIRONMENT, MEMBER }
    record FlagChange(FlagTarget target, Optional<UUID> member, FlagKey flag, TriState previous, TriState current) {}

    record RoleChange(UUID owner, String id, Optional<DomainRoles.Role> previous, Optional<DomainRoles.Role> current) {
        public boolean created() { return previous.isEmpty(); }
        public boolean deleted() { return current.isEmpty(); }
    }

    record PaymentDetail(int index, String kind, Optional<UUID> payer, Optional<UUID> receiver, BigDecimal amount,
                         BigDecimal fee, BigDecimal received, boolean optional) {
        public boolean refund() { return payer.isEmpty() || kind.endsWith(".refund"); }
    }

    record RegionChange(int id, Optional<RegionView> previous, Optional<RegionView> current) {
        public boolean added() { return previous.isEmpty(); }
        public boolean removed() { return current.isEmpty(); }
    }

    record ShapeChange(Context context, Revision revision, List<RegionChange> regions) {
        public ShapeChange { regions = List.copyOf(regions); }
    }

    record Revision(Optional<DomainView> previous, Optional<DomainView> current, List<MemberChange> members, List<FlagChange> flags) {
        public Revision {
            members = List.copyOf(members);
            flags = List.copyOf(flags);
        }
        public DomainId domainId() { return current.or(() -> previous).orElseThrow().id(); }
        public boolean created() { return previous.isEmpty(); }
        public boolean deleted() { return current.isEmpty(); }

        public List<RegionChange> regionChanges() {
            if (previous.map(DomainView::shape).equals(current.map(DomainView::shape))) { return List.of(); }
            var changes = new ArrayList<RegionChange>();
            var before = new LinkedHashMap<Integer, RegionView>();
            previous.ifPresent(domain -> domain.shape().regions().forEach(part -> before.put(part.id(), part)));
            current.ifPresent(domain -> {
                for (RegionView part : domain.shape().regions()) {
                    var prior = before.remove(part.id());
                    if (!part.equals(prior)) {
                        changes.add(new RegionChange(part.id(), Optional.ofNullable(prior), Optional.of(part)));
                    }
                }
            });
            before.forEach((id, part) -> changes.add(new RegionChange(id, Optional.of(part), Optional.empty())));
            return List.copyOf(changes);
        }
    }

    record Operation(Context context, DomainId subject, List<Revision> revisions, Set<UUID> roleOwners,
                     List<RoleChange> roles, List<DomainMemberships.Request> requests, List<PaymentDetail> payments) {
        public Operation {
            revisions = List.copyOf(revisions);
            roleOwners = Set.copyOf(roleOwners);
            roles = List.copyOf(roles);
            requests = List.copyOf(requests);
            payments = List.copyOf(payments);
        }
    }
}
