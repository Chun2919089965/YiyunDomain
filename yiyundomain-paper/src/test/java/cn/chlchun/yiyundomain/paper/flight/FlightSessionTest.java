package cn.chlchun.yiyundomain.paper.flight;

import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.paper.config.AdvancedConfig.Landing;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class FlightSessionTest {
    @Test void protectionExpiresAndDoesNotCrossWorlds() {
        UUID world = UUID.randomUUID();
        var fall = new FlightProtection.Fall(world, 30, Landing.FALL_PROTECTION);
        assertTrue(fall.valid(world, 29));
        assertFalse(fall.valid(world, 30));
        assertFalse(fall.valid(UUID.randomUUID(), 29));
    }

    @Test void independentProvidersCanExpireFailAndUnregisterWithoutErasingEachOther() {
        AtomicInteger changes = new AtomicInteger();
        var registry = new FlightProviderRegistry(changes::incrementAndGet, LoggerFactory.getLogger(FlightSessionTest.class));
        AtomicBoolean paid = new AtomicBoolean(true);
        var vip = registry.register("vip:timed", _ -> paid.get());
        assertThrows(IllegalArgumentException.class, () -> registry.register("vip:timed", _ -> false));
        var boots = registry.register("gear:boots", _ -> true);
        assertEquals(Set.of("vip:timed", "gear:boots"), registry.active(null));
        paid.set(false);
        assertEquals(Set.of("gear:boots"), registry.active(null));
        vip.close();
        var replacement = registry.register("vip:timed", _ -> { throw new IllegalStateException("offline"); });
        vip.close();
        assertEquals(Set.of("gear:boots"), registry.active(null));
        boots.close();
        assertTrue(registry.active(null).isEmpty());
        replacement.close();
        assertEquals(6, changes.get());
    }
}
