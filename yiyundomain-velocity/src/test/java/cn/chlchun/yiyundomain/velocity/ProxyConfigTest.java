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
    void marksUnversionedConfigOnceAndRefusesUnknownVersions() throws IOException {
        Path file = directory.resolve("config.yml");
        String original = "# keep\r\nsecret: '" + "a".repeat(64) + "'\r\nguarded-servers: [Lobby]\r\n";
        String marked = "schema-version: 1\r\n" + original;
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
