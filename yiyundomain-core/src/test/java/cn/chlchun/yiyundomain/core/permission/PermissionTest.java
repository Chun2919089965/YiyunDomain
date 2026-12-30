/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.CAROL;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.DAVE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.Management;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.Decision.Reason;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/// 判定顺序的逐项验证。每个断言同时检查编译结果和解释结果一致。
class PermissionTest {

    private final FlagTable flags = Fixtures.flags();
    private final int build = flags.requireId(BuiltinFlags.BUILD);
    private final int place = flags.requireId(BuiltinFlags.BUILD_PLACE);
    private final int chest = flags.requireId(BuiltinFlags.CONTAINER_CHEST);
    private final int enter = flags.requireId(BuiltinFlags.MOVEMENT_ENTER);
    private final int tnt = flags.requireId(BuiltinFlags.EXPLOSION_TNT);

    @Test
    void ownerHasEverythingAndGuestsUseFlagDefaults() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        DomainSnapshot s = Fixtures.snapshot(town);
        assertPrivilege(s, 50, 50, ALICE, build, true, Reason.OWNER);
        assertPrivilege(s, 50, 50, BOB, build, false, Reason.FLAG_DEFAULT);
        assertPrivilege(s, 50, 50, BOB, enter, true, Reason.FLAG_DEFAULT);
        assertEnvironment(s, 50, 50, tnt, false, Reason.FLAG_DEFAULT);
    }

    @Test
    void wildernessAllowsUnlessWorldRulesDeny() {
        DomainSnapshot s = Fixtures.snapshot(top("town", ALICE, column(0, 0, 99, 99)));
        assertPrivilege(s, 500, 500, BOB, build, true, Reason.WILDERNESS);
        DomainSnapshot protectedWorld = s.apply(ChangeSet.builder()
                .worldRules(WORLD, new WorldRules(RuleSet.builder().deny(BuiltinFlags.BUILD).build(), RuleSet.EMPTY))
                .build());
        assertPrivilege(protectedWorld, 500, 500, BOB, place, false, Reason.WORLD_DEFAULT);
        assertPrivilege(protectedWorld, 500, 500, BOB, chest, true, Reason.WILDERNESS);
        assertPrivilege(protectedWorld, 50, 50, BOB, build, false, Reason.FLAG_DEFAULT);
    }

    @Test
    void memberOverrideStacksOnTopOfTheRole() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        RoleId builders = new RoleId("builder");
        Member bob = Member.of(town.id(), BOB, NOW).withRole(builders);
        Member carol = Member.of(town.id(), CAROL, NOW).withRole(builders)
                .withOverrides(RuleSet.builder().deny(BuiltinFlags.BUILD_PLACE).build());
        DomainSnapshot s = Fixtures.snapshot(DomainRecord.of(town).withMember(bob).withMember(carol));
        assertPrivilege(s, 1, 1, BOB, place, true, Reason.ROLE_RULE);
        assertPrivilege(s, 1, 1, CAROL, place, false, Reason.MEMBER_OVERRIDE);
        assertPrivilege(s, 1, 1, CAROL, flags.requireId(BuiltinFlags.BUILD_BREAK), true, Reason.ROLE_RULE);
        // 成员至少拥有访客的权限
        DomainSnapshot plain = s.apply(ChangeSet.builder().roles(new RoleBook(ALICE, 1, null, List.of())).build());
        assertPrivilege(plain, 1, 1, BOB, enter, true, Reason.FLAG_DEFAULT);
    }

    @Test
    void temporaryTeamConflictAndExternalRolesFollowTheSameDecisionPath() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        var allowed = new MemberRole(new RoleId("allow"), "Builder", "stone", RuleSet.builder().allow(BuiltinFlags.BUILD).build());
        var blocked = new MemberRole(new RoleId("deny"), "Restricted", "stone", RuleSet.builder().deny(BuiltinFlags.BUILD_PLACE).build());
        var builders = new Authority.Team(UUID.randomUUID(), "builders", Map.of(BOB, Long.MAX_VALUE, CAROL, 1L));
        var restricted = new Authority.Team(UUID.randomUUID(), "restricted", Map.of(BOB, Long.MAX_VALUE));
        var grants = Authority.EMPTY.update(builders, false).update(restricted, false).bind(town, builders.key(), allowed.id())
                .bind(town, restricted.key(), blocked.id()).bind(town, "permission:test", allowed.id());
        var book = new RoleBook(ALICE, 1, null, List.of(allowed, blocked), grants);
        var snapshot = Fixtures.snapshot(town).apply(ChangeSet.builder().roles(book).build());
        assertPrivilege(snapshot, 1, 1, BOB, place, false, Reason.TEAM);
        assertPrivilege(snapshot, 1, 1, BOB, build, false, Reason.TEAM);
        assertPrivilege(snapshot, 1, 1, CAROL, place, false, Reason.FLAG_DEFAULT);
        snapshot.flags().identities().publish(CAROL, Map.of("permission:test", true));
        assertPrivilege(snapshot, 1, 1, CAROL, build, true, Reason.EXTERNAL);
        snapshot.flags().identities().remove(CAROL);
        assertPrivilege(snapshot, 1, 1, CAROL, place, false, Reason.FLAG_DEFAULT);
        var changed = grants.update(restricted, true).update(new Authority.Team(UUID.randomUUID(), "restricted", restricted.members()), false);
        var updated = snapshot.apply(ChangeSet.builder().roles(book.withAuthority(changed).withVersion(2)).build());
        assertPrivilege(updated, 1, 1, BOB, build, true, Reason.TEAM);
        var direct = Member.of(town.id(), BOB, NOW).withRole(blocked.id());
        var directSnapshot = updated.apply(ChangeSet.upsert(DomainRecord.of(town).withMember(direct)));
        assertPrivilege(directSnapshot, 1, 1, BOB, place, false, Reason.ROLE_RULE);
        assertPrivilege(directSnapshot, 1, 1, BOB, flags.requireId(BuiltinFlags.BUILD_BREAK), true, Reason.TEAM);
    }

    @Test
    void personalSingleFlagExpiresAndPreviewExplainsSuppressedSourcesWithoutMutation() {
        var town = top("town", ALICE, column(0, 0, 99, 99));
        var role = new MemberRole(new RoleId("blocked"), "Restricted", "stone", RuleSet.builder().deny(BuiltinFlags.BUILD).build());
        var team = new Authority.Team(UUID.randomUUID(), "crew", Map.of(BOB, Long.MAX_VALUE));
        var grant = Authority.Binding.at(town, "player:" + BOB, null, BuiltinFlags.BUILD_PLACE, Long.MAX_VALUE);
        var expired = Authority.Binding.at(town, "player:" + CAROL, null, BuiltinFlags.BUILD_PLACE, 1);
        var rights = Authority.EMPTY.update(team, false).bind(town, team.key(), role.id()).grant(List.of(grant, expired));
        var book = new RoleBook(ALICE, 1, null, List.of(role), rights);
        var snapshot = Fixtures.snapshot(town).apply(ChangeSet.builder().roles(book).build());
        var evaluator = new PermissionEvaluator(snapshot.flags());
        var report = evaluator.inspection(snapshot, town, snapshot.worldRules(town.world()), BOB, null).apply(BuiltinFlags.BUILD_PLACE);
        assertEquals(List.of(Reason.PERSONAL, Reason.TEAM, Reason.FLAG_DEFAULT), report.steps().stream().map(step -> step.decision().reason()).toList());
        var revoked = evaluator.inspection(snapshot, town, snapshot.worldRules(town.world()), BOB, grant).apply(BuiltinFlags.BUILD_PLACE);
        assertFalse(revoked.result().allowed());
        assertEquals(Reason.TEAM, revoked.result().reason());
        assertPrivilege(snapshot, 1, 1, CAROL, place, false, Reason.FLAG_DEFAULT);
        assertPrivilege(snapshot, 1, 1, BOB, place, true, Reason.PERSONAL);
        assertFalse(ManagementAccess.allows(snapshot, town, BOB, Management.INVITE));
    }

    @Test
    void personalManagementDenyWinsAndRemovingTheLastDelegateStaysRevoked() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        var member = Member.of(town.id(), BOB, NOW).withRole(new RoleId("friend"));
        var snapshot = Fixtures.snapshot(DomainRecord.of(town).withMember(member));
        var book = snapshot.roles(ALICE);
        var settings = Authority.EMPTY.power("friend", Management.INVITE, TriState.ALLOW)
                .power(Authority.personal(town, member), Management.INVITE, TriState.DENY);
        var updated = snapshot.apply(ChangeSet.builder().roles(book.withAuthority(settings)).build());
        assertFalse(ManagementAccess.allows(updated, town, BOB, Management.INVITE));
        assertTrue(ManagementAccess.explain(updated, town, BOB, Management.INVITE).source().startsWith("member:"));
        assertFalse(ManagementAccess.delegable(book.withAuthority(settings), member.role()));
        for (String key : Authority.EMPTY.delegable()) { settings = settings.delegate(new RoleId(key), false); }
        assertFalse(ManagementAccess.delegable(book.withAuthority(settings), new RoleId("builder")));
    }

    @Test
    void managementNeverGrantsContainerAccess() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        DomainSnapshot s = Fixtures.snapshot(DomainRecord.of(town)
                .withMember(Member.of(town.id(), BOB, NOW).withManager(true)));
        assertPrivilege(s, 1, 1, BOB, chest, false, Reason.FLAG_DEFAULT);
    }

    @Test
    void subdomainInheritsRulesAndMembersByDefault() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99)).withRules(RuleSet.EMPTY,
                RuleSet.builder().allow(BuiltinFlags.CONTAINER).build(), NOW);
        Domain farm = child("farm", town, box(10, 0, 10, 20, 100, 20));
        DomainSnapshot s = Fixtures.snapshot(
                DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW)
                        .withOverrides(RuleSet.builder().allow(BuiltinFlags.BUILD).build())),
                DomainRecord.of(farm));
        assertPrivilege(s, 15, 15, DAVE, chest, true, Reason.GUEST_RULE);
        assertPrivilege(s, 15, 15, BOB, build, true, Reason.MEMBER_OVERRIDE);
        assertPrivilege(s, 15, 15, ALICE, build, true, Reason.OWNER);
    }

    @Test
    void independentSubdomainCutsBothInheritanceChains() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99)).withRules(RuleSet.EMPTY,
                RuleSet.builder().allow(BuiltinFlags.CONTAINER).build(), NOW);
        Domain shop = child("shop", town, BOB, box(10, 0, 10, 20, 100, 20))
                .withSettings(DomainSettings.INDEPENDENT, NOW);
        DomainSnapshot s = Fixtures.snapshot(
                DomainRecord.of(town).withMember(Member.of(town.id(), CAROL, NOW).withManager(true)),
                DomainRecord.of(shop));
        assertPrivilege(s, 15, 15, DAVE, chest, false, Reason.FLAG_DEFAULT);
        assertPrivilege(s, 15, 15, CAROL, chest, false, Reason.FLAG_DEFAULT);
        assertPrivilege(s, 15, 15, ALICE, chest, false, Reason.FLAG_DEFAULT);
        assertPrivilege(s, 15, 15, BOB, chest, true, Reason.OWNER);
    }

    @Test
    void membersOnlyInheritanceKeepsParentMembersButNotParentGuestRules() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99)).withRules(RuleSet.EMPTY,
                RuleSet.builder().allow(BuiltinFlags.CONTAINER).build(), NOW);
        Domain vault = child("vault", town, box(10, 0, 10, 20, 100, 20))
                .withSettings(new DomainSettings(true, false), NOW);
        DomainSnapshot s = Fixtures.snapshot(
                DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW).withManager(true)),
                DomainRecord.of(vault));
        assertPrivilege(s, 15, 15, BOB, chest, false, Reason.FLAG_DEFAULT);
        assertPrivilege(s, 15, 15, DAVE, chest, false, Reason.FLAG_DEFAULT);
    }

    @Test
    void personalOverrideOnParentFollowsThePlayerIntoSubdomains() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain farm = child("farm", town, box(10, 0, 10, 20, 100, 20));
        DomainSnapshot s = Fixtures.snapshot(
                DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW)
                        .withOverrides(RuleSet.builder().deny(BuiltinFlags.BUILD).build())),
                DomainRecord.of(farm).withMember(Member.of(farm.id(), BOB, NOW).withRole(new RoleId("builder"))));
        // 个人覆盖（无论在哪一层）先于身份
        assertPrivilege(s, 15, 15, BOB, build, false, Reason.MEMBER_OVERRIDE);
    }

    @Test
    void worldDefaultsApplyInsideDomainsBeforeFlagDefaults() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        DomainSnapshot s = Fixtures.snapshot(town).apply(ChangeSet.builder()
                .worldRules(WORLD, new WorldRules(RuleSet.EMPTY, RuleSet.builder()
                        .allow(BuiltinFlags.EXPLOSION).deny(BuiltinFlags.MOVEMENT_ENTER).build()))
                .build());
        assertEnvironment(s, 5, 5, tnt, true, Reason.WORLD_DEFAULT);
        assertPrivilege(s, 5, 5, BOB, enter, false, Reason.WORLD_DEFAULT);
        assertPrivilege(s, 5, 5, ALICE, enter, true, Reason.OWNER);
        assertPrivilege(s, 500, 500, BOB, enter, true, Reason.WILDERNESS);
    }

    @Test
    void forcedRulesOverrideOwnersManagersAndGuestsButNotWilderness() {
        FlagTable locked = flags.withOverrides(Map.of(
                BuiltinFlags.BUILD_PLACE, new FlagOverride(true, null, null, false),
                BuiltinFlags.CONTAINER_CHEST, new FlagOverride(true, null, null, true),
                BuiltinFlags.EXPLOSION_TNT, new FlagOverride(true, null, null, true)));
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        DomainSnapshot current = Fixtures.snapshot(DomainRecord.of(town)
                .withMember(Member.of(town.id(), BOB, NOW).withManager(true))).reconfigure(locked, WorldRules.NONE, Map.of());
        assertPrivilege(current, 5, 5, ALICE, place, false, Reason.FORCED);
        assertPrivilege(current, 5, 5, BOB, place, false, Reason.FORCED);
        assertPrivilege(current, 5, 5, DAVE, chest, true, Reason.FORCED);
        assertPrivilege(current, 500, 500, DAVE, place, true, Reason.WILDERNESS);
        assertEnvironment(current, 5, 5, tnt, true, Reason.FORCED);
        DomainSnapshot reset = current.reconfigure(flags, WorldRules.NONE, Map.of());
        assertPrivilege(reset, 5, 5, ALICE, place, true, Reason.OWNER);
        assertPrivilege(reset, 5, 5, DAVE, chest, false, Reason.FLAG_DEFAULT);
    }

    @Test
    void disabledFlagsAlwaysAllow() {
        FlagTable disabled = Fixtures.builtinFlags(Map.of(BuiltinFlags.BUILD_PLACE, FlagOverride.disabled()));
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        DomainSnapshot s = DomainSnapshot.empty(disabled, WorldRules.NONE).apply(ChangeSet.upsert(DomainRecord.of(town)));
        int id = disabled.requireId(BuiltinFlags.BUILD_PLACE);
        assertTrue(s.checkPrivilege(WORLD, 5, 5, 5, BOB, id));
        assertEquals(Reason.FLAG_DISABLED, s.explainPrivilege(WORLD, 5, 5, 5, BOB, BuiltinFlags.BUILD_PLACE).reason());
        assertFalse(s.checkPrivilege(WORLD, 5, 5, 5, BOB, disabled.requireId(BuiltinFlags.BUILD_BREAK)));
    }

    @Test
    void landlordIsTreatedAsGuestInsideLeasedUnitAndItsChildren() {
        Domain town = top("town", ALICE, column(0, 0, 99, 99));
        Domain flat = child("flat", town, box(10, 0, 10, 30, 100, 30)).withSettings(DomainSettings.INDEPENDENT, NOW);
        Domain closet = child("closet", flat, box(12, 0, 12, 14, 10, 14));
        RuleSet tenantPreset = RuleSet.builder().allow(BuiltinFlags.BUILD).allow(BuiltinFlags.CONTAINER).build();
        Rental lease = Rental.terms(flat.id(), Money.of("500"), Duration.ofDays(7), 4, true, null, 0, false)
                .with(Lease.starting(BOB, tenantPreset, NOW, NOW.plus(Duration.ofDays(7)), false).withGuest(DAVE));
        DomainSnapshot s = Fixtures.snapshot(
                DomainRecord.of(town),
                DomainRecord.of(flat).withRental(lease).withMember(Member.of(flat.id(), CAROL, NOW).withManager(true)),
                DomainRecord.of(closet));
        Decision landlord = s.explainPrivilege(WORLD, 20, 5, 20, ALICE, BuiltinFlags.CONTAINER_CHEST);
        assertFalse(landlord.allowed());
        assertTrue(landlord.landlordRestricted());
        assertFalse(s.checkPrivilege(WORLD, 20, 5, 20, ALICE, chest));
        assertPrivilege(s, 13, 13, ALICE, chest, false, Reason.FLAG_DEFAULT);
        assertPrivilege(s, 20, 20, BOB, chest, true, Reason.MEMBER_OVERRIDE);
        assertPrivilege(s, 13, 13, BOB, chest, true, Reason.MEMBER_OVERRIDE);
        assertPrivilege(s, 20, 20, DAVE, chest, true, Reason.MEMBER_OVERRIDE);
        // 出租人自己的成员在租约期间不生效，管理者也一样。
        assertPrivilege(s, 20, 20, CAROL, chest, false, Reason.FLAG_DEFAULT);
        assertPrivilege(s, 13, 13, CAROL, chest, false, Reason.FLAG_DEFAULT);
        // 出租单位之外，出租人仍是主人
        assertPrivilege(s, 50, 50, ALICE, chest, true, Reason.OWNER);
    }

    @Test
    void unknownFlagsAreNotProtected() {
        DomainSnapshot s = Fixtures.snapshot(top("town", ALICE, column(0, 0, 99, 99)));
        assertEquals(Reason.UNKNOWN_FLAG, s.explainPrivilege(WORLD, 5, 5, 5, BOB, FlagKey.of("gone", "flag")).reason());
    }

    private void assertPrivilege(DomainSnapshot s, int x, int z, UUID player, int flag, boolean expected, Reason reason) {
        Decision decision = s.explainPrivilege(WORLD, x, 5, z, player, flags.key(flag));
        assertEquals(expected, decision.allowed(), () -> "解释结果: " + decision);
        assertEquals(reason, decision.reason(), () -> "解释结果: " + decision);
        assertEquals(expected, s.checkPrivilege(WORLD, x, 5, z, player, flag), "编译结果应与解释结果一致");
    }

    private void assertEnvironment(DomainSnapshot s, int x, int z, int flag, boolean expected, Reason reason) {
        Decision decision = s.explainEnvironment(WORLD, x, 5, z, flags.key(flag));
        assertEquals(expected, decision.allowed(), () -> "解释结果: " + decision);
        assertEquals(reason, decision.reason(), () -> "解释结果: " + decision);
        assertEquals(expected, s.checkEnvironment(WORLD, x, 5, z, flag), "编译结果应与解释结果一致");
    }
}
