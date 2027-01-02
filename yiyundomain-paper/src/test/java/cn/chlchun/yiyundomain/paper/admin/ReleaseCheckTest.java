package cn.chlchun.yiyundomain.paper.admin;

import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.paper.admin.ReleaseCheck.HttpFailure;
import cn.chlchun.yiyundomain.paper.admin.ReleaseCheck.Problem;
import cn.chlchun.yiyundomain.paper.admin.ReleaseCheck.Trigger;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.UpdatePolicy;
import cn.chlchun.yiyundomain.paper.text.Messages;
import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpHeaders;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertPathBuilderException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLHandshakeException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentIteratorType;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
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
    private static final UpdatePolicy AUTO = new UpdatePolicy(true, UpdatePolicy.Channel.AUTO, 30, 24, true, 60, 12, List.of());
    private static final class Timer extends Clock {
        private Instant now = Instant.parse("2026-12-26T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
        void advance(long seconds) { now = now.plusSeconds(seconds); }
    }

    private final Timer timer = new Timer();

    @Test
    void identifiesNestedTransportErrorsWithoutExposingRawMessages() {
        var handshake = new SSLHandshakeException("handshake failed");
        handshake.initCause(new CertPathBuilderException("internal certificate details"));
        var certificate = new Problem("ops.update_certificate", "");
        assertEquals(certificate, Problem.from(new IOException(handshake)));
        assertEquals(certificate, Problem.from(new SSLHandshakeException("(certificate_unknown) PKIX path building failed")));
        assertEquals("ops.update_tls", Problem.from(new SSLHandshakeException("protocol_version")).key());
        var connection = new ConnectException();
        connection.initCause(new UnknownHostException("api.github.com"));
        assertEquals("ops.update_dns", Problem.from(connection).key());
        assertEquals("ops.update_timeout", Problem.from(new IOException(new HttpTimeoutException("timeout"))).key());
        assertEquals("ops.update_connect", Problem.from(new ConnectException()).key());
        assertEquals(new Problem("ops.update_io", ""), Problem.from(new IOException("untrusted text")));
    }

    @Test
    void rateLimitsRespectGitHubHeadersWithoutConfusingAccessDenials() throws Exception {
        var none = HttpHeaders.of(Map.of(), (_, _) -> true);
        assertEquals(new Problem("ops.update_http", "GitHub HTTP 403"), Problem.from(new HttpFailure(403, none, "Forbidden")));
        assertTrue(Problem.from(new HttpFailure(403, none, "API rate limit exceeded")).rateLimited());
        assertTrue(Problem.from(new HttpFailure(429, none, "")).rateLimited());
        var headers = HttpHeaders.of(Map.of("x-ratelimit-remaining", List.of("0"),
                "x-ratelimit-reset", List.of(Long.toString(timer.instant().getEpochSecond() + 1800))), (_, _) -> true);
        var checker = new ReleaseCheck("1.0.0", AUTO, timer, () -> { throw new HttpFailure(403, headers, ""); });
        assertThrows(HttpFailure.class, () -> checker.check(Trigger.MANUAL));
        assertTrue(checker.status().problem().rateLimited());
        assertEquals(timer.instant().plusSeconds(1800), checker.status().nextAttempt());
        timer.advance(1799);
        for (var trigger : Trigger.values()) { assertFalse(checker.due(trigger)); }
        timer.advance(1);
        for (var trigger : Trigger.values()) { assertTrue(checker.due(trigger)); }
        var backoff = timer.instant().plusSeconds(300);
        for (String header : List.of("invalid", "999999999999999999999", "30", "1200")) {
            var retry = HttpHeaders.of(Map.of("Retry-After", List.of(header)), (_, _) -> true);
            var failure = new HttpFailure(429, retry, "");
            assertEquals(header.equals("1200") ? timer.instant().plusSeconds(1200) : backoff, failure.retryAt(timer.instant(), backoff));
        }
    }

    @Test
    void reportsOnlyChangedFailuresAndRecoversOnceEvenWithoutANewerVersion() throws Exception {
        var calls = new AtomicInteger();
        var checker = new ReleaseCheck("1.0.0", AUTO, timer, () -> switch (calls.incrementAndGet()) {
            case 1, 2, 5 -> throw new SSLHandshakeException("PKIX failure " + calls.get());
            case 3 -> throw new UnknownHostException();
            default -> "[]";
        });
        assertTrue(checker.consoleChange().isEmpty());
        timer.advance(30);
        assertThrows(IOException.class, () -> checker.check(Trigger.SCHEDULED));
        assertEquals("ops.update_certificate", checker.consoleChange().orElseThrow().problem().key());
        timer.advance(300);
        assertThrows(IOException.class, () -> checker.check(Trigger.ADMIN_JOIN));
        assertTrue(checker.consoleChange().isEmpty());
        assertEquals(2, checker.status().failures());
        timer.advance(600);
        assertThrows(IOException.class, () -> checker.check(Trigger.SCHEDULED));
        assertEquals("ops.update_dns", checker.consoleChange().orElseThrow().problem().key());
        timer.advance(60);
        assertTrue(checker.check(Trigger.MANUAL).available().isEmpty());
        assertNull(checker.consoleChange().orElseThrow().problem());
        assertTrue(checker.consoleChange().isEmpty());
        timer.advance(86400);
        assertThrows(IOException.class, () -> checker.check(Trigger.SCHEDULED));
        assertTrue(checker.consoleChange().isPresent());
        checker.configure(new UpdatePolicy(false, UpdatePolicy.Channel.AUTO, 30, 6, false, 60, 12, List.of()));
        assertTrue(checker.consoleChange().isEmpty());
    }

    @Test
    void rendersLocalRetryTimeAndSafeConsoleAdviceInBothLanguages(@TempDir Path folder) throws Exception {
        timer.now = Instant.parse("2026-12-31T12:53:23.030405200Z");
        var checker = new ReleaseCheck("1.0.0", AUTO, timer, () -> { throw new SSLHandshakeException("PKIX path building failed"); });
        assertThrows(IOException.class, () -> checker.check(Trigger.MANUAL));
        var failed = checker.status();
        var expected = timer.instant().plusSeconds(300).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"));
        var messages = new Messages(getClass().getClassLoader(), folder);
        try {
            for (var locale : List.of(Locale.CHINA, Locale.US)) {
                messages.load(locale);
                String warning = ReleaseMessages.console(messages, failed);
                assertTrue(warning.contains(locale.equals(Locale.CHINA) ? "证书验证失败" : "certificate validation failed"), warning);
                assertTrue(warning.contains(locale.equals(Locale.CHINA) ? "领地功能不受影响" : "unaffected"), warning);
                assertTrue(warning.contains(expected) && warning.contains("Java"), warning);
                assertFalse(warning.contains("PKIX") || warning.contains("UTC") || warning.contains("yiyundomain."), warning);
                var manual = new ReleaseCheck("1.0.0", new UpdatePolicy(false, UpdatePolicy.Channel.AUTO, 10, 6, false, 60, 12, List.of()),
                        timer, () -> { throw new UnknownHostException(); });
                assertThrows(IOException.class, () -> manual.check(Trigger.MANUAL));
                assertTrue(manual.consoleChange().isEmpty());
                var reply = GlobalTranslator.render(ReleaseMessages.problem(manual.status(), "ops.update_problem"), locale);
                String plain = PlainTextComponentSerializer.plainText().serialize(reply);
                assertTrue(plain.contains(locale.equals(Locale.CHINA) ? "手动重试" : "retry manually"), plain);
                assertFalse(plain.contains(expected), plain);
            }
        } finally { messages.unload(); }
    }

    @Test
    void betaUpdatesUseDottedNumbersAndNumericOrdering() throws Exception {
        var installed = new ReleaseCheck("1.0.0-beta.8", AUTO, timer, () -> RELEASES);
        assertEquals(UpdatePolicy.Channel.BETA, installed.status().channel());
        assertEquals("v1.0.0-beta.10", installed.check(Trigger.MANUAL).available().orElseThrow().tag());
        String releases = RELEASES.replace("beta.10", "beta.8");
        var previous = new ReleaseCheck("1.0.0-beta.7", AUTO, timer, () -> releases);
        assertEquals("v1.0.0-beta.8", previous.check(Trigger.MANUAL).available().orElseThrow().tag());
        assertTrue(new ReleaseCheck("1.0.0-beta.8", AUTO, timer, () -> releases).check(Trigger.MANUAL).available().isEmpty());
    }

    @Test
    void selectsByNumericVersionAndChannelRatherThanResponseOrder() throws Exception {
        var stable = new UpdatePolicy(false, UpdatePolicy.Channel.STABLE, 30, 24, true, 60, 12, List.of());
        var manual = new ReleaseCheck("0.6.1-dev", stable, timer, () -> RELEASES);
        assertTrue(manual.check(Trigger.SCHEDULED).available().isEmpty());
        assertNull(manual.status().lastAttempt());
        assertEquals("v0.10.0", manual.check(Trigger.MANUAL).available().orElseThrow().tag());
        assertTrue(manual.notification("admin", false).isEmpty());
        var beta = new ReleaseCheck("1.0.0-beta.3", AUTO, timer, () -> RELEASES);
        assertEquals(UpdatePolicy.Channel.BETA, beta.status().channel());
        var release = beta.check(Trigger.MANUAL).available().orElseThrow();
        assertEquals("v1.0.0-beta.10", release.tag());
        assertEquals("2026-12-25", release.published());
        assertEquals(List.of("Change A", "Change B"), release.notes());
        assertTrue(new ReleaseCheck("1.0.0", AUTO, timer, () -> RELEASES).check(Trigger.MANUAL).available().isEmpty());
        assertEquals(UpdatePolicy.Channel.RC, new ReleaseCheck("1.0.0-rc.1", AUTO).status().channel());
        assertEquals(UpdatePolicy.Channel.ALPHA, new ReleaseCheck("1.0.0-dev", AUTO).status().channel());
    }

    @Test
    void startupDelayManualThrottleAndNotificationDeduplication() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        var checker = new ReleaseCheck("1.0.0-beta.2", AUTO, timer, () -> { calls.incrementAndGet(); return RELEASES; });
        timer.advance(29);
        assertFalse(checker.due(Trigger.SCHEDULED));
        checker.check(Trigger.SCHEDULED);
        assertEquals(0, calls.get());
        timer.advance(1);
        assertTrue(checker.due(Trigger.SCHEDULED));
        checker.check(Trigger.SCHEDULED);
        checker.check(Trigger.MANUAL);
        assertEquals(1, calls.get());
        assertTrue(checker.notification("console", true).isPresent());
        assertTrue(checker.notification("first", false).isPresent());
        timer.advance(86400);
        checker.check(Trigger.SCHEDULED);
        assertEquals(2, calls.get());
        assertTrue(checker.notification("console", true).isEmpty());
        assertTrue(checker.notification("first", false).isPresent());
        assertTrue(checker.notification("second", false).isPresent());
        checker.configure(new UpdatePolicy(true, UpdatePolicy.Channel.AUTO, 1, 2, false, 60, 12, List.of()));
        timer.advance(1);
        checker.check(Trigger.SCHEDULED);
        assertTrue(checker.notification("third", false).isEmpty());
        timer.advance(3600);
        assertFalse(checker.due(Trigger.ADMIN_JOIN));
    }

    @Test
    void concurrentJoinsRefreshStaleResultsOnceAndRespectBackoff() throws Exception {
        var calls = new AtomicInteger();
        var checker = new ReleaseCheck("1.0.0-beta.6", AUTO, timer, () -> switch (calls.incrementAndGet()) {
            case 1 -> "[]";
            case 2 -> RELEASES;
            case 3 -> throw new HttpTimeoutException("connection timed out");
            default -> RELEASES;
        });
        assertFalse(checker.due(Trigger.ADMIN_JOIN));
        timer.advance(30);
        checker.check(Trigger.SCHEDULED);
        timer.advance(3599);
        checker.check(Trigger.ADMIN_JOIN);
        assertEquals(1, calls.get());
        timer.advance(1);
        assertTrue(checker.due(Trigger.ADMIN_JOIN));
        assertFalse(checker.due(Trigger.SCHEDULED));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = java.util.stream.IntStream.range(0, 10).mapToObj(_ -> pool.submit(() -> checker.check(Trigger.ADMIN_JOIN))).toList();
            for (var task : tasks) { assertTrue(task.get().available().isPresent()); }
        }
        assertEquals(2, calls.get());
        timer.advance(3600);
        assertThrows(HttpTimeoutException.class, () -> checker.check(Trigger.ADMIN_JOIN));
        assertEquals("ops.update_timeout", checker.status().problem().key());
        assertTrue(checker.notification("new", false).isEmpty());
        timer.advance(299);
        assertFalse(checker.due(Trigger.ADMIN_JOIN));
        timer.advance(1);
        assertTrue(checker.due(Trigger.ADMIN_JOIN));
        assertNull(checker.check(Trigger.ADMIN_JOIN).problem());
        assertTrue(checker.notification("new", false).isPresent());
    }

    @Test
    void remindersArePerAdminPerVersionAndCanBeDisabled() throws Exception {
        var payload = new AtomicReference<>(RELEASES);
        var checker = new ReleaseCheck("1.0.0-beta.6", AUTO, timer, payload::get);
        checker.check(Trigger.MANUAL);
        assertTrue(checker.notification("admin", false).isPresent());
        timer.advance(43200 - 1);
        assertTrue(checker.notification("admin", false).isEmpty());
        assertTrue(checker.notification("other", false).isPresent());
        timer.advance(1);
        assertTrue(checker.notification("admin", false).isPresent());
        payload.set(RELEASES.replace("beta.10", "beta.11"));
        checker.check(Trigger.ADMIN_JOIN);
        assertEquals("v1.0.0-beta.11", checker.notification("admin", false).orElseThrow().tag());
        checker.configure(new UpdatePolicy(true, UpdatePolicy.Channel.AUTO, 10, 6, true, 0, 0, List.of()));
        checker.check(Trigger.MANUAL);
        assertTrue(checker.notification("once", false).isPresent());
        timer.advance(86400);
        assertFalse(checker.due(Trigger.ADMIN_JOIN));
        checker.check(Trigger.SCHEDULED);
        assertTrue(checker.notification("once", false).isEmpty());
    }

    @Test
    void cardsRenderTranslatedActionsWithoutEmbeddingReleaseMarkup(@TempDir Path folder) throws Exception {
        String body = "### News\\n- **One** [link](https://example.org)\\n|skip|\\nTwo\\nThree\\nFour\\n### 📦 Download\\nOther";
        var checker = new ReleaseCheck("1.0.0-beta.6", AUTO, timer, () -> RELEASES.replace("Change A\\n\\nChange B", body));
        var release = checker.check(Trigger.MANUAL).available().orElseThrow();
        assertEquals(List.of("One link", "Two", "Three", "Four"), release.notes());
        var messages = new Messages(getClass().getClassLoader(), folder);
        try {
            messages.load(Locale.CHINA);
            for (var locale : List.of(Locale.CHINA, Locale.US)) {
                Component card = GlobalTranslator.render(ReleaseMessages.card(checker.current(), release, false), locale);
                String plain = PlainTextComponentSerializer.plainText().serialize(card);
                assertTrue(plain.contains(locale.equals(Locale.CHINA) ? "发现新版本" : "Update available"), plain);
                assertTrue(plain.contains("1.0.0-beta.6") && plain.contains("1.0.0-beta.10") && plain.contains("One link"), plain);
                assertFalse(plain.contains("Four") || plain.contains("https://") || plain.contains("yiyundomain."), plain);
                var clicks = new java.util.HashSet<ClickEvent>();
                for (var part : card.iterable(ComponentIteratorType.DEPTH_FIRST)) {
                    if (part.clickEvent() != null) { clicks.add(part.clickEvent()); }
                }
                assertEquals(java.util.Set.of(ClickEvent.runCommand("/yd admin update changelog"), ClickEvent.openUrl(release.url()),
                        ClickEvent.runCommand("/yd admin update ignore v1.0.0-beta.10")), clicks);
            }
        } finally { messages.unload(); }
    }

    @Test
    void failuresBackOffKeepLastGoodReleaseAndRecover() throws Exception {
        AtomicReference<String> payload = new AtomicReference<>(RELEASES);
        var checker = new ReleaseCheck("1.0.0-beta.2", AUTO, timer, payload::get);
        var first = checker.check(Trigger.MANUAL);
        timer.advance(86400);
        payload.set("not-json");
        for (long minutes : List.of(5, 10, 20, 40, 80, 160, 320, 360, 360)) {
            assertThrows(IOException.class, () -> checker.check(Trigger.SCHEDULED));
            assertEquals(first.available(), checker.status().available());
            assertEquals(first.lastSuccess(), checker.status().lastSuccess());
            assertEquals(timer.instant().plusSeconds(minutes * 60), checker.status().nextAttempt());
            assertFalse(checker.due(Trigger.SCHEDULED));
            timer.advance(minutes * 60);
        }
        payload.set("[]");
        assertEquals(0, checker.check(Trigger.SCHEDULED).failures());
        assertTrue(checker.status().available().isEmpty());
        assertEquals(timer.instant().plusSeconds(86400), checker.status().nextAttempt());
    }

    @Test
    void releaseNotesAreBoundedAndMalformedResponsesCannotReportUpToDate() throws Exception {
        String body = "§a" + "x".repeat(300) + "\\nline".repeat(30);
        var checker = new ReleaseCheck("1.0.0-beta.2", AUTO, timer, () -> RELEASES.replace("Change A", body));
        var notes = checker.check(Trigger.MANUAL).available().orElseThrow().notes();
        assertEquals(8, notes.size());
        assertEquals(161, notes.getFirst().length());
        assertFalse(notes.getFirst().contains("§"));
        var invalid = new ReleaseCheck("1.0.0", AUTO, timer, () -> "[{\"draft\":false,\"prerelease\":false}]");
        assertThrows(IOException.class, () -> invalid.check(Trigger.MANUAL));
        assertEquals(1, invalid.status().failures());
        assertNull(invalid.status().lastSuccess());
    }

    @Test
    void reloadDuringFetchDiscardsTheObsoleteResult() throws Exception {
        var reference = new AtomicReference<ReleaseCheck>();
        var checker = new ReleaseCheck("1.0.0-beta.2", AUTO, timer, () -> {
            reference.get().configure(new UpdatePolicy(false, UpdatePolicy.Channel.STABLE, 15, 1, false, 60, 12, List.of()));
            return RELEASES;
        });
        reference.set(checker);
        assertTrue(checker.check(Trigger.MANUAL).available().isEmpty());
        assertFalse(checker.status().policy().enabled());
        assertFalse(checker.due(Trigger.SCHEDULED));
    }

    @Test
    void ignoreIsPersistentAndStaleButtonsCannotSkipANewerRelease(@TempDir Path folder) throws Exception {
        var files = new ConfigFiles(folder, getClass().getClassLoader());
        Path config = files.ensure("config.yml");
        String original = Files.readString(config);
        var checker = new ReleaseCheck("1.0.0-beta.1", new UpdatePolicy(true, UpdatePolicy.Channel.AUTO, 10, 6, true, 60, 12, List.of()), timer, () -> RELEASES);
        checker.check(Trigger.MANUAL);
        assertTrue(checker.changeIgnore(files, true, "v1.0.0-beta.2").isEmpty());
        assertEquals("1.0.0-beta.10", checker.changeIgnore(files, true, "").orElseThrow());
        assertEquals("v1.0.0-beta.2", checker.status().available().orElseThrow().tag());
        assertTrue(Files.readString(config).contains("ignore:\n    - \"1.0.0-beta.10\""));
        assertTrue(checker.changeIgnore(files, false, "v1.0.0-beta.10").isPresent());
        assertEquals(original, Files.readString(config));
        Files.writeString(config, original.replace("channel: AUTO", "channel: RC"));
        assertThrows(ConfigException.class, () -> checker.changeIgnore(files, true, ""));
        assertTrue(checker.status().policy().ignore().isEmpty());
    }
}
