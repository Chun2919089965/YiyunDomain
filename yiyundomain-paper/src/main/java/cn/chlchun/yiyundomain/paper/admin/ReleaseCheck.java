package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.UpdateConfig;
import cn.chlchun.yiyundomain.paper.config.UpdatePolicy;
import cn.chlchun.yiyundomain.paper.config.UpdatePolicy.Channel;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Serial;
import java.net.ConnectException;
import java.net.ProtocolException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLPeerUnverifiedException;
import org.jspecify.annotations.Nullable;

public final class ReleaseCheck {
    private static final String REPOSITORY = "Chun2919089965/YiyunDomain";
    private static final URI ENDPOINT = URI.create("https://api.github.com/repos/" + REPOSITORY + "/releases?per_page=100");
    private static final Comparator<Version> ORDER = Comparator.comparingInt(Version::major).thenComparingInt(Version::minor)
            .thenComparingInt(Version::patch).thenComparing(Version::channel).thenComparingInt(Version::build);

    @FunctionalInterface
    interface Source { String fetch() throws IOException, InterruptedException; }

    private record Version(int major, int minor, int patch, Channel channel, int build) { }
    private record Candidate(Version version, Release release) { }

    public enum Trigger { SCHEDULED, ADMIN_JOIN, MANUAL }

    public record Release(String tag, Channel channel, String published, List<String> notes) {
        public String url() { return "https://github.com/" + REPOSITORY + "/releases/tag/" + tag; }
    }

    static final class HttpFailure extends IOException {
        @Serial private static final long serialVersionUID = 1L;
        private final boolean limited;
        private final long retryAfter;
        private final long reset;

        HttpFailure(int code, HttpHeaders headers, String body) {
            super("GitHub HTTP " + code);
            boolean exhausted = headers.firstValue("X-RateLimit-Remaining").filter("0"::equals).isPresent();
            retryAfter = number(headers, "Retry-After");
            reset = exhausted ? number(headers, "X-RateLimit-Reset") : 0;
            limited = code == 429 || code == 403 && (exhausted || retryAfter > 0 || body.contains("rate limit"));
        }

        private static long number(HttpHeaders headers, String key) {
            return headers.firstValue(key).filter(value -> value.matches("[0-9]{1,12}")).map(Long::parseLong).orElse(0L);
        }

        Instant retryAt(Instant now, Instant backoff) {
            if (!limited) { return backoff; }
            long seconds = Math.max(retryAfter, reset - now.getEpochSecond());
            if (seconds <= 0 || seconds > 86400) { return backoff; }
            Instant requested = now.plusSeconds(seconds);
            return requested.isAfter(backoff) ? requested : backoff;
        }
    }

    public record Problem(String key, String detail) {
        boolean rateLimited() { return key.equals("ops.update_rate_limit"); }

        static Problem from(Exception failure) {
            String key = "ops.update_io";
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof HttpFailure http) {
                    return http.limited ? new Problem("ops.update_rate_limit", "") : new Problem("ops.update_http", http.getMessage());
                }
                if (cause instanceof CertificateException || cause instanceof CertPathBuilderException
                        || cause instanceof CertPathValidatorException || cause instanceof SSLPeerUnverifiedException) {
                    return new Problem("ops.update_certificate", "");
                }
                if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) {
                    return new Problem("ops.update_dns", "");
                }
                if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                    return new Problem("ops.update_timeout", "");
                }
                if (cause instanceof SSLException ssl) {
                    String message = Objects.toString(ssl.getMessage(), "");
                    if (message.contains("PKIX") || message.contains("certificate_unknown")) {
                        return new Problem("ops.update_certificate", "");
                    }
                    key = "ops.update_tls";
                } else if (cause instanceof ConnectException) { key = "ops.update_connect"; }
                else if (cause instanceof ProtocolException) { key = "ops.update_invalid"; }
                else if (cause instanceof InterruptedException) { key = "ops.update_interrupted"; }
            }
            return new Problem(key, "");
        }
    }

    public record Status(UpdatePolicy policy, Channel channel, @Nullable Instant lastAttempt, @Nullable Instant lastSuccess,
                         Instant nextAttempt, int failures, @Nullable Problem problem, Optional<Release> available) { }

    private final String current;
    private final Clock clock;
    private final Source source;
    private final Object requests = new Object();
    private final Map<String, Instant> reminders = new HashMap<>();
    private List<Candidate> candidates = List.of();
    private @Nullable Problem reportedProblem;
    private volatile Status status;

    public ReleaseCheck(String current, UpdatePolicy policy) {
        this(current, policy, Clock.systemUTC(), ReleaseCheck::fetch);
    }

    ReleaseCheck(String current, UpdatePolicy policy, Clock clock, Source source) {
        this.current = current;
        this.clock = clock;
        this.source = source;
        status = initial(policy);
    }

    public String current() { return current; }
    public Status status() { return status; }

    private Status initial(UpdatePolicy policy) {
        Channel channel = policy.channel();
        if (channel == Channel.AUTO) {
            channel = parse(current).map(Version::channel).orElse(Channel.STABLE);
            if (channel == Channel.DEV) { channel = Channel.ALPHA; }
        }
        return new Status(policy, channel, null, null, clock.instant().plusSeconds(policy.startupDelaySeconds()), 0, null, Optional.empty());
    }

    public synchronized boolean configure(UpdatePolicy policy) {
        if (status.policy().equals(policy)) { return false; }
        candidates = List.of();
        reportedProblem = null;
        status = initial(policy);
        return true;
    }

    public boolean due(Trigger trigger) {
        return due(status, trigger, clock.instant());
    }

    private static boolean due(Status snapshot, Trigger trigger, Instant now) {
        var policy = snapshot.policy();
        if (trigger == Trigger.MANUAL) {
            if (snapshot.problem() != null && snapshot.problem().rateLimited()) { return !now.isBefore(snapshot.nextAttempt()); }
            return snapshot.lastAttempt() == null || !now.isBefore(snapshot.lastAttempt().plusSeconds(60));
        }
        if (!policy.enabled()) { return false; }
        if (trigger == Trigger.SCHEDULED) { return !now.isBefore(snapshot.nextAttempt()); }
        if (!policy.notifyAdmins() || policy.joinRefreshMinutes() == 0) { return false; }
        if (snapshot.lastSuccess() == null || snapshot.failures() > 0) { return !now.isBefore(snapshot.nextAttempt()); }
        return !now.isBefore(snapshot.lastSuccess().plus(Duration.ofMinutes(policy.joinRefreshMinutes())));
    }

    public synchronized Optional<Status> consoleChange() {
        if (!status.policy().enabled() || Objects.equals(reportedProblem, status.problem())) { return Optional.empty(); }
        reportedProblem = status.problem();
        return Optional.of(status);
    }

    public synchronized Optional<Release> notification(String recipient, boolean console) {
        var policy = status.policy();
        if (!policy.enabled() || status.failures() > 0 || !console && !policy.notifyAdmins()) { return Optional.empty(); }
        return status.available().filter(release -> {
            String key = recipient + ":" + UpdatePolicy.normalize(release.tag());
            Instant now = clock.instant();
            if (now.isBefore(reminders.getOrDefault(key, Instant.MIN))) { return false; }
            reminders.put(key, console || policy.remindHours() == 0 ? Instant.MAX : now.plus(Duration.ofHours(policy.remindHours())));
            return true;
        });
    }

    private static Optional<Version> parse(String tag) {
        var match = UpdatePolicy.VERSION.matcher(tag);
        if (!match.matches()) { return Optional.empty(); }
        return Optional.of(new Version(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)), Integer.parseInt(match.group(3)),
                match.group(4) == null ? Channel.STABLE : Channel.valueOf(match.group(4).toUpperCase(Locale.ROOT)),
                match.group(5) == null ? 0 : Integer.parseInt(match.group(5))));
    }

    private static String field(JsonObject object, String name) {
        var value = object.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    private static Release describe(JsonObject object, String tag, Channel channel) {
        String published = field(object, "published_at");
        if (!published.isEmpty()) {
            try { published = Instant.parse(published).toString().substring(0, 10); }
            catch (java.time.format.DateTimeParseException invalid) { published = ""; }
        }
        var notes = field(object, "body").lines().limit(100).map(String::strip)
                .takeWhile(line -> !line.startsWith("### 📦") && !line.startsWith("```") && !line.equals("---"))
                .filter(line -> !line.startsWith("#") && !line.startsWith("|") && !line.startsWith("运行环境")
                        && !(line.startsWith("从 ") && line.contains("升级")))
                .map(line -> line.replaceAll("[\\p{Cc}\\p{Cf}§]", "").replaceFirst("^[-*+]\\s+", "")
                        .replaceAll("\\[([^\\]]{1,160})]\\([^)]*\\)", "$1").replace("**", "").replace("`", "").strip())
                .filter(line -> !line.isEmpty()).limit(8).map(line -> shorten(line, 160)).toList();
        return new Release(tag, channel, published, notes);
    }

    static String shorten(String line, int limit) {
        return line.codePointCount(0, line.length()) <= limit ? line : line.substring(0, line.offsetByCodePoints(0, limit)) + "…";
    }

    private List<Candidate> releases(String json, Channel channel) throws IOException {
        var installed = parse(current).orElseThrow(() -> new ProtocolException("无法识别当前版本：" + current));
        List<Candidate> found = new ArrayList<>();
        try {
            for (var element : JsonParser.parseString(json).getAsJsonArray()) {
                var release = element.getAsJsonObject();
                if (!release.has("draft") || !release.has("prerelease") || !release.getAsJsonPrimitive("draft").isBoolean()
                        || !release.getAsJsonPrimitive("prerelease").isBoolean()) { throw new ProtocolException("发行状态无效"); }
                if (release.get("draft").getAsBoolean()) { continue; }
                String tag = field(release, "tag_name");
                if (tag.isBlank()) { throw new ProtocolException("发行信息缺少版本标签"); }
                var parsed = parse(tag);
                if (parsed.isEmpty()) { continue; }
                Version version = parsed.get();
                if (version.channel().compareTo(channel) < 0 || ORDER.compare(version, installed) <= 0
                        || release.get("prerelease").getAsBoolean() && version.channel() == Channel.STABLE) { continue; }
                found.add(new Candidate(version, describe(release, tag, version.channel())));
            }
        } catch (RuntimeException invalid) {
            throw (ProtocolException) new ProtocolException("发行信息格式无效").initCause(invalid);
        }
        found.sort(Comparator.comparing(Candidate::version, ORDER).reversed());
        return List.copyOf(found);
    }

    private Optional<Release> select(UpdatePolicy policy) {
        return candidates.stream().map(Candidate::release).filter(release -> !policy.ignore().contains(UpdatePolicy.normalize(release.tag()))).findFirst();
    }

    public Status check(Trigger trigger) throws IOException, InterruptedException {
        synchronized (requests) {
            Status before = status;
            Instant now = clock.instant();
            if (!due(before, trigger, now)) { return before; }
            List<Candidate> found;
            try {
                found = releases(source.fetch(), before.channel());
            } catch (IOException | InterruptedException failure) {
                synchronized (this) {
                    if (status == before) {
                        int count = Math.min(30, before.failures() + 1);
                        long minutes = Math.min(5L << (count - 1), Math.min(360, before.policy().intervalHours() * 60));
                        Instant finished = clock.instant();
                        Instant retry = finished.plusSeconds(minutes * 60);
                        if (failure instanceof HttpFailure http) { retry = http.retryAt(finished, retry); }
                        status = new Status(before.policy(), before.channel(), now, before.lastSuccess(), retry,
                                count, Problem.from(failure), before.available());
                    }
                }
                throw failure;
            }
            synchronized (this) {
                if (status != before) { return status; }
                candidates = found;
                Instant finished = clock.instant();
                reminders.values().removeIf(expiry -> !finished.isBefore(expiry));
                status = new Status(before.policy(), before.channel(), now, finished, finished.plus(Duration.ofHours(before.policy().intervalHours())),
                        0, null, select(before.policy()));
                return status;
            }
        }
    }

    public Optional<String> changeIgnore(ConfigFiles files, boolean ignore, String requested) throws ConfigException, IOException {
        synchronized (requests) {
            Status before = status;
            List<String> versions = new ArrayList<>(before.policy().ignore());
            String tag;
            if (ignore) {
                if (before.available().isEmpty()) { return Optional.empty(); }
                tag = UpdatePolicy.normalize(before.available().get().tag());
                if (!requested.isEmpty() && !tag.equals(UpdatePolicy.normalize(requested))) { return Optional.empty(); }
                versions.add(tag);
            } else {
                if (versions.isEmpty()) { return Optional.empty(); }
                tag = requested.isEmpty() ? versions.getLast() : UpdatePolicy.normalize(requested);
                if (!versions.remove(tag)) { return Optional.empty(); }
            }
            var updated = before.policy().withIgnore(versions);
            UpdateConfig.saveIgnore(files, before.policy(), updated);
            synchronized (this) {
                if (status != before) { throw new ConfigException("config.yml", "updates.ignore", "配置发生变化，请重新加载"); }
                status = new Status(updated, before.channel(), before.lastAttempt(), before.lastSuccess(), before.nextAttempt(),
                        before.failures(), before.problem(), select(updated));
            }
            return Optional.of(tag);
        }
    }

    private static String fetch() throws IOException, InterruptedException {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var request = HttpRequest.newBuilder(ENDPOINT).timeout(Duration.ofSeconds(12)).header("User-Agent", "YiyunDomain")
                    .header("Accept", "application/vnd.github+json").GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), 4_194_304L));
            String body = new String(response.body(), StandardCharsets.UTF_8);
            if (response.statusCode() != 200) { throw new HttpFailure(response.statusCode(), response.headers(), body); }
            return body;
        }
    }
}
