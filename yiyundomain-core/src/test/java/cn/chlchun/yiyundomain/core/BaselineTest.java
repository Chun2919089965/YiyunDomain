package cn.chlchun.yiyundomain.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BaselineTest {
    @Test void onlyFreshDirectoriesAreInitialized(@TempDir Path root) throws IOException {
        var current = root.resolve("current");
        Baseline.verify(current);
        Files.writeString(current.resolve("config.yml"), "schema-version: 1");
        Baseline.verify(current);
        assertEquals(YiyunDomainApi.BASELINE, Files.readString(current.resolve("baseline.txt")).strip());
        var legacy = Files.createDirectory(root.resolve("old"));
        Files.writeString(legacy.resolve("config.yml"), "schema-version: 1");
        assertThrows(IOException.class, () -> Baseline.verify(legacy));
        assertFalse(Files.exists(legacy.resolve("baseline.txt")));
        Files.writeString(legacy.resolve("baseline.txt"), "yiyundomain-beta9");
        assertThrows(IOException.class, () -> Baseline.verify(legacy));
        assertEquals("yiyundomain-beta9", Files.readString(legacy.resolve("baseline.txt")));
        Files.writeString(legacy.resolve("baseline.txt"), "unknown");
        assertThrows(IOException.class, () -> Baseline.verify(legacy));
        assertEquals("unknown", Files.readString(legacy.resolve("baseline.txt")));
        assertEquals("schema-version: 1", Files.readString(legacy.resolve("config.yml")));
    }
}
