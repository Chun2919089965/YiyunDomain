package cn.chlchun.yiyundomain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import cn.chlchun.yiyundomain.network.EnvelopeCodec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class DocumentationTest {
    private static final String RELEASES = "https://github.com/Chun2919089965/YiyunDomain/releases";
    private static final Pattern DOWNLOAD = Pattern.compile(Pattern.quote(RELEASES)
            + "/download/v(\\d+\\.\\d+\\.\\d+(?:-(?:alpha|beta|rc)\\.\\d+)?)/YiyunDomain-\\1\\.jar");
    private static final Map<String, String> pages = new HashMap<>();
    private static final Set<String> files = new HashSet<>();

    @BeforeAll
    static void readDistribution() throws IOException {
        try (var archive = new ZipFile(System.getProperty("publicSources"))) {
            for (var entry : archive.stream().toList()) {
                if (entry.isDirectory()) { continue; }
                String name = entry.getName();
                files.add(name);
                if (name.endsWith(".md")) {
                    try (var stream = archive.getInputStream(entry)) {
                        pages.put(name, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                    }
                }
            }
        }
    }

    @Test
    void publicPackageContainsOnlyPublishableDocumentation() {
        assertTrue(pages.keySet().containsAll(List.of("README.md", "README.en.md", "CONTRIBUTING.md", "SECURITY.md",
                "CHANGELOG.md", "docs/README.md", "docs/FEATURES.md", "docs/API.md", "docs/api/getting-started.md",
                "docs/api/integration.md", "docs/api/addons.md", "docs/VERSIONING.md", "docs/UPGRADE.md", "docs/UI.md", "docs/PLACEHOLDERS.md")));
        var internal = Pattern.compile("(?i)docs[/\\\\]design\\.md|设计文档|yiyundomain-map-web|docs/performance/|[a-z]:\\\\\\S+|/Users/[^/]+/");
        pages.forEach((name, text) -> assertFalse(internal.matcher(text).find(), name));
    }

    @Test
    void publicSourcesIncludeBuildInputsAndExcludeLocalFiles() {
        for (String required : List.of(".gitignore", ".gitattributes", ".github/workflows/release.yml", "LICENSE",
                "yiyundomain-api/LICENSE", "yiyundomain-paper/src/main/resources/META-INF/LICENSE-bStats-MIT",
                "gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar",
                "gradle/wrapper/gradle-wrapper.properties", "docs/examples/transfer.example.properties",
                "src/test/java/cn/chlchun/yiyundomain/ArchitectureTest.java",
                "yiyundomain-core/src/test/java/cn/chlchun/yiyundomain/core/permission/PermissionTest.java",
                "yiyundomain-network/src/test/java/cn/chlchun/yiyundomain/network/TransportTest.java",
                "yiyundomain-storage/src/test/java/cn/chlchun/yiyundomain/storage/StoreContract.java")) {
            assertTrue(files.contains(required), required);
        }
        assertEquals(Set.of(".github/workflows/build.yml", ".github/workflows/release.yml"),
                files.stream().filter(name -> name.startsWith(".github/workflows/")).collect(java.util.stream.Collectors.toSet()));
        var local = Pattern.compile("(?i)^(?:internal|private|dashboard|yiyundomain-map-web|e2e|yiyundomain-bench|docs/(?:internal|performance|design\\.md))(/|$)"
                + "|/src/(?:jmh/|test/java/.*/spike/)"
                + "|(?:^|/)(?:\\.(?:git|internal|codex|agents|claude|tools|gradle|idea|vscode)|build|run|node_modules|backups|logs)(?:/|$)"
                + "|(?:^|/)(?:\\.env(?:\\..*)?|(?:transfer|local)\\.properties|AGENTS\\.md|CLAUDE\\.md|id_rsa|id_ed25519)$"
                + "|\\.(?:mjs|csv|log|db|sqlite3?|zip|bak|pem|key|p12|pfx|jks|keystore|patch|diff)$");
        for (String name : files) {
            assertFalse(local.matcher(name).find(), name);
            if (name.endsWith(".jar")) { assertEquals("gradle/wrapper/gradle-wrapper.jar", name); }
        }
    }

    @Test
    void publicArtifactsContainNoPrivateKeysOrConfiguredCredentials() throws IOException {
        var secret = Pattern.compile("-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----|(?:github_pat_|gh[pousr]_)[A-Za-z0-9_]{20,}"
                + "|\\b(?:AKIA|ASIA)[A-Z0-9]{16}\\b");
        var setting = Pattern.compile("(?im)^\\h*(password|secret|token|api[-_]?key)\\h*:\\h*(.*)$");
        for (String artifact : List.of("publicSources", "universalJar")) {
            try (var archive = new ZipFile(System.getProperty(artifact))) {
                for (var entry : archive.stream().toList()) {
                    String name = entry.getName();
                    if (entry.isDirectory() || name.endsWith(".class") || name.endsWith(".jar")) { continue; }
                    try (var input = archive.getInputStream(entry)) {
                        String text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                        assertFalse(secret.matcher(text).find(), name);
                        if (!name.endsWith(".yml") || name.startsWith(".github/")) { continue; }
                        var matches = setting.matcher(text);
                        while (matches.find()) {
                            String value = matches.group(2).strip();
                            boolean placeholder = name.endsWith("velocity/config.yml") && matches.group(1).equals("secret")
                                    && value.equals("'{secret}'");
                            assertTrue(placeholder || value.equals("''") || value.equals("\"\""), name + ": " + matches.group(1));
                        }
                    }
                }
            }
        }
    }

    @Test
    void universalJarContainsMatchingPlatformDescriptorsAndRuntimeResources() throws IOException {
        String version = System.getProperty("pluginVersion");
        try (var jar = new java.util.jar.JarFile(System.getProperty("universalJar"))) {
            var attributes = jar.getManifest().getMainAttributes();
            assertEquals(version, attributes.getValue("Implementation-Version"));
            assertFalse(attributes.getValue("Build-Revision").isBlank());
            assertFalse(attributes.getValue("Build-Run").isBlank());
            for (String name : List.of("paper-plugin.yml", "velocity-plugin.json", "cn/chlchun/yiyundomain/libs/libraries.txt",
                    "META-INF/LICENSE", "META-INF/LICENSE-API-MIT", "META-INF/LICENSE-bStats-MIT",
                    "rules/access.yml", "rules/roles.yml", "config.yml", "economy.yml", "storage.yml", "velocity/config.yml",
                    "advanced/maps.yml", "advanced/borders.yml", "ui/chest/main.yml", "ui/chest/regions.yml", "ui/dialog/regions.yml", "ui/locales/en_US/chest/regions.yml",
                    "ui/locales/en_US/dialog/regions.yml", "lang/index.txt", "lang/zh_CN/common.yml", "lang/en_US/common.yml",
                    "velocity/zh_CN.yml", "velocity/en_US.yml")) {
                var entry = jar.getJarEntry(name);
                assertTrue(entry != null && entry.getSize() > 0, name);
                try (var input = jar.getInputStream(entry)) {
                    String text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                    if (name.equals("config.yml") || name.equals("storage.yml") || name.equals("velocity/config.yml")) {
                        assertEquals(List.of("schema-version: 1"), text.lines().filter(line -> line.startsWith("schema-version:")).toList());
                    }
                    if (name.equals("config.yml")) {
                        for (String key : List.of("updates", "bstats", "grants", "audit", "backup", "presentation")) {
                            assertTrue(text.contains("\n" + key + ":"), key);
                        }
                    }
                    if (name.equals("velocity/config.yml")) { assertFalse(text.contains("bstats:")); }
                    if (name.equals("paper-plugin.yml")) { assertTrue(text.contains("version: '" + version + "'")); }
                    if (name.equals("velocity-plugin.json")) {
                        assertTrue(text.replaceAll("\\s", "").contains("\"version\":\"" + version + "\""));
                    }
                }
            }
            for (String obsolete : List.of("updates.yml", "backup.yml", "presentation.yml", "access.yml", "roles.yml",
                    "maps.yml", "borders.yml", "ui/beta9-defaults.txt")) {
                assertTrue(jar.getJarEntry(obsolete) == null, obsolete);
            }
            assertTrue(jar.getJarEntry("cn/chlchun/yiyundomain/libs/bstats/bukkit/Metrics.class") != null);
            assertTrue(jar.getJarEntry("cn/chlchun/yiyundomain/libs/bstats/MetricsBase.class") != null);
            assertFalse(jar.stream().anyMatch(entry -> entry.getName().startsWith("org/bstats/")));
            assertEquals(migrations("db/migration/"), jar.stream().map(java.util.jar.JarEntry::getName)
                    .filter(name -> name.startsWith("db/migration/") && name.endsWith(".sql")).collect(java.util.stream.Collectors.toSet()));
        }
    }

    @Test
    void homepagesLinkToReleaseListWithoutPinningWithdrawnAssets() {
        for (String name : List.of("README.md", "README.en.md")) {
            String page = pages.get(name);
            assertTrue(page.contains("href=\"" + RELEASES + "\""), name);
            assertFalse(DOWNLOAD.matcher(page).find(), name);
        }
    }

    @Test
    void guidesMatchCurrentBuildAndNetwork() {
        String version = System.getProperty("pluginVersion");
        for (String name : List.of("README.md", "README.en.md", "docs/API.md", "docs/api/getting-started.md")) {
            assertTrue(pages.get(name).contains(version), name);
        }
        var artifact = Pattern.compile("(?:YiyunDomain-|yiyundomain-api[:-]|<version>)(\\d+\\.\\d+\\.\\d+(?:-[\\w-]+(?:\\.\\d+)?)?)");
        var protocol = Pattern.compile("协议(?:版本)?(?:为|至)?\\s*[*`]*(\\d+)");
        pages.forEach((name, text) -> {
            if (name.equals("CHANGELOG.md")) { return; }
            artifact.matcher(DOWNLOAD.matcher(text).replaceAll("")).results().forEach(match -> assertEquals(version, match.group(1), name));
            protocol.matcher(text).results().forEach(match -> assertEquals(EnvelopeCodec.PROTOCOL, Integer.parseInt(match.group(1)), name));
        });
        assertTrue(pages.get("docs/api/integration.md").contains("协议 " + EnvelopeCodec.PROTOCOL));
    }

    private static Set<String> migrations(String directory) {
        return Set.of(directory + "sqlite/V1__domain_storage.sql", directory + "mysql/V1__domain_storage.sql",
                directory + "postgresql/V1__domain_storage.sql");
    }

    @Test
    void frozenV1ContractsAndPublishedMigrationsRemainIntact() throws Exception {
        assertEquals("yiyundomain-v1", YiyunDomainApi.BASELINE);
        assertEquals(1, YiyunDomainApi.API_LEVEL);
        assertEquals(1, EnvelopeCodec.PROTOCOL);
        var checksums = Map.of(
                "mysql", "3af569f8236e412a1b4c06fa562fb1fdf3269a109e23940333b1c1e4c9440538",
                "postgresql", "4110b7c77056e69853768778590fa00df73778fa5ddc34d8b073d257293d3c4c",
                "sqlite", "3c19f87f0a41cd5bd09ad79cae63e4d1960b16b0069500f10594c8e81803a55d");
        var digest = MessageDigest.getInstance("SHA-256");
        try (var jar = new ZipFile(System.getProperty("universalJar"))) {
            for (var entry : checksums.entrySet()) {
                String script = "db/migration/" + entry.getKey() + "/V1__domain_storage.sql";
                try (var input = jar.getInputStream(jar.getEntry(script))) {
                    String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
                    assertEquals(entry.getValue(), HexFormat.of().formatHex(digest.digest(sql.getBytes(StandardCharsets.UTF_8))), script);
                }
            }
        }
    }

    @Test
    void distributionContainsAllMigrationsPerDialect() {
        String directory = "yiyundomain-storage/src/main/resources/db/migration/";
        assertEquals(migrations(directory), files.stream().filter(name -> name.startsWith(directory) && name.endsWith(".sql"))
                .collect(java.util.stream.Collectors.toSet()));
        assertTrue(pages.get("docs/STORAGE.md").contains("数据库结构版本为 V1"));
    }

    @Test
    void localLinksResolveInsideDistribution() {
        var links = Pattern.compile("(?:\\]\\(|<img src=\"|<a href=\")([^\\s)\"]+)");
        var errors = new ArrayList<String>();
        pages.forEach((name, text) -> {
            boolean fenced = false;
            int number = 0;
            for (String line : text.lines().toList()) {
                number++;
                if (line.stripLeading().startsWith("```")) { fenced = !fenced; continue; }
                if (fenced) { continue; }
                var matches = links.matcher(line);
                while (matches.find()) {
                    String link = matches.group(1);
                    if (link.startsWith("https://") || link.startsWith("http://")) { continue; }
                    String[] parts = link.split("#", 2);
                    String target = parts[0].isEmpty() ? name : Path.of(name).resolveSibling(parts[0]).normalize().toString().replace('\\', '/');
                    boolean exists = files.contains(target) || files.stream().anyMatch(file -> file.startsWith(target + "/"));
                    if (!exists || parts.length == 2 && !hasAnchor(pages.getOrDefault(target, ""), parts[1])) {
                        errors.add(name + ":" + number + " → " + link);
                    }
                }
            }
            if (fenced) { errors.add(name + ": 未闭合的代码块"); }
        });
        assertTrue(errors.isEmpty(), String.join("\n", errors));
    }

    private static boolean hasAnchor(String page, String anchor) {
        return page.contains("<a name=\"" + anchor + "\"></a>") || page.lines().filter(line -> line.startsWith("#"))
                .map(line -> line.replaceFirst("^#+ +", "").toLowerCase(Locale.ROOT)
                        .replaceAll("[^\\p{L}\\p{N} _-]", "").replace(' ', '-'))
                .anyMatch(anchor::equals);
    }
}
