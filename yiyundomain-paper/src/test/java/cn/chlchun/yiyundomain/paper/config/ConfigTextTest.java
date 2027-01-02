/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.config.BlockYaml;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// 行号，以及把新选项加进服主的文件。
class ConfigTextTest {

    private static final Pattern OPTION = Pattern.compile("^ *(?!schema-version)[\\w-]+: *\\S.*$");

    private static String bundled(String name) throws IOException {
        try (InputStream in = ConfigTextTest.class.getResourceAsStream("/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void bundledConfigurationAlreadyUsesBlockStyle() throws IOException {
        try (var files = Files.walk(Path.of("src/main/resources"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".yml")).toList()) {
                String text = Files.readString(file);
                assertEquals(text, BlockYaml.expand(text), file.toString());
            }
        }
    }

    private static String add(String own, String defaults) {
        ConfigText.Update update = ConfigText.addMissing(own, defaults);
        assertNotNull(update);
        return update.text();
    }

    /// 从默认文件里随便去掉一些选项，加回来之后和原来一字不差：注释、顺序、缩进都对。
    @ParameterizedTest
    @ValueSource(strings = {"config.yml", "rules/limitations/default.yml", "economy.yml", "rules/flags/settings.yml", "rules/worlds/default.yml", "storage.yml", "advanced/system.yml",
            "advanced/borders.yml", "ui/chest/theme.yml", "ui/dialog/theme.yml", "ui/dialog/_default.yml"})
    void whateverIsMissingComesBackInPlace(String name) throws IOException {
        String defaults = bundled(name);
        assertNull(ConfigText.addMissing(defaults, defaults), "什么都不缺时不改文件");
        List<String> lines = defaults.lines().toList();
        for (int seed = 0; seed < 60; seed++) {
            Random random = new Random(seed);
            // 只删选项、留下注释；或者连同上面的注释一起删。
            boolean comments = random.nextBoolean();
            List<String> left = new ArrayList<>();
            int removed = 0;
            int listIndent = Integer.MAX_VALUE;
            for (String line : lines) {
                String content = line.stripLeading();
                int indent = line.length() - content.length();
                if (content.startsWith("- ")) { listIndent = Math.min(listIndent, indent); }
                else if (!content.isEmpty() && !content.startsWith("#") && indent <= listIndent) { listIndent = Integer.MAX_VALUE; }
                if (listIndent == Integer.MAX_VALUE && OPTION.matcher(line).matches() && random.nextInt(6) == 0) {
                    removed++;
                    while (comments && !left.isEmpty() && (left.getLast().isBlank() || left.getLast().strip().startsWith("#"))
                            && !OPTION.matcher(left.getLast()).matches()) {
                        left.removeLast();
                    }
                } else {
                    left.add(line);
                }
            }
            if (removed > 0) {
                String own = String.join("\n", left) + "\n";
                assertEquals(defaults, add(own, defaults), name + " seed " + seed + " " + comments);
            }
        }
    }

    @Test
    void explicitListItemsAreNotTemplatesForMissingFields() {
        String own = "body:\n  - type: INFO\n    lines:\n      - '<info>'\n";
        String defaults = own.replace("    lines:", "    icon: true\n    lines:");
        assertNull(ConfigText.addMissing(own, defaults));
        assertEquals(own + "other: 1\n", add(own, defaults + "other: 1\n"));
    }

    @Test
    void ownValuesCommentsAndIndentationStay() {
        String defaults = """
                # 说明
                claim:
                  # 方式
                  mode: CUBOID
                  # 工具
                  tool: GOLDEN_HOE

                # 新的一段
                mail:
                  days: 7
                """;
        String own = """
                claim:
                    mode: FLAT   # 我改的
                    # 我的备注
                other: 1
                """;
        ConfigText.Update update = ConfigText.addMissing(own, defaults);
        assertNotNull(update);
        assertEquals(List.of("claim.tool", "mail"), update.added());
        assertEquals("""
                claim:
                    mode: FLAT   # 我改的
                    # 工具
                    tool: GOLDEN_HOE
                    # 我的备注

                # 新的一段
                mail:
                  days: 7
                other: 1
                """, update.text());
    }

    /// 写在一行 `{ }` 里的没有办法插入，写坏的文件不碰。
    @Test
    void filesThatCannotBeExtendedAreLeftAlone() {
        String defaults = "claim:\n  mode: CUBOID\n  tool: GOLDEN_HOE\n";
        assertNull(ConfigText.addMissing("claim: { mode: FLAT }\n", defaults));
        assertNull(ConfigText.addMissing("claim: 5\n", defaults));
        assertNull(ConfigText.addMissing("claim: [\n", defaults));
        assertEquals("claim:\n  mode: CUBOID\n  tool: GOLDEN_HOE\n", add("claim:\n", defaults));
        assertEquals(defaults, add("", defaults));
        assertEquals("claim:\r\n  mode: FLAT\r\n  tool: GOLDEN_HOE\r\n", add("claim:\r\n  mode: FLAT\r\n", defaults));
    }

    /// 已经启用的权限不会再列一次。
    @Test
    void customFlagValuesArePreserved() {
        String defaults = "privilege:\n  build.place:\n    default: deny\n    enabled: true\n";
        String own = "privilege:\n  build.place:\n    default: allow\n";
        assertEquals(own + "    enabled: true\n", add(own, defaults));
        assertNull(ConfigText.addMissing(defaults, defaults));
    }

    @Test
    void flagUpdatesKeepCommentsIndentationAndWindowsLineEndings() throws ConfigException {
        String own = "category: {order: 2}\r\nflags:\r\n    build.place: {default: allow} # keep\r\n";
        String tail = "include: [build.break]\r\n";
        String additions = "  # liquids\n  build.liquid.place:\n    default: deny\n  # fire\n  build.ignite: {enabled: true}\n";
        String result = ConfigText.appendFlags(own + tail, additions);
        assertEquals(own + "    # liquids\r\n    build.liquid.place:\r\n      default: deny\r\n    # fire\r\n    build.ignite: {enabled: true}\r\n" + tail, result);
        assertEquals(own + "    # liquids\r\n    # fire\r\n    build.ignite: {enabled: true}\r\n" + tail,
                ConfigText.withoutFlags("build.yml", result, java.util.Set.of("build.liquid.place")));
        assertNull(ConfigText.appendFlags("flags: {build.place: {default: allow}}\n", additions));
    }

    @Test
    void linesAreFoundByPath() throws ConfigException {
        ConfigText text = ConfigText.parse("x.yml", """
                a:
                  b: 1
                  "minecraft:chest": none
                defaults:
                  build.place: deny
                list: [1, 2]
                """);
        assertEquals(2, text.line("a.b"));
        assertEquals(3, text.line("a.minecraft:chest"));
        assertEquals(5, text.line("defaults.build.place"));
        assertEquals(6, text.line("list.1"));
        assertEquals(1, text.line("a.missing"), "没有写的项，指到它的上一级");
        assertEquals(0, text.line("missing"));
        ConfigException problem = assertThrows(ConfigException.class, () -> ConfigText.parse("x.yml", "a: 1\nb: 2\n c: 3\n"));
        assertTrue(problem.getMessage().startsWith("x.yml 第 3 行"), problem.getMessage());
        assertEquals(List.of("a.b"), ConfigText.parse("x.yml", "a:\n  b: 1\n  b: 2\n").duplicates());
    }
}
