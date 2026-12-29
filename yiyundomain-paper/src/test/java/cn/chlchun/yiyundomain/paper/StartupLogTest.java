package cn.chlchun.yiyundomain.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import cn.chlchun.yiyundomain.core.console.StartupBanner;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class StartupLogTest {
    @Test
    void standardBannerGroupsRealValuesAndWrapsLongHookLists() {
        var banner = new StartupBanner(StartupBanner.Mode.STANDARD, true, true, Locale.SIMPLIFIED_CHINESE, "2.0", "Folia 26.1.2");
        banner.data(12345, 3, "MariaDB");
        banner.integrations(List.of("Vault (Economy)", "PlaceholderAPI", "MiniPlaceholders", "CraftEngine", "BlueMap"));
        assertFalse(StartupLog.protection(banner, false, false, false, 1250));
        String text = banner.plain();
        assertEquals(6, text.lines().filter(line -> line.contains("█") || line.contains("╚═╝")).count());
        assertTrue(text.contains("逸云领地  YiyunDomain"));
        assertTrue(text.contains("v2.0"));
        assertTrue(text.contains("Folia 26.1.2  ·  Java " + Runtime.version().feature()));
        assertTrue(text.contains("12,345 块领地  ·  3 份限制档案"));
        assertTrue(text.contains("存储  MariaDB"));
        assertEquals(2, text.lines().filter(line -> line.contains("接入")).count());
        assertTrue(text.endsWith("✔ 领地保护已启用  ·  1.25 s"));
        assertFalse(text.contains("\u001b"));
        List<String> output = new ArrayList<>();
        banner.write(output::add, parts -> {
            assertEquals(6, parts.stream().filter(part -> part.text().startsWith("\n  ")).limit(6).map(StartupBanner.Part::rgb).distinct().count());
            output.add(parts.stream().map(StartupBanner.Part::text).collect(Collectors.joining()));
        });
        assertEquals(List.of(text), output);
    }

    @Test
    void minimalStillReportsProtectionWarningsWithoutDecoration() {
        var banner = new StartupBanner(StartupBanner.Mode.MINIMAL, true, false, Locale.SIMPLIFIED_CHINESE, "1.2", "Paper");
        banner.data(0, 1, "SQLite");
        banner.integrations(List.of("Vault"));
        assertTrue(StartupLog.protection(banner, true, true, true, 43));
        List<String> output = new ArrayList<>();
        banner.write(output::add, _ -> fail("禁用颜色后不应调用彩色输出"));
        assertEquals(List.of("逸云领地 v1.2  ·  0 块领地  ·  SQLite  ·  仅观察模式，不拦截任何行为，领地修改已暂停，部分配置已回退  ·  43 ms"), output);
    }

    @Test
    void warningsNeverShowASuccessSymbol() {
        for (int mask = 1; mask < 8; mask++) {
            var banner = new StartupBanner(StartupBanner.Mode.STANDARD, true, false, Locale.US, "1.2", "Paper");
            assertTrue(StartupLog.protection(banner, (mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0, 10));
            String text = banner.plain();
            assertTrue(text.contains("⚠"));
            assertFalse(text.contains("✔"));
            assertEquals((mask & 1) == 0, text.contains("Protection enabled"));
            assertEquals((mask & 2) != 0, text.contains("changes paused"));
            assertEquals((mask & 4) != 0, text.contains("configuration fallback"));
        }
    }

    @Test
    void plainFallbackOmitsEmptyRowsAndStripsInjectedFormatting() {
        var banner = new StartupBanner(StartupBanner.Mode.STANDARD, false, true, Locale.US, "1.2", "Paper");
        banner.data(100, 2, "SQLite");
        banner.integrations(List.of("", "  "));
        assertFalse(banner.plain().contains("Hooks"));
        banner.integrations(List.of("Vault\r\n§a\u001b[31mFake"));
        StartupLog.protection(banner, false, false, false, 87);
        List<String> output = new ArrayList<>();
        banner.write(output::add, _ -> { throw new NoClassDefFoundError("ComponentLogger"); });
        assertEquals(List.of(banner.plain()), output);
        String text = output.getFirst();
        assertEquals(5, text.lines().count());
        assertTrue(text.startsWith("YiyunDomain v1.2"));
        assertTrue(text.contains("100 claims  ·  2 profiles"));
        assertFalse(text.contains("█") || text.contains("├") || text.contains("§") || text.contains("\u001b"));
    }
}
