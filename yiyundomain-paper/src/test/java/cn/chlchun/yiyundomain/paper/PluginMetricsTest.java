package cn.chlchun.yiyundomain.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PluginMetricsTest {
    @Test
    void startsOncePerOptInAndCannotRestartAfterShutdown() {
        var events = new ArrayList<String>();
        var metrics = new PluginMetrics(id -> {
            events.add("start " + id);
            return () -> events.add("stop");
        }, failure -> fail(failure));
        metrics.configure(false);
        metrics.configure(true);
        metrics.configure(true);
        metrics.configure(false);
        metrics.configure(false);
        metrics.configure(true);
        metrics.close();
        metrics.configure(true);
        metrics.close();
        assertEquals(List.of("start 36345", "stop", "start 36345", "stop"), events);
    }

    @Test
    void failureIsReportedAndNextReloadCanRetry() {
        var failures = new ArrayList<Throwable>();
        var unavailable = new NoClassDefFoundError("metrics");
        var stopError = new IllegalStateException("shutdown");
        var metrics = new PluginMetrics(id -> {
            if (failures.isEmpty()) { throw unavailable; }
            return () -> { throw stopError; };
        }, failures::add);
        metrics.configure(true);
        metrics.configure(true);
        metrics.close();
        assertEquals(List.of(unavailable, stopError), failures);
    }
}
