/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.permission.ManagementAccess;
import cn.chlchun.yiyundomain.api.result.Failure.LimitExceeded.Limit;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// 玩家自己的身份。
class RoleServiceTest {

    private static final RoleId BUILDER = new RoleId("builder");
    private static final UUID EVE = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final RuleSet BUILD = RuleSet.builder().allow(BuiltinFlags.BUILD).build();

    private static final class MemoryStore implements DomainStore {
        /// 放进来的身份册视为别的服务器刚写进数据库的。
        final Deque<RoleBook> elsewhere = new ArrayDeque<>();

        @Override
        public List<DomainRecord> loadAll() {
            return List.of();
        }

        @Override
        public List<RoleBook> loadRoles(@Nullable Collection<UUID> owners) {
            List<RoleBook> books = List.copyOf(elsewhere);
            elsewhere.clear();
            return books;
        }

        @Override
        public void commit(DomainSnapshot before, Commit commit) throws ConflictException {
            if (!elsewhere.isEmpty()) {
                throw new ConflictException(Set.of(elsewhere.getFirst().owner()));
            }
        }
    }

    private final MemoryStore store = new MemoryStore();
    private DomainWriter writer;
    private DomainService service;
    private RoleService roles;
    private SaleService sales;

    @BeforeEach
    void start() {
        writer = new DomainWriter(store, Fixtures.empty(), Clock.fixed(NOW, ZoneOffset.UTC), 16);
        service = new DomainService(writer, SERVER, DomainRules.defaults());
        Services services = Services.create(service, NOW);
        roles = services.roles();
        sales = services.sales();
        writer.start();
    }

    @AfterEach
    void stop() throws InterruptedException {
        assertTrue(writer.stop(Duration.ofSeconds(10)));
    }

    private static Actor actor(UUID player) {
        return Actor.player(player, player.toString());
    }

    private static <T> T ok(CompletableFuture<Result<T, List<Failure>>> future) {
        Result<T, List<Failure>> result = future.join();
        assertTrue(result.isOk(), result::toString);
        return result.value();
    }

    private static void fails(String reason, CompletableFuture<? extends Result<?, List<Failure>>> future) {
        assertEquals(List.of(new Failure.InvalidRequest("yiyundomain.failure." + reason)), future.join().error());
    }

    private Domain create(UUID owner, String name, int x) {
        return ok(service.create(actor(owner), name, owner, WORLD, column(x, 0, x + 9, 9), LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
    }

    /// 某块领地里的子领地。
    private Domain create(UUID owner, String name, int x, int from, int to) {
        return ok(service.create(actor(owner), name, owner, WORLD, column(x + from, from, x + to, to), LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
    }

    private void add(Domain domain, UUID owner, UUID player, @Nullable RoleId role) {
        ok(service.addMember(actor(owner), domain.id(), player, null, role, LimitProfile.UNLIMITED));
    }

    @Test
    void delegatedConstructionDoesNotConveyOwnershipOrGuestRuleEditing() {
        Domain town = create(ALICE, "town", 0);
        add(town, ALICE, CAROL, BUILDER);
        ok(roles.authority(actor(ALICE), 0, current -> current.power(BUILDER.value(), Management.CHILD_CREATE, TriState.ALLOW)));
        var shape = column(1, 1, 4, 4);
        assertFalse(service.create(actor(CAROL), "self", CAROL, WORLD, shape, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).join().isOk());
        assertFalse(service.create(actor(CAROL), "open", ALICE, WORLD, shape, BUILD, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD).join().isOk());
        Domain child = ok(service.create(actor(CAROL), "child", ALICE, WORLD, shape, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD));
        assertEquals(town.id(), child.parentId());
        assertEquals(ALICE, child.owner());
    }

    @Test
    void personalAuthorityCannotOutliveMembershipOrBeReplayed() {
        Domain town = create(ALICE, "town", 0);
        add(town, ALICE, CAROL, BUILDER);
        String key = Authority.personal(town, writer.snapshot().member(town.id(), CAROL));
        var granted = ok(roles.authority(actor(ALICE), 0, current -> current.power(key, Management.INVITE, TriState.ALLOW)));
        assertTrue(ManagementAccess.allows(writer.snapshot(), town, CAROL, Management.INVITE));
        fails("invalid_authority", roles.authority(actor(ALICE), 0, current -> current));
        ok(service.removeMember(actor(ALICE), town.id(), CAROL));
        var retired = writer.snapshot().roles(ALICE);
        assertTrue(retired.version() > granted.version());
        assertFalse(retired.authority().powers().containsKey(key));
        fails("invalid_authority", roles.authority(actor(ALICE), retired.version(), current -> granted.authority()));
        add(town, ALICE, CAROL, BUILDER);
        assertFalse(ManagementAccess.allows(writer.snapshot(), town, CAROL, Management.INVITE));
    }

    @Test
    void newOwnerCanCreateAnEmptyTeamWithoutLandButCannotExceedTheirProfile() {
        var team = new Authority.Team(UUID.randomUUID(), "建筑队_1", Map.of());
        var saved = ok(roles.authority(actor(ALICE), 0, current -> current.update(team, false)));
        assertEquals(team, writer.snapshot().roles(ALICE).authority().team(team.key()));
        assertTrue(saved.authority().teamNameTaken("建筑队_1", null));
        assertFalse(saved.authority().teamNameTaken("建筑队_1", team.id()));
        assertFalse(Authority.Team.validName("team one"));
        roles.quotas(_ -> new cn.chlchun.yiyundomain.core.rules.AccessLimits(0, 256, 64, 256, 1024, 27, true, true, true, 43200));
        fails("access_limit", roles.authority(actor(ALICE), saved.version(), current -> current.update(
                new Authority.Team(UUID.randomUUID(), "另一队", Map.of()), false)));
        assertEquals(saved, writer.snapshot().roles(ALICE));
        ok(roles.authority(actor(ALICE), saved.version(), current -> current.update(team, true)));
    }

    @Test
    void movingOneDomainBetweenGroupsUpdatesGrantsAtomicallyAndRejectsStaleChanges() {
        var town = create(ALICE, "town", 0);
        var farm = create(ALICE, "farm", 40);
        var plot = Authority.Plot.of(town);
        var first = new Authority.Estate(UUID.randomUUID(), "Town", 1, Set.of(plot, Authority.Plot.of(farm)));
        var second = new Authority.Estate(UUID.randomUUID(), "Park", 1, Set.of());
        var grant = new Authority.Binding(null, 0, first.id(), "player:" + BOB, BUILDER, null, Long.MAX_VALUE);
        var saved = ok(roles.authority(actor(ALICE), 0, current -> current.update(first, false).update(second, false).grant(List.of(grant))));
        assertTrue(builds(BOB, 2));
        assertTrue(saved.authority().groupNameTaken("TOWN", null));
        var moved = ok(roles.authority(actor(ALICE), saved.version(), current -> current.withGroups(plot, Set.of(second.id()))));
        assertEquals(Set.of(second.id()), moved.authority().groupsOf(plot));
        assertEquals(2, moved.authority().group(first.id()).version());
        assertEquals(2, moved.authority().group(second.id()).version());
        assertFalse(builds(BOB, 2));
        assertTrue(builds(BOB, 42));
        fails("invalid_authority", roles.authority(actor(ALICE), saved.version(), current -> current.withGroups(plot, Set.of())));
        fails("invalid_authority", roles.authority(actor(ALICE), moved.version(), current -> current.withGroups(plot, Set.of(UUID.randomUUID()))));
        fails("invalid_authority", roles.authority(actor(ALICE), moved.version(), current -> current.withGroups(
                new Authority.Plot(town.id(), plot.since() + 1), Set.of(first.id()))));
        assertEquals(moved, writer.snapshot().roles(ALICE));
    }

    @Test
    void transferRetainsGameRulesButNotManagementOrTeams() {
        Domain town = create(ALICE, "town", 0);
        add(town, ALICE, CAROL, BUILDER);
        ok(service.setMemberManager(actor(ALICE), town.id(), CAROL, true));
        var team = new Authority.Team(UUID.randomUUID(), "staff", Map.of(EVE, Long.MAX_VALUE));
        ok(roles.authority(actor(ALICE), 0, current -> current.update(team, false).bind(town, team.key(), BUILDER)));
        ok(roles.authority(actor(BOB), 0, current -> current.power(BUILDER.value(), Management.INVITE, TriState.ALLOW)));
        ok(sales.assign(Actor.console("test"), town.id(), BOB, true));
        var snapshot = writer.snapshot();
        assertTrue(snapshot.roles(ALICE).authority().bindings().isEmpty());
        assertFalse(snapshot.member(town.id(), CAROL).manager());
        assertFalse(ManagementAccess.allows(snapshot, snapshot.domain(town.id()), CAROL, Management.INVITE));
        assertTrue(builds(CAROL, 2));
    }

    @Test
    void groupsFollowBothRostersAndRetireOnTransferWithoutRevokingIndependentGrants() {
        Domain town = create(ALICE, "town", 0);
        Domain farm = create(ALICE, "farm", 40);
        var team = new Authority.Team(UUID.randomUUID(), "crew", Map.of(BOB, Long.MAX_VALUE));
        var group = new Authority.Estate(UUID.randomUUID(), "district", 1, Set.of(Authority.Plot.of(town)));
        var grant = new Authority.Binding(null, 0, group.id(), team.key(), BUILDER, null, Long.MAX_VALUE);
        fails("invalid_authority", roles.authority(actor(BOB), 0, current -> current.update(group, false)));
        var first = ok(roles.authority(actor(ALICE), 0, current -> current.update(team, false).update(group, false).grant(List.of(grant))));
        assertTrue(builds(BOB, 2));
        assertFalse(builds(BOB, 42));
        var changed = new Authority.Estate(group.id(), "north", 2, Set.of(Authority.Plot.of(farm)));
        var second = ok(roles.authority(actor(ALICE), first.version(), current -> current.update(changed, false)
                .update(team.member(CAROL, Long.MAX_VALUE), false).bind(farm, team.key(), BUILDER)));
        assertFalse(builds(BOB, 2));
        assertTrue(builds(CAROL, 42));
        var partial = second.authority().restrictedTo(Set.of(Authority.Plot.of(town)));
        assertTrue(partial.groups().isEmpty());
        assertTrue(partial.bindings().isEmpty());
        assertTrue(partial.teams().isEmpty());
        assertEquals(second.authority(), second.authority().restrictedTo(Set.of(Authority.Plot.of(farm))));
        fails("invalid_authority", roles.authority(actor(ALICE), second.version(), current -> current.update(group, true)));
        var third = ok(roles.authority(actor(ALICE), second.version(), current -> current.revoke(grant)));
        assertTrue(builds(BOB, 42));
        ok(roles.authority(actor(ALICE), third.version(), current -> current.grant(List.of(grant)).update(team.member(BOB, 0), false)));
        assertFalse(builds(BOB, 42));
        ok(sales.assign(Actor.console("test"), farm.id(), EVE, true));
        var retired = writer.snapshot().roles(ALICE).authority();
        assertTrue(retired.group(group.id()).plots().isEmpty());
        assertEquals(List.of(grant), retired.bindings());
        assertTrue(retired.update(retired.group(group.id()), true).bindings().isEmpty());
        assertFalse(builds(BOB, 42));
    }

    @Test
    void quickGrantRejectsForeignDomainsSpecialFlagsExpiredAndUnknownConditions() {
        Domain town = create(ALICE, "town", 0);
        Domain foreign = create(BOB, "farm", 40);
        String player = "player:" + CAROL;
        var valid = Authority.Binding.at(town, player, null, BuiltinFlags.BUILD_BREAK, Long.MAX_VALUE);
        for (var invalid : List.of(Authority.Binding.at(town, player, null, BuiltinFlags.GRANT_FLIGHT, Long.MAX_VALUE),
                Authority.Binding.at(foreign, player, BUILDER, null, Long.MAX_VALUE),
                Authority.Binding.at(town, player, BUILDER, null, 1),
                Authority.Binding.at(town, "permission:unlisted", BUILDER, null, Long.MAX_VALUE))) {
            assertFalse(roles.authority(actor(ALICE), 0, current -> current.grant(List.of(valid, invalid))).join().isOk());
            assertFalse(builds(CAROL, 2));
        }
        ok(roles.authority(actor(ALICE), 0, current -> current.grant(List.of(valid))));
        assertTrue(builds(CAROL, 2));
        assertNull(writer.snapshot().member(town.id(), CAROL));
        assertFalse(ManagementAccess.allows(writer.snapshot(), town, CAROL, Management.INVITE));
    }

    private boolean builds(UUID player, int x) {
        return writer.snapshot().checkPrivilege(WORLD, x, 1, 1, player, writer.snapshot().flags().requireId(BuiltinFlags.BUILD_BREAK));
    }

    private MemberRole role(UUID owner, RoleId id) {
        return writer.snapshot().roles(owner).find(id);
    }

    /// 改一次身份，主人的每一块领地、继承成员的子领地都立刻生效，别人的领地不受影响。
    @Test
    void editingARoleAffectsEveryDomainOfItsOwner() {
        Domain first = create(ALICE, "first", 0);
        Domain second = create(ALICE, "second", 20);
        create(ALICE, "inner", 0, 1, 3);
        Domain other = create(BOB, "other", 40);
        add(first, ALICE, CAROL, BUILDER);
        add(second, ALICE, CAROL, BUILDER);
        add(other, BOB, CAROL, BUILDER);
        assertTrue(builds(CAROL, 2) && builds(CAROL, 21) && builds(CAROL, 41));
        ok(roles.setRules(actor(ALICE), BUILDER, List.of(BuiltinFlags.BUILD), TriState.INHERIT));
        assertFalse(builds(CAROL, 2) || builds(CAROL, 8) || builds(CAROL, 21));
        assertTrue(builds(CAROL, 41));
        assertEquals(1, writer.snapshot().roles(ALICE).version());
        assertEquals(2, RoleService.uses(writer.snapshot(), ALICE, BUILDER));
    }

    @Test
    void rolesAreCreatedRenamedAndLimited() {
        MemberRole worker = ok(roles.create(actor(ALICE), "工人", "minecraft:brick", BUILD, 4));
        Domain town = create(ALICE, "town", 0);
        add(town, ALICE, BOB, worker.id());
        assertTrue(builds(BOB, 1));
        assertEquals(List.of(new Failure.LimitExceeded(Limit.ROLES, 4, 4)),
                roles.create(actor(ALICE), "再来", "minecraft:brick", BUILD, 4).join().error());
        fails("role_exists", roles.rename(actor(ALICE), BUILDER, "工人"));
        fails("role_exists", roles.rename(actor(ALICE), BUILDER, "Manager"));
        assertInstanceOf(Failure.NameInvalid.class, roles.rename(actor(ALICE), BUILDER, "<red>x").join().error().getFirst());
        assertInstanceOf(Failure.NameInvalid.class, roles.rename(actor(ALICE), BUILDER, "#friend").join().error().getFirst());
        ok(roles.rename(actor(ALICE), BUILDER, "泥瓦匠"));
        assertEquals("泥瓦匠", role(ALICE, BUILDER).name());
        assertEquals("builder", role(BOB, BUILDER).stock(), "别人的身份不变");
        fails("no_role", roles.rename(actor(BOB), worker.id(), "偷改"));
    }

    /// 删除后成员留在领地里，按访客处理；恢复自带身份后又有权限，自己新建的不受影响。
    @Test
    void deletedRolesLeaveVisitorsBehindAndCanBeRestored() {
        Domain town = create(ALICE, "town", 0);
        add(town, ALICE, BOB, BUILDER);
        MemberRole own = ok(roles.create(actor(ALICE), "own", "minecraft:brick", BUILD, 9));
        ok(roles.delete(actor(ALICE), BUILDER));
        assertNotNull(writer.snapshot().member(town.id(), BOB));
        assertFalse(builds(BOB, 1));
        ok(roles.restore(actor(ALICE)));
        assertTrue(builds(BOB, 1));
        assertEquals(own, writer.snapshot().roles(ALICE).roles().getLast());
    }

    @Test
    void newcomersGetTheRoleTheOwnerChose() {
        Domain town = create(ALICE, "town", 0);
        MemberRole worker = ok(roles.create(actor(ALICE), "worker", "minecraft:brick", BUILD, 9));
        ok(roles.setNewcomer(actor(ALICE), worker.id()));
        add(town, ALICE, BOB, null);
        assertEquals(worker.id(), writer.snapshot().member(town.id(), BOB).role());
        ok(roles.delete(actor(ALICE), worker.id()));
        assertEquals(RoleId.VISITOR, writer.snapshot().roles(ALICE).newcomer());
        add(town, ALICE, CAROL, null);
        assertNull(writer.snapshot().member(town.id(), CAROL).role());
        fails("no_role", roles.setNewcomer(actor(ALICE), worker.id()));
    }

    /// 转让时带走用到的身份：和对方的一样就直接用，不一样就加进去，成员的权限不变。
    @Test
    void transferringADomainCarriesTheRolesInUse() {
        Domain town = create(ALICE, "town", 0);
        MemberRole worker = ok(roles.create(actor(ALICE), "worker", "minecraft:brick", BUILD, 9));
        ok(roles.create(actor(ALICE), "unused", "minecraft:brick", BUILD, 9));
        ok(roles.create(actor(BOB), "worker", "minecraft:brick", RuleSet.EMPTY, 4));
        add(town, ALICE, CAROL, worker.id());
        add(town, ALICE, DAVE, new RoleId("friend"));
        // 出租中的子领地，出租人的成员也一起带走，租约结束后照旧。
        Domain flat = create(ALICE, "flat", 0, 1, 3);
        add(flat, ALICE, EVE, worker.id());
        ok(service.setSettings(actor(ALICE), flat.id(), DomainSettings.INDEPENDENT));
        writer.submit((snapshot, now) -> Result.ok(new DomainWriter.Plan<>(ChangeSet.upsert(snapshot.record(flat.id()).withRental(
                Rental.terms(flat.id(), Money.of("1"), Duration.ofDays(7), 4, true, null, 2, false)
                        .with(Lease.starting(CAROL, RuleSet.EMPTY, now, now.plus(Duration.ofDays(1)), false)))), HistoryEntry.none(now), _ -> true))).join();
        ok(sales.assign(Actor.console("test"), town.id(), BOB, true));
        RoleBook book = writer.snapshot().roles(BOB);
        assertEquals(List.of("worker", "worker-2"), book.roles().stream().skip(3).map(MemberRole::name).toList());
        assertEquals(book.roles().getLast().id(), writer.snapshot().member(town.id(), CAROL).role());
        assertEquals(new RoleId("friend"), writer.snapshot().member(town.id(), DAVE).role());
        assertTrue(builds(CAROL, 9));
        assertFalse(builds(DAVE, 9));
        assertEquals("worker-2", writer.snapshot().role(writer.snapshot().record(flat.id()).members().get(EVE)).name());
    }

    /// 同步来的身份只接受更新的版本；别的服务器先改过时重新读取，并告诉玩家重试。
    @Test
    void rolesFollowOtherServers() {
        RoleBook remote = writer.snapshot().roles(ALICE).without(BUILDER).withVersion(3);
        assertTrue(writer.replicate(List.of(), Map.of(), List.of(remote), SideEffects.NONE).join());
        assertNull(role(ALICE, BUILDER));
        assertTrue(writer.replicate(List.of(), Map.of(), List.of(remote.withRoles(List.of()).withVersion(2)),
                SideEffects.NONE).join());
        assertEquals(remote, writer.snapshot().roles(ALICE));
        store.elsewhere.add(remote.withNewcomer(RoleId.VISITOR).withVersion(4));
        fails("roles_changed", roles.rename(actor(ALICE), new RoleId("friend"), "pal"));
        assertEquals(4, writer.snapshot().roles(ALICE).version());
        ok(roles.rename(actor(ALICE), new RoleId("friend"), "pal"));
        assertEquals(5, writer.snapshot().roles(ALICE).version());
    }
}
