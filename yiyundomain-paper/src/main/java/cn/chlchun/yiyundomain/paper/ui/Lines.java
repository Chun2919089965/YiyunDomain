/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import org.jspecify.annotations.Nullable;

/// 文字排版：换行、进度条。
public final class Lines {

    private static final int BAR_LENGTH = 20;
    /// 不知道客户端会显示成什么，按一个短词估算。
    private static final int WHOLE_WIDTH = 8;

    /// CraftEngine 在发送时替换的标签，布局里可以写，例如 `<image:default:icons:0:0>`。折行时不能从中间断开。
    private static final Pattern TAG = Pattern.compile("<(image|glyph|shift|offset):[^<>]*>");

    private Lines() {
    }

    /// @param whole 不能拆开的部分，例如由客户端翻译的文字；普通文字时为空
    private record Piece(String text, Style style, @Nullable Component whole) {
    }

    /// 按显示宽度折行，保留样式。中文按两个字符宽计算，文本里的换行符也会断行。
    ///
    /// @param component 已经翻译好的文本
    public static List<Component> wrap(Component component, int width) {
        List<Piece> pieces = new ArrayList<>();
        flatten(component, Style.empty(), pieces);
        List<Component> lines = new ArrayList<>();
        TextComponent.Builder line = Component.text();
        int used = 0;
        boolean any = false;
        for (Piece piece : pieces) {
            if (piece.whole() != null) {
                line.append(piece.whole());
                used += WHOLE_WIDTH;
                any = true;
                continue;
            }
            StringBuilder buffer = new StringBuilder();
            for (String token : tokens(piece.text())) {
                boolean newline = token.equals("\n");
                int length = width(token);
                if (newline || used + length > width && used > 0) {
                    line.append(Component.text(buffer.toString(), piece.style()));
                    buffer.setLength(0);
                    lines.add(line.build());
                    line = Component.text();
                    used = 0;
                    any = false;
                    if (newline || token.isBlank()) {
                        any = newline;
                        continue;
                    }
                }
                buffer.append(token);
                used += length;
                any = true;
            }
            line.append(Component.text(buffer.toString(), piece.style()));
        }
        if (any || lines.isEmpty()) {
            lines.add(line.build());
        }
        return lines;
    }

    private static void flatten(Component component, Style inherited, List<Piece> out) {
        Style style = component.style().merge(inherited, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
        if (component instanceof TextComponent text && !text.content().isEmpty()) {
            out.add(new Piece(text.content(), style, null));
        } else if (!(component instanceof TextComponent)) {
            out.add(new Piece("", style, component.children(List.of()).style(style)));
        }
        component.children().forEach(child -> flatten(child, style, out));
    }

    /// 英文按单词、中文按字拆开，标点跟在前一个字后面。
    private static List<String> tokens(String text) {
        List<String> tokens = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        Matcher tag = TAG.matcher(text);
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            if (c == '<' && tag.region(i, text.length()).lookingAt()) {
                flush(word, tokens);
                tokens.add(tag.group());
                i = tag.end();
                continue;
            }
            i += Character.charCount(c);
            if (c == '\n' || c == ' ') {
                flush(word, tokens);
                tokens.add(Character.toString(c));
            } else if (isWide(c)) {
                boolean closing = "，。、；：！？）」』".indexOf(c) >= 0;
                if (closing && word.isEmpty() && !tokens.isEmpty() && !tokens.getLast().isBlank()) {
                    tokens.set(tokens.size() - 1, tokens.getLast() + Character.toString(c));
                } else {
                    if (!closing) {
                        flush(word, tokens);
                    }
                    word.appendCodePoint(c);
                    flush(word, tokens);
                }
            } else {
                word.appendCodePoint(c);
            }
        }
        flush(word, tokens);
        return tokens;
    }

    private static void flush(StringBuilder word, List<String> tokens) {
        if (!word.isEmpty()) {
            tokens.add(word.toString());
            word.setLength(0);
        }
    }

    static int width(String text) {
        Matcher tag = TAG.matcher(text);
        if (tag.lookingAt() && tag.end() == text.length()) {
            // 图片按一个汉字宽估算；移动光标的标签本身不占位置。
            return tag.group(1).equals("image") || tag.group(1).equals("glyph") ? 2 : 0;
        }
        // 进度条的竖线只有 2 像素宽，三条才相当于一个字母。
        int bars = (int) text.chars().filter(c -> c == '|').count();
        return Math.ceilDiv(bars, 3) + text.codePoints().filter(c -> c != '|').map(c -> isWide(c) ? 2 : 1).sum();
    }

    private static boolean isWide(int c) {
        return c >= 0x1100 && (c <= 0x115F || c >= 0x2E80 && c <= 0xA4CF || c >= 0xAC00 && c <= 0xD7A3
                || c >= 0xF900 && c <= 0xFAFF || c >= 0xFE30 && c <= 0xFE6F || c >= 0xFF00 && c <= 0xFF60
                // 表情符号的字形是正方形的，和汉字一样宽。
                || c >= 0x1F300);
    }

    /// 进度条加数字。用满时变红、接近时变黄，数字让颜色不是唯一的信息。
    static Component bar(long used, long max) {
        if (max == Integer.MAX_VALUE || max == Long.MAX_VALUE) {
            return text("ui.bar_unlimited", arg("used", used));
        }
        double ratio = max <= 0 ? 1 : Math.clamp((double) used / max, 0, 1);
        int filled = used <= 0 ? 0 : Math.max(1, (int) Math.round(ratio * BAR_LENGTH));
        NamedTextColor color = ratio >= 1 ? NamedTextColor.RED : ratio >= 0.8 ? NamedTextColor.YELLOW : NamedTextColor.GREEN;
        return text("ui.bar", arg("filled", Component.text("|".repeat(filled), color)),
                arg("remaining", Component.text("|".repeat(BAR_LENGTH - filled), NamedTextColor.DARK_GRAY)),
                arg("used", used), arg("max", max));
    }
}
