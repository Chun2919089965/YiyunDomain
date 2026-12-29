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
    void staleRegionalReadCannotPreserveBypass() {
        var state = new BypassState();
        state.set(true, true, 0);
        assertTrue(state.valid(499_999_999));
        assertFalse(state.valid(500_000_000));
        state.set(true, true, 600_000_000);
        assertTrue(state.valid(600_000_001));
    }
}
