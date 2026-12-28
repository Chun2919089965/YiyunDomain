package cn.chlchun.yiyundomain.paper.craftengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.momirealms.craftengine.core.util.Key;
import org.junit.jupiter.api.Test;

class CustomEntityIdsTest {

    @Test
    void missingBukkitApiIsDetectedBeforeTheFirstEvent() {
        var warnings = new ArrayList<LinkageError>();
        CustomEntityIds ids = CustomEntityIds.connect(warnings::add);
        assertInstanceOf(NoClassDefFoundError.class, warnings.getFirst());
        assertNull(ids.id(null));
        assertNull(ids.id(null));
        assertEquals(1, warnings.size());
    }

    @Test
    void vanillaEntityDoesNotDisableSubsequentLookups() {
        AtomicInteger calls = new AtomicInteger();
        CustomEntityIds ids = new CustomEntityIds(_ -> calls.getAndIncrement() == 0 ? null : Key.of("test:pet"),
                failure -> fail(failure));
        assertNull(ids.id(null));
        assertEquals("test:pet", ids.id(null));
    }

    @Test
    void concurrentLateLinkageFailuresDisableOnlyOnce() throws Exception {
        CountDownLatch entered = new CountDownLatch(2);
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger warnings = new AtomicInteger();
        CustomEntityIds ids = new CustomEntityIds(_ -> {
            calls.incrementAndGet();
            entered.countDown();
            try {
                if (!entered.await(5, TimeUnit.SECONDS)) {
                    fail("两个区域线程没有同时进入查询");
                }
            } catch (InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
            throw new NoSuchMethodError("getCustomEntityId");
        }, _ -> warnings.incrementAndGet());
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> ids.id(null));
            var second = workers.submit(() -> ids.id(null));
            assertNull(first.get());
            assertNull(second.get());
        }
        assertNull(ids.id(null));
        assertEquals(2, calls.get());
        assertEquals(1, warnings.get());
    }

    @Test
    void unexpectedErrorsAreNotTreatedAsMissingApi() {
        IllegalStateException error = new IllegalStateException();
        CustomEntityIds ids = new CustomEntityIds(_ -> {
            throw error;
        }, failure -> fail(failure));
        assertSame(error, assertThrows(IllegalStateException.class, () -> ids.id(null)));
    }
}
