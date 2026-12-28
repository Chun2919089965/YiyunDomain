package cn.chlchun.yiyundomain.paper.admin;

import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.UpdatePolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReleaseCheckTest {
    private static final String RELEASES = """
            [{"tag_name":"v1.0.0-beta.10","draft":false,"prerelease":true,"body":"Change A\\n\\nChange B","published_at":"2026-12-25T12:34:56Z"},
             {"tag_name":"v1.0.0-beta.2","draft":false,"prerelease":true},
             {"tag_name":"v1.0.0-rc.1","draft":true,"prerelease":true},
             {"tag_name":"v1.1.0","draft":false,"prerelease":true},
             {"tag_name":"v1.1.0-alpha.1","draft":false,"prerelease":true},
             {"tag_name":"v0.10.0","draft":false,"prerelease":false},
             {"tag_name":"v0.9.0","draft":false,"prerelease":false}]
            """;
    private static final UpdatePolicy AUTO = new UpdatePolicy(true, UpdatePolicy.Channel.AUTO, 30, 24, true, List.of());
    private static final class Timer extends Clock {
        private Instant now = Instant.parse("2026-12-26T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
        void advance(long seconds) { now = now.plusSeconds(seconds); }
    }

    private final Timer timer = new Timer();

    @Test
    void selectsByNumericVersionAndChannelRatherThanResponseOrder() throws Exception {
        var stable = new UpdatePolicy(false, UpdatePolicy.Channel.STABLE, 30, 24, true, List.of());
        var manual = new ReleaseCheck("0.6.1-dev", stable, timer, () -> RELEASES);
        assertTrue(manual.check(false).available().isEmpty());
        assertNull(manual.status().lastAttempt());
        assertEquals("v0.10.0", manual.check(true).available().orElseThrow().tag());
        assertTrue(manual.notification("admin", false).isEmpty());
        var beta = new ReleaseCheck("1.0.0-beta.3", AUTO, timer, () -> RELEASES);
        assertEquals(UpdatePolicy.Channel.BETA, beta.status().channel());
        var release = beta.check(true).available().orElseThrow();
        assertEquals("v1.0.0-beta.10", release.tag());
        assertEquals("2026-12-25", release.published());
        assertEquals(List.of("Change A", "Change B"), release.notes());
        assertTrue(new ReleaseCheck("1.0.0", AUTO, timer, () -> RELEASES).check(true).available().isEmpty());
        assertEquals(UpdatePolicy.Channel.RC, new ReleaseCheck("1.0.0-rc.1", AUTO).status().channel());
        assertEquals(UpdatePolicy.Channel.ALPHA, new ReleaseCheck("1.0.0-dev", AUTO).status().channel());
    }

    @Test
    void startupDelayManualThrottleAndNotificationDeduplication() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        var checker = new ReleaseCheck("1.0.0-beta.2", AUTO, timer, () -> { calls.incrementAndGet(); return RELEASES; });
        timer.advance(29);
        assertFalse(checker.due());
        checker.check(false);
        assertEquals(0, calls.get());
        timer.advance(1);
        assertTrue(checker.due());
        checker.check(false);
        checker.check(true);
        assertEquals(1, calls.get());
        assertTrue(checker.notification("console", true).isPresent());
        assertTrue(checker.notification("first", false).isPresent());
        timer.advance(86400);
        checker.check(false);
        assertEquals(2, calls.get());
        assertTrue(checker.notification("console", true).isEmpty());
        assertTrue(checker.notification("first", false).isEmpty());
        assertTrue(checker.notification("second", false).isPresent());
        checker.configure(new UpdatePolicy(true, UpdatePolicy.Channel.AUTO, 1, 2, false, List.of()));
        timer.advance(1);
        checker.check(false);
        assertTrue(checker.notification("third", false).isEmpty());
    }

    @Test
    void failuresBackOffKeepLastGoodReleaseAndRecover() throws Exception {
        AtomicReference<String> payload = new AtomicReference<>(RELEASES);
        var checker = new ReleaseCheck("1.0.0-beta.2", AUTO, timer, payload::get);
        var first = checker.check(true);
        timer.advance(86400);
        payload.set("not-json");
        for (long minutes : List.of(5, 10, 20, 40, 80, 160, 320, 360, 360)) {
            assertThrows(IOException.class, () -> checker.check(false));
            assertEquals(first.available(), checker.status().available());
            assertEquals(first.lastSuccess(), checker.status().lastSuccess());
            assertEquals(timer.instant().plusSeconds(minutes * 60), checker.status().nextAttempt());
            assertFalse(checker.due());
            timer.advance(minutes * 60);
        }
        payload.set("[]");
        assertEquals(0, checker.check(false).failures());
        assertTrue(checker.status().available().isEmpty());
        assertEquals(timer.instant().plusSeconds(86400), checker.status().nextAttempt());
    }

    @Test
    void releaseNotesAreBoundedAndMalformedResponsesCannotReportUpToDate() throws Exception {
        String body = "§a" + "x".repeat(300) + "\\nline".repeat(30);
        var checker = new ReleaseCheck("1.0.0-beta.2", AUTO, timer, () -> RELEASES.replace("Change A", body));
        var notes = checker.check(true).available().orElseThrow().notes();
        assertEquals(8, notes.size());
        assertEquals(161, notes.getFirst().length());
        assertFalse(notes.getFirst().contains("§"));
        var invalid = new ReleaseCheck("1.0.0", AUTO, timer, () -> "[{\"draft\":false,\"prerelease\":false}]");
        assertThrows(IOException.class, () -> invalid.check(true));
        assertEquals(1, invalid.status().failures());
        assertNull(invalid.status().lastSuccess());
    }

    @Test
    void reloadDuringFetchDiscardsTheObsoleteResult() throws Exception {
        var reference = new AtomicReference<ReleaseCheck>();
        var checker = new ReleaseCheck("1.0.0-beta.2", AUTO, timer, () -> {
            reference.get().configure(new UpdatePolicy(false, UpdatePolicy.Channel.STABLE, 15, 1, false, List.of()));
            return RELEASES;
        });
        reference.set(checker);
        assertTrue(checker.check(true).available().isEmpty());
        assertFalse(checker.status().policy().enabled());
        assertFalse(checker.due());
    }

    @Test
    void ignoreIsPersistentAndStaleButtonsCannotSkipANewerRelease(@TempDir Path folder) throws Exception {
        var files = new ConfigFiles(folder, getClass().getClassLoader());
        Path config = files.ensure("config.yml");
        String original = Files.readString(config).replaceFirst("(?s)(\\nupdates:.*?enabled: )false", "$1true");
        Files.writeString(config, original);
        var checker = new ReleaseCheck("1.0.0-beta.1", AUTO, timer, () -> RELEASES);
        checker.check(true);
        assertTrue(checker.changeIgnore(files, true, "v1.0.0-beta.2").isEmpty());
        assertEquals("1.0.0-beta.10", checker.changeIgnore(files, true, "").orElseThrow());
        assertEquals("v1.0.0-beta.2", checker.status().available().orElseThrow().tag());
        assertTrue(Files.readString(config).contains("ignore: [\"1.0.0-beta.10\"]"));
        assertTrue(checker.changeIgnore(files, false, "v1.0.0-beta.10").isPresent());
        assertEquals(original, Files.readString(config));
        Files.writeString(config, original.replace("channel: AUTO", "channel: RC"));
        assertThrows(ConfigException.class, () -> checker.changeIgnore(files, true, ""));
        assertTrue(checker.status().policy().ignore().isEmpty());
    }
}
