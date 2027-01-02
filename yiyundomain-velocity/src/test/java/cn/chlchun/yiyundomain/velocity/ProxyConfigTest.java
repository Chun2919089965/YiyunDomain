/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.console.StartupBanner;
import cn.chlchun.yiyundomain.network.EnvelopeCodec;
import cn.chlchun.yiyundomain.network.RedisTransport;
import cn.chlchun.yiyundomain.network.RelayServer;
import java.io.IOException;
import java.util.Locale;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProxyConfigTest {

    @TempDir
    private Path directory;

    @Test
    void theSecretIsGeneratedOnceAndKept() throws IOException {
        ProxyConfig first = ProxyConfig.load(directory);
        assertEquals(64, first.secret().length());
        assertEquals(25580, first.relay().getPort());
        assertNull(first.redis());
        assertEquals(first.secret(), ProxyConfig.load(directory).secret());
        assertFalse(first.toString().contains(first.secret()));
    }

    @Test
    void loggingDefaultsAndOverridesDoNotExposeCredentials() throws IOException {
        Path file = directory.resolve("config.yml");
        String existing = "schema-version: 1\nsecret: '" + "x".repeat(64) + "'\n";
        Files.writeString(file, existing);
        var config = ProxyConfig.load(directory);
        assertEquals(StartupBanner.Mode.STANDARD, config.startup());
        assertTrue(config.ascii() && config.colors());
        try (var relay = new RelayServer(new RelayServer.Options("127.0.0.1", 0, null), new EnvelopeCodec(config.secret()))) {
            String text = YiyunDomainVelocity.startupBanner(config, relay, "Velocity 4", 42).plain();
            assertTrue(text.contains("TCP  ·  127.0.0.1:" + relay.port()));
            assertTrue(text.contains("✔ 跨服中转已就绪"));
            assertFalse(text.contains(config.secret()));
        }
        Files.writeString(file, existing + "logging: {startup: DETAILED, ascii: false, colors: false}\n"
                + "language: en_US\ntransport: REDIS\nredis: {tls: true, username: private-user, password: private-password}\n");
        var custom = ProxyConfig.load(directory);
        assertFalse(custom.ascii() || custom.colors());
        try (var redis = new RedisTransport(custom.redis())) {
            String text = YiyunDomainVelocity.startupBanner(custom, redis, "Velocity 4", 66).plain();
            assertTrue(text.contains("Redis / TLS"));
            assertTrue(text.contains("Guarded servers  0"));
            assertTrue(text.contains("connecting to Redis"));
            assertFalse(text.contains("ready") || text.contains("✔") || text.contains("█"));
            assertFalse(text.contains("private-") || text.contains(custom.secret()));
        }
        Files.writeString(file, existing + "logging: {startup: UNKNOWN}\n");
        assertThrows(IOException.class, () -> ProxyConfig.load(directory));
    }

    @Test
    void marksUnversionedConfigOnceAndRefusesUnknownVersions() throws IOException {
        Path file = directory.resolve("config.yml");
        String original = "# keep\r\nsecret: '" + "a".repeat(64) + "'\r\nguarded-servers: [Lobby]\r\n";
        String marked = "schema-version: 1\r\n" + original.replace("guarded-servers: [Lobby]", "guarded-servers:\r\n  - Lobby");
        Files.writeString(file, original);
        assertEquals(Set.of("lobby"), ProxyConfig.load(directory).guardedServers());
        assertEquals(marked, Files.readString(file));
        assertEquals("a".repeat(64), ProxyConfig.load(directory).secret());
        try (var files = Files.list(directory)) {
            var backups = files.filter(path -> path.toString().endsWith(".bak")).toList();
            assertEquals(1, backups.size());
            assertEquals(original, Files.readString(backups.getFirst()));
        }
        for (String invalid : List.of(marked.replace("version: 1", "version: 2"), "schema-version: 1\n" + marked)) {
            Files.writeString(file, invalid);
            assertThrows(IOException.class, () -> ProxyConfig.load(directory));
            assertEquals(invalid, Files.readString(file));
        }
    }

    @Test
    void expandsVersionedConfigAndMessagesWithOneBackupEach() throws IOException {
        Path config = directory.resolve("config.yml");
        Path messages = directory.resolve("en_US.yml");
        String original = "schema-version: 1\nsecret: '" + "a".repeat(64) + "'\nguarded-servers: [Lobby] # keep\nproxy: {port: 25581}\n";
        String language = "schema-version: 1\nmessages: {welcome: 'Hello [player] {name}'}\n";
        Files.writeString(config, original);
        Files.writeString(messages, language);
        for (int pass = 0; pass < 2; pass++) {
            assertEquals(Set.of("lobby"), ProxyConfig.load(directory).guardedServers());
            assertTrue(Files.readString(config).endsWith("guarded-servers: # keep\n  - Lobby\nproxy:\n  port: 25581\n"));
            assertEquals(ProxyTexts.parse(language), ProxyTexts.load(messages));
            assertTrue(Files.readString(messages).contains("messages:\n  welcome: 'Hello [player] {name}'"));
        }
        try (var files = Files.list(directory)) {
            var backups = files.filter(path -> path.toString().endsWith(".bak")).toList();
            assertEquals(2, backups.size());
            assertEquals(Set.of(original, language), Set.of(Files.readString(backups.getFirst()), Files.readString(backups.getLast())));
        }
    }

    @Test
    void readOnlyAccessRequiresAnExplicitBooleanOptIn() throws IOException {
        var file = directory.resolve("config.yml");
        var existing = "schema-version: 1\nsecret: '" + "x".repeat(64) + "'\nguarded-servers: [Town]\n";
        Files.writeString(file, existing);
        assertFalse(ProxyConfig.load(directory).allowReadOnly());
        Files.writeString(file, existing + "guard-allow-read-only: true\n");
        assertTrue(ProxyConfig.load(directory).allowReadOnly());
        Files.writeString(file, existing + "guard-allow-read-only: 1\n");
        assertThrows(IOException.class, () -> ProxyConfig.load(directory));
    }

    @Test
    void mistakesAreExplained() throws IOException {
        ProxyConfig.load(directory);
        Path file = directory.resolve("config.yml");
        String text = Files.readString(file);
        Files.writeString(file, text.replace("transport: PROXY", "transport: REDIS"));
        assertEquals("yiyundomain", ProxyConfig.load(directory).redis().channel());
        for (String wrong : List.of(text.replace("transport: PROXY", "transport: MAIL"), text.replace("port: 25580", "port: 99999"),
                text.replaceFirst("secret: '.*'", "secret: 'short'"))) {
            Files.writeString(file, wrong);
            assertThrows(IOException.class, () -> ProxyConfig.load(directory));
        }
    }

    @Test
    void bothLanguagesHaveTheSameKeysAndArguments() throws IOException {
        Properties chinese = load("zh_CN");
        Properties english = load("en_US");
        assertEquals(new TreeSet<>(chinese.stringPropertyNames()), new TreeSet<>(english.stringPropertyNames()));
        for (String key : chinese.stringPropertyNames()) {
            assertEquals(arguments(chinese.getProperty(key)), arguments(english.getProperty(key)), key);
        }
    }

    private static Set<String> arguments(String text) {
        return Pattern.compile("<([a-z_]+)>").matcher(text).results().map(result -> result.group(1)).collect(Collectors.toSet());
    }

    private static Properties load(String locale) throws IOException {
        Properties properties = new Properties();
        properties.putAll(ProxyTexts.parse(ProxyTexts.bundled(Locale.forLanguageTag(locale.replace('_', '-')))));
        return properties;
    }
}
