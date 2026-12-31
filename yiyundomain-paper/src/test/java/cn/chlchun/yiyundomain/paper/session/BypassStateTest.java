package cn.chlchun.yiyundomain.paper.session;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class BypassStateTest {
    @Test
    void permissionAndIntentAreBothRequired() {
        var state = new BypassState();
        state.set(false, true, 1);
        assertFalse(state.valid(1));
        state.set(true, false, 2);
        assertFalse(state.enabled());
        state.set(true, true, 3);
        assertTrue(state.valid(3));
        state.set(true, false, 4);
        assertFalse(state.valid(4));
        state.set(state.enabled(), true, 5);
        assertFalse(state.valid(5));
    }

    @Test
    void categoryDomainAndWorldAreIndependentBoundaries() {
        var world = java.util.UUID.randomUUID();
        var domain = new cn.chlchun.yiyundomain.api.domain.DomainId(java.util.UUID.randomUUID());
        var grant = new BypassState.Grant(java.util.Set.of("container"), world, domain, Long.MAX_VALUE);
        assertTrue(grant.covers("container", world, domain));
        assertFalse(grant.covers("build", world, domain));
        assertFalse(grant.covers("container", java.util.UUID.randomUUID(), domain));
        assertFalse(grant.covers("container", world, null));
        var state = new BypassState();
        state.enable(new BypassState.Grant(grant.categories(), world, domain, 1), 0);
        assertFalse(state.valid(1));
    }

    @Test
    void expiryReminderIsOncePerGrantAndNeverSentAfterRevocation() {
        var state = new BypassState();
        var grant = new BypassState.Grant(java.util.Set.of("build"), null, null, 100_000);
        state.enable(grant, 0);
        assertFalse(state.expiring(39_999));
        assertTrue(state.expiring(40_000));
        assertFalse(state.expiring(40_001));
        state.enable(grant, 1);
        assertTrue(state.expiring(99_999));
        state.enable(grant, 2);
        assertFalse(state.expiring(100_000));
        state.set(false, false, 3);
        assertFalse(state.expiring(99_999));
    }

    @Test
    void staleRegionalReadCannotPreserveBypass() {
        var state = new BypassState();
        state.set(true, true, 0);
        assertTrue(state.valid(499_999_999));
        assertFalse(state.valid(500_000_000));
        state.set(true, true, 600_000_000);
        assertTrue(state.valid(600_000_001));
    }
}
