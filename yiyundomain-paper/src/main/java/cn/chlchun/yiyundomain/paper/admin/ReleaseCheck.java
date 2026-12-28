package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.UpdateConfig;
import cn.chlchun.yiyundomain.paper.config.UpdatePolicy;
import cn.chlchun.yiyundomain.paper.config.UpdatePolicy.Channel;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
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

    public record Release(String tag, String published, List<String> notes) {
        public String url() { return "https://github.com/" + REPOSITORY + "/releases/tag/" + tag; }
    }

    public record Status(UpdatePolicy policy, Channel channel, @Nullable Instant lastAttempt, @Nullable Instant lastSuccess,
                         Instant nextAttempt, int failures, Optional<Release> available) { }

    private final String current;
    private final Clock clock;
    private final Source source;
    private final Object requests = new Object();
    private final Set<String> notified = new HashSet<>();
    private List<Candidate> candidates = List.of();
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
        return new Status(policy, channel, null, null, clock.instant().plusSeconds(policy.startupDelaySeconds()), 0, Optional.empty());
    }

    public synchronized boolean configure(UpdatePolicy policy) {
        if (status.policy().equals(policy)) { return false; }
        candidates = List.of();
        status = initial(policy);
        return true;
    }

    public boolean due() {
        Status snapshot = status;
        return snapshot.policy().enabled() && !clock.instant().isBefore(snapshot.nextAttempt());
    }

    public synchronized Optional<Release> notification(String recipient, boolean console) {
        var policy = status.policy();
        if (!policy.enabled() || status.failures() > 0 || !console && !policy.notifyAdmins()) { return Optional.empty(); }
        return status.available().filter(release -> notified.add(recipient + ":" + UpdatePolicy.normalize(release.tag())));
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

    private static Release describe(JsonObject object, String tag) {
        String published = field(object, "published_at");
        if (!published.isEmpty()) {
            try { published = Instant.parse(published).toString().substring(0, 10); }
            catch (java.time.format.DateTimeParseException invalid) { published = ""; }
        }
        var notes = field(object, "body").lines().map(line -> line.replaceAll("[\\p{Cc}\\p{Cf}§]", "").strip())
                .filter(line -> !line.isEmpty()).limit(8)
                .map(line -> line.codePointCount(0, line.length()) <= 160 ? line : line.substring(0, line.offsetByCodePoints(0, 160)) + "…").toList();
        return new Release(tag, published, notes);
    }

    private List<Candidate> releases(String json, Channel channel) throws IOException {
        var installed = parse(current).orElseThrow(() -> new IOException("无法识别当前版本：" + current));
        List<Candidate> found = new ArrayList<>();
        try {
            for (var element : JsonParser.parseString(json).getAsJsonArray()) {
                var release = element.getAsJsonObject();
                if (!release.has("draft") || !release.has("prerelease") || !release.getAsJsonPrimitive("draft").isBoolean()
                        || !release.getAsJsonPrimitive("prerelease").isBoolean()) { throw new IOException("发行状态无效"); }
                if (release.get("draft").getAsBoolean()) { continue; }
                String tag = field(release, "tag_name");
                if (tag.isBlank()) { throw new IOException("发行信息缺少版本标签"); }
                var parsed = parse(tag);
                if (parsed.isEmpty()) { continue; }
                Version version = parsed.get();
                if (version.channel().compareTo(channel) < 0 || ORDER.compare(version, installed) <= 0
                        || release.get("prerelease").getAsBoolean() && version.channel() == Channel.STABLE) { continue; }
                found.add(new Candidate(version, describe(release, tag)));
            }
        } catch (RuntimeException invalid) {
            throw new IOException("发行信息格式无效", invalid);
        }
        found.sort(Comparator.comparing(Candidate::version, ORDER).reversed());
        return List.copyOf(found);
    }

    private Optional<Release> select(UpdatePolicy policy) {
        return candidates.stream().map(Candidate::release).filter(release -> !policy.ignore().contains(UpdatePolicy.normalize(release.tag()))).findFirst();
    }

    public Status check(boolean manual) throws IOException, InterruptedException {
        synchronized (requests) {
            Status before = status;
            Instant now = clock.instant();
            if (manual ? before.lastAttempt() != null && now.isBefore(before.lastAttempt().plusSeconds(60))
                    : !before.policy().enabled() || now.isBefore(before.nextAttempt())) { return before; }
            List<Candidate> found;
            try {
                found = releases(source.fetch(), before.channel());
            } catch (IOException | InterruptedException failure) {
                synchronized (this) {
                    if (status == before) {
                        int count = Math.min(30, before.failures() + 1);
                        long minutes = Math.min(5L << (count - 1), Math.min(360, before.policy().intervalHours() * 60));
                        status = new Status(before.policy(), before.channel(), now, before.lastSuccess(), clock.instant().plusSeconds(minutes * 60),
                                count, before.available());
                    }
                }
                throw failure;
            }
            synchronized (this) {
                if (status != before) { return status; }
                candidates = found;
                Instant finished = clock.instant();
                status = new Status(before.policy(), before.channel(), now, finished, finished.plus(Duration.ofHours(before.policy().intervalHours())),
                        0, select(before.policy()));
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
                status = new Status(updated, before.channel(), before.lastAttempt(), before.lastSuccess(), before.nextAttempt(), before.failures(), select(updated));
            }
            return Optional.of(tag);
        }
    }

    private static String fetch() throws IOException, InterruptedException {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var request = HttpRequest.newBuilder(ENDPOINT).timeout(Duration.ofSeconds(12)).header("User-Agent", "YiyunDomain")
                    .header("Accept", "application/vnd.github+json").GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), 4_194_304L));
            if (response.statusCode() != 200) { throw new IOException("GitHub HTTP " + response.statusCode()); }
            return new String(response.body(), StandardCharsets.UTF_8);
        }
    }
}
