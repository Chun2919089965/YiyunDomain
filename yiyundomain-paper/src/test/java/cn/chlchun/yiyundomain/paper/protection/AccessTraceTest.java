package cn.chlchun.yiyundomain.paper.protection;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccessTraceTest {
    @Test
    void separatesWatchersAndBoundsRepeatedEvents() {
        var trace = new AccessTrace();
        var snapshot = empty();
        int flag = snapshot.flags().requireId(BuiltinFlags.BUILD_BREAK);
        assertFalse(trace.start(ALICE, BOB, null, false, 121));
        assertTrue(trace.start(ALICE, BOB, null, false, 30));
        assertTrue(trace.start(CAROL, null, null, true, 30));
        for (int index = 0; index < 100; index++) {
            trace.record(snapshot, BOB, WORLD, index, 64, 2, flag, "DENY");
        }
        var events = trace.results(ALICE, true);
        assertFalse(events.isEmpty());
        assertTrue(events.stream().collect(java.util.stream.Collectors.groupingBy(line -> line.split(" ")[0],
                java.util.stream.Collectors.counting())).values().stream().allMatch(count -> count <= 12));
        assertTrue(trace.results(ALICE, false).isEmpty());
        assertTrue(trace.results(CAROL, false).isEmpty());
        trace.record(snapshot, null, WORLD, 0, 64, 2, flag, "ALLOW");
        assertEquals(1, trace.results(CAROL, true).size());
        for (int index = 0; index < 16; index++) { assertTrue(trace.start(UUID.randomUUID(), BOB, null, false, 5)); }
        assertFalse(trace.start(ALICE, BOB, null, false, 5));
    }
}
