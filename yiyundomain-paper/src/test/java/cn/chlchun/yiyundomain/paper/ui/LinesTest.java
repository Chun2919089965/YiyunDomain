/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

/// 说明文字的折行与进度条。
class LinesTest {

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    @Test
    void wideCharactersCountTwice() {
        assertEquals(6, Lines.width("领地ab"));
        assertEquals(2, Lines.width("😀"));
    }

    /// CraftEngine 的图片标签按图片宽度计算，而且不能从中间断开，否则会显示成乱码。
    @Test
    void imageTagsStayWhole() {
        assertEquals(2, Lines.width("<image:default:icons:0:0>"));
        assertEquals(0, Lines.width("<shift:-8>"));
        List<Component> lines = Lines.wrap(Component.text("说明<image:default:big icons:0:0><shift:-8>文字继续写下去"), 12);
        assertEquals(1, lines.stream().filter(line -> plain(line).contains("<image:default:big icons:0:0>")).count());
        assertEquals(1, lines.stream().filter(line -> plain(line).contains("<shift:-8>")).count());
    }

    /// 任意文字折行后内容不丢失，每行都不超宽（单个词比一行还长时除外）。
    @Test
    void wrappingKeepsTheText() {
        for (String text : List.of("短", "这是一段很长的说明文字，用来检查中文在标点处怎样换行，标点不能出现在行首。",
                "A fairly long English description that has to be wrapped between words, never inside one.",
                "mixed 混合 text 文字 with 没有 much 空格")) {
            List<Component> lines = Lines.wrap(Component.text(text), 30);
            assertEquals(text.replace(" ", ""), lines.stream().map(LinesTest::plain).collect(Collectors.joining()).replace(" ", ""));
            lines.forEach(line -> {
                assertTrue(Lines.width(plain(line)) <= 32, plain(line));
                assertFalse(plain(line).startsWith("，"), plain(line));
            });
        }
    }

    /// 进度条的竖线很窄，不能因此折行。
    @Test
    void progressBarsStayOnOneLine() {
        assertEquals(1, Lines.wrap(Component.text("Subdomains  ").append(Lines.bar(2, 16)), 36).size());
    }

    /// 由客户端翻译的文字不能丢。
    @Test
    void textTranslatedByTheClientIsKept() {
        assertEquals(List.of(Component.text().append(Component.translatable("some.key")).build()),
                Lines.wrap(Component.translatable("some.key"), 30));
    }
}
