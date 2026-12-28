package cn.chlchun.yiyundomain.core.flight;

import static cn.chlchun.yiyundomain.api.DomainFlight.Policy.DENY;
import static cn.chlchun.yiyundomain.api.DomainFlight.Policy.GRANT;
import static cn.chlchun.yiyundomain.api.DomainFlight.Policy.PASS_THROUGH;
import static cn.chlchun.yiyundomain.core.flag.BuiltinFlags.FLY;
import static cn.chlchun.yiyundomain.core.flag.BuiltinFlags.GRANT_FLIGHT;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.api.DomainFlight.Policy;
import cn.chlchun.yiyundomain.api.DomainPermissions.Reason;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.snapshot.SnapshotQueries;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FlightResolverTest {
    private final RuleSet grant = RuleSet.builder().allow(GRANT_FLIGHT).build();
    private final Domain town = Domain.create(newId(), "town", ALICE, SERVER, WORLD, DomainShape.flat(0, 0, 50, 50), null, NOW);

    private static void check(DomainSnapshot snapshot, UUID player, int height, Policy expected, Reason grantReason) {
        var domain = snapshot.at(WORLD, 10, height, 10);
        var resolver = new FlightResolver(snapshot);
        assertEquals(expected, resolver.policy(snapshot, WORLD, domain, player, false));
        var decision = SnapshotQueries.flight(snapshot, player, WORLD, 10, height, 10);
        assertEquals(expected, decision.policy());
        assertEquals(grantReason, decision.grant().reason());
        assertEquals(decision.grant().allowed(), snapshot.checkPrivilege(WORLD, 10, height, 10, player, flags().requireId(GRANT_FLIGHT)));
    }

    @Test void noImplicitGrantForElevatedOrBypassingPlayers() {
        Domain configured = town.withRules(RuleSet.EMPTY, RuleSet.builder().allow(FlagKey.builtin("movement")).build(), NOW);
        Member manager = Member.of(town.id(), BOB, NOW).withManager(true);
        var snapshot = snapshot(DomainRecord.of(configured).withMember(manager));
        check(snapshot, ALICE, 5000, PASS_THROUGH, Reason.FLAG_DEFAULT);
        check(snapshot, BOB, -5000, PASS_THROUGH, Reason.FLAG_DEFAULT);
        assertEquals(PASS_THROUGH, new FlightResolver(snapshot).policy(snapshot, WORLD, configured, CAROL, true));
        check(snapshot(DomainRecord.of(configured).withMember(manager.withOverrides(grant))), BOB, 1, GRANT, Reason.MEMBER_OVERRIDE);
    }

    @Test void ownerOnlyIsExplicitAndCannotBypassAForcedDenial() {
        var rules = flags().withOverrides(Map.of(GRANT_FLIGHT, new FlagOverride(true, false, null, null, true)));
        var snapshot = snapshot(DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW).withManager(true)))
                .reconfigure(rules, WorldRules.NONE, Map.of());
        check(snapshot, ALICE, 32, GRANT, Reason.OWNER);
        check(snapshot, BOB, 32, PASS_THROUGH, Reason.FLAG_DEFAULT);
        var forced = flags().withOverrides(Map.of(GRANT_FLIGHT, new FlagOverride(true, false, null, false, true)));
        check(snapshot.reconfigure(forced, WorldRules.NONE, Map.of()), ALICE, 32, PASS_THROUGH, Reason.FORCED);
    }

    @Test void childDenialWinsOnlyInThePhysicalVolumeAndRefreshesInPlace() {
        Domain parent = town.withRules(RuleSet.EMPTY, grant, NOW);
        Domain room = child("room", parent, box(5, 30, 5, 15, 80, 15));
        var before = snapshot(parent, room);
        check(before, BOB, 30, GRANT, Reason.GUEST_RULE);
        Domain denied = room.withRules(RuleSet.EMPTY, RuleSet.builder().deny(FLY).build(), NOW);
        var after = before.apply(ChangeSet.upsert(DomainRecord.of(denied)));
        assertFalse(after.sameAccess(room.id(), before));
        check(after, BOB, 29, GRANT, Reason.GUEST_RULE);
        check(after, BOB, 30, DENY, Reason.GUEST_RULE);
        check(after, BOB, 80, DENY, Reason.GUEST_RULE);
        check(after, BOB, 81, GRANT, Reason.GUEST_RULE);
        check(after, BOB, 10000, GRANT, Reason.GUEST_RULE);
        check(after, BOB, -10000, GRANT, Reason.GUEST_RULE);
        var edited = after.apply(ChangeSet.upsert(DomainRecord.of(parent.withRules(RuleSet.EMPTY, RuleSet.EMPTY, NOW))));
        assertFalse(edited.sameAccess(room.id(), after));
        check(edited, BOB, 30, DENY, Reason.FLAG_DEFAULT);
        check(edited, BOB, 81, PASS_THROUGH, Reason.FLAG_DEFAULT);
    }

    @Test void disabledAndWildernessNeverInheritImplicitAccess() {
        var world = new WorldRules(grant, RuleSet.EMPTY);
        check(empty(), BOB, 0, PASS_THROUGH, Reason.WILDERNESS);
        check(DomainSnapshot.empty(flags(), world), BOB, 0, GRANT, Reason.WORLD_DEFAULT);
        var disabled = flags().withOverrides(Map.of(GRANT_FLIGHT, FlagOverride.disabled()));
        check(DomainSnapshot.empty(disabled, world), BOB, 0, PASS_THROUGH, Reason.FLAG_DISABLED);
        check(snapshot(town.withRules(RuleSet.EMPTY, grant, NOW)).reconfigure(disabled, world, Map.of()),
                ALICE, 0, PASS_THROUGH, Reason.FLAG_DISABLED);
        var forced = flags().withOverrides(Map.of(GRANT_FLIGHT, new FlagOverride(true, null, null, true),
                FLY, new FlagOverride(true, null, null, false)));
        check(snapshot(town).reconfigure(forced, WorldRules.NONE, Map.of()), ALICE, 0, DENY, Reason.FORCED);
    }

    @Test void managedFlightTransfersWithoutDroppingOrForcingTakeoff() {
        var start = FlightResolver.reconcile(GRANT, false, false, false, false, false);
        assertEquals(new FlightResolver.Transition(true, true, false, false), start);
        var keep = new FlightResolver.Transition(true, false, false, false);
        assertEquals(keep, FlightResolver.reconcile(GRANT, false, true, false, true, true));
        assertEquals(keep, FlightResolver.reconcile(PASS_THROUGH, true, true, false, true, true));
        var revoke = new FlightResolver.Transition(false, false, true, true);
        assertEquals(revoke, FlightResolver.reconcile(PASS_THROUGH, false, true, false, true, true));
        assertEquals(revoke, FlightResolver.reconcile(DENY, true, true, false, true, true));
        assertEquals(start, FlightResolver.reconcile(GRANT, false, true, false, false, false));
    }

    @Test void externalFlightIsNotSeizedAndDenialOnlyStopsIt() {
        var leaveAlone = new FlightResolver.Transition(false, false, false, false);
        assertEquals(leaveAlone, FlightResolver.reconcile(GRANT, false, false, false, true, true));
        assertEquals(leaveAlone, FlightResolver.reconcile(PASS_THROUGH, false, true, true, true, true));
        assertEquals(leaveAlone, FlightResolver.reconcile(PASS_THROUGH, false, false, false, true, true));
        assertEquals(new FlightResolver.Transition(false, false, false, true),
                FlightResolver.reconcile(DENY, true, false, false, true, true));
    }
}
