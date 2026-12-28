/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.storage.Dialect;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

class NetworkConfigTest {

    private static ConfigurationNode defaults() throws IOException {
        try (InputStream in = NetworkConfigTest.class.getResourceAsStream("/storage.yml")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return YamlConfigurationLoader.builder().source(() -> new BufferedReader(new StringReader(text))).build().load().node("network");
        }
    }

    @Test
    void aSingleServerNeedsNothing() throws Exception {
        NetworkConfig config = NetworkConfig.load(defaults(), Dialect.SQLITE);
        assertFalse(config.enabled());
        assertEquals("default", config.displayName());
        assertNull(config.redis().password());
    }

    @Test
    void mistakesNameTheSetting() throws Exception {
        ConfigurationNode root = defaults();
        root.node("enabled").set(true);
        root.node("secret").set("0123456789abcdef");
        assertTrue(NetworkConfig.load(root, Dialect.POSTGRESQL).enabled());
        assertProblem(root, Dialect.SQLITE, "enabled");
        root.node("secret").set("short");
        assertProblem(root, Dialect.MYSQL, "secret");
        root.node("secret").set("0123456789abcdef");
        root.node("server-id").set("_proxy-1");
        assertProblem(root, Dialect.MYSQL, "server-id");
        root.node("server-id").set("lobby");
        root.node("timing", "offline-seconds").set(12);
        assertProblem(root, Dialect.MYSQL, "timing.offline-seconds");
        root.node("timing", "offline-seconds").set(45);
        root.node("proxy", "port").set(70000);
        assertProblem(root, Dialect.MYSQL, "proxy.port");
    }

    private static void assertProblem(ConfigurationNode root, Dialect database, String path) {
        String message = assertThrows(ConfigException.class, () -> NetworkConfig.load(root, database)).getMessage();
        assertTrue(message.contains("storage.yml") && message.contains("network." + path), message);
    }
}
