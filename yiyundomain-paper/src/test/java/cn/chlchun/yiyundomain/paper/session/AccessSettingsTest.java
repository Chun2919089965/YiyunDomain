package cn.chlchun.yiyundomain.paper.session;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AccessSettingsTest {
    @Test
    void invalidIdentitiesAndPresetCollisionsAreRejected(@TempDir Path directory) throws Exception {
        var files = new ConfigFiles(directory, getClass().getClassLoader());
        assertTrue(AccessSettings.load(files).identities().isEmpty());
        var file = directory.resolve("rules/access.yml");
        Files.writeString(file, "schema-version: 1\nidentities: {builder: {source: 'permission:server.builder', name: 'Builders'}}");
        var settings = AccessSettings.load(new ConfigFiles(directory, getClass().getClassLoader()));
        assertTrue(settings.label("permission:server.builder").equals("Builders"));
        for (String invalid : List.of("grants: {allow-custom-duration: false, durations: [permanent]}",
                "grants: {durations: [60s, 1m]}", "grants: {durations: [61s]}", "grants: {allow-permenant: false}",
                "bypass: {enabled: false, default-enabled: true}", "bypass: {default-duration: 121m}",
                "bypass: {presets: {money: {categories: [economy], allowed-scopes: [world]}}}", "identities: {bad: {source: 'team:secret'}}", "identities: ['permission:vip', 'luckperms:vip']",
                "identities: 'permission:vip'", "identities: ['team:someone']", "bypass:\n  presets: [invalid]",
                "bypass:\n  presets: { off: [movement] }", "bypass:\n  presets: { build: [management] }", "bypass:\n  presets: { staff: [invalid] }")) {
            Files.writeString(directory.resolve("config.yml"), invalid.startsWith("grants:") ? invalid : "schema-version: 1\n");
            Files.writeString(file, "schema-version: 1\n" + (invalid.startsWith("grants:") ? "" : invalid));
            assertThrows(ConfigException.class, () -> AccessSettings.load(new ConfigFiles(directory, getClass().getClassLoader())), invalid);
        }
    }
}
